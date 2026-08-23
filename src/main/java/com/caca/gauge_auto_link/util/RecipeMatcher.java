package com.caca.gauge_auto_link.util;

import com.caca.gauge_auto_link.jei.GaugeAutoLinkJeiPlugin;
import com.caca.gauge_auto_link.mixin.FactoryPanelConnectionHandlerAccessor;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** 配方集合确定：扫描可连接面板、逐配方分配原料槽位，输出所有完整匹配配方（含分配到的面板与槽位份数），
 * 或无完整匹配时的缺失原料。纯决策，不产生网络/声音/GUI 副作用。 */
public final class RecipeMatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger("gauge_auto_link");
    /** 面板扫描半径（格） */
    private static final int SCAN_RANGE = 16;

    private RecipeMatcher() {}

    /** 扫描 + 分配结果 */
    public sealed interface Result {
        /** 所有完整匹配配方：类型 uid / 显示名 / 分配到的原料面板 / 每槽需求份数 / 单次产物数量 */
        record Full(List<ResourceLocation> types, List<String> titles,
                    List<List<FactoryPanelBehaviour>> allocated,
                    List<List<Integer>> slotCounts, List<Integer> outputCounts) implements Result {}
        /** 无完整匹配：仅展示缺失原料（零匹配 = 第一个配方全部槽位；部分匹配 = 未分配到的槽位） */
        record NoMatch(List<Item> missingItems) implements Result {}
    }

    /** 扫描 + 分配入口：self 为当前仪表面板，recipeInputs 为产物配方流（调用方已保证非空）。 */
    public static Result match(FactoryPanelBehaviour self, ClientLevel level,
                               Iterator<GaugeAutoLinkJeiPlugin.RecipeInputInfo> recipeInputs) {
        // 可连接性与配方无关，一次扫描全部候选。
        // 位置预筛（与 Create checkForIssues 同公式，保证不误滤）：
        // 1. 同表面 —— 两面板相对位移沿连接方向轴的分量为 0，只需扫描垂直朝向轴的平面
        // 2. 距离 —— diff.closerThan(ZERO, 16) 即欧氏距离平方 < 256
        FactoryPanelBlockEntity be = self.panelBE();
        BlockPos center = be.getBlockPos();
        Direction.Axis axis = FactoryPanelBlock.connectedDirection(be.getBlockState()).getAxis();
        int x0 = center.getX();
        int y0 = center.getY();
        int z0 = center.getZ();
        List<FactoryPanelBehaviour> connectable = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int a = -SCAN_RANGE; a <= SCAN_RANGE; a++)
            for (int b = -SCAN_RANGE; b <= SCAN_RANGE; b++) {
                if (a * a + b * b >= SCAN_RANGE * SCAN_RANGE)
                    continue;
                switch (axis) {
                    case X -> pos.set(x0, y0 + a, z0 + b);
                    case Y -> pos.set(x0 + a, y0, z0 + b);
                    case Z -> pos.set(x0 + a, y0 + b, z0);
                }
                BlockEntity candidate = level.getBlockEntity(pos);
                if (!(candidate instanceof FactoryPanelBlockEntity candidateBE))
                    continue;
                for (FactoryPanelBehaviour other : candidateBE.panels.values()) {
                    if (other == self || other.getFilter().isEmpty())
                        continue;
                    if (FactoryPanelConnectionHandlerAccessor.callCheckForIssues(self, other) == null)
                        connectable.add(other);
                }
            }
        // 上游深度优先、同深度距离优先：先选供给链更短（更接近源头）的面板，再按距离就近取。
        // 合并槽位（如 17 色染色集合）竞争时，源头面板（无色等，深度 0）先于染色产物面板被选中
        connectable.sort(Comparator.comparingInt((FactoryPanelBehaviour p) -> UpstreamDepth.ofPanel(p))
                .thenComparingDouble(p -> p.panelBE().getBlockPos().distSqr(center)));
        // 诊断：排序后的候选面板（位置 / 监控物品 / 上游深度 / 距离平方 / 已建立供给连接数）
        LOGGER.debug("gauge_auto_link: connectable {} panels (sorted by depth, then distSqr):", connectable.size());
        for (FactoryPanelBehaviour p : connectable)
            LOGGER.debug("gauge_auto_link:   {} item={} depth={} distSqr={} targetedBy={}",
                    p.getPanelPosition(), p.getFilter().getHoverName().getString(),
                    UpstreamDepth.ofPanel(p), p.panelBE().getBlockPos().distSqr(center),
                    p.targetedBy.size());
        // 完整匹配优先：收集所有完整匹配配方；无完整匹配时回退到第一个部分匹配的配方；
        // 零匹配时展示第一个配方的缺失原料。
        // 逐槽分配：每个槽从 connectable（已按距离排序）取最近未使用的匹配面板，每配方独立分配
        List<FactoryPanelBehaviour> partial = null;
        List<Item> missingPartial = null;
        // 第一个配方的全部槽位物品：零匹配兜底展示（走到兜底分支时循环必已消费过配方，非 null）
        List<Item> firstMissing = null;
        // 各类选中配方的种类（JEI 类别 uid）与当前语言下的显示名
        ResourceLocation partialType = null;
        ResourceLocation firstType = null;
        String partialTitle = null;
        String firstTitle = null;
        // 所有完整匹配配方：类型 uid / 显示名 / 分配到的原料面板 / 每槽需求份数 / 单次产物数量
        List<ResourceLocation> fullTypes = new ArrayList<>();
        List<String> fullTitles = new ArrayList<>();
        List<List<FactoryPanelBehaviour>> fullAllocated = new ArrayList<>();
        List<List<Integer>> fullSlotCounts = new ArrayList<>();
        List<Integer> fullOutputCounts = new ArrayList<>();
        while (recipeInputs.hasNext()) {
            GaugeAutoLinkJeiPlugin.RecipeInputInfo info = recipeInputs.next();
            List<Set<Item>> slots = info.slots();
            if (firstMissing == null) {
                firstMissing = new ArrayList<>();
                firstType = info.recipeType();
                firstTitle = info.title();
                for (Set<Item> slot : slots)
                    firstMissing.addAll(slot);
            }
            List<FactoryPanelBehaviour> allocated = new ArrayList<>();
            Set<FactoryPanelBehaviour> used = new HashSet<>();
            List<Item> missing = new ArrayList<>();
            for (Set<Item> slot : slots) {
                FactoryPanelBehaviour chosen = connectable.stream()
                        .filter(p -> !used.contains(p) && slot.contains(p.getFilter().getItem()))
                        .findFirst()
                        .orElse(null);
                if (chosen != null) {
                    used.add(chosen);
                    allocated.add(chosen);
                    LOGGER.debug("gauge_auto_link:   slot {} → panel {} (item {})",
                            slot, chosen.getPanelPosition(), chosen.getFilter().getHoverName().getString());
                } else {
                    missing.addAll(slot);
                    LOGGER.debug("gauge_auto_link:   slot {} → no panel", slot);
                }
            }
            if (allocated.isEmpty())
                continue;
            if (allocated.size() < slots.size() && partial == null) {
                partial = allocated;
                missingPartial = missing;
                partialType = info.recipeType();
                partialTitle = info.title();
            }
            if (allocated.size() == slots.size()) {
                fullTypes.add(info.recipeType());
                fullTitles.add(info.title());
                fullAllocated.add(allocated);
                fullSlotCounts.add(info.slotCounts());
                fullOutputCounts.add(info.outputCount());
            }
        }
        if (fullTypes.isEmpty()) {
            // 无完整匹配：部分匹配 / 零匹配，不连接任何仪表，仅展示缺失原料
            if (partial == null) {
                LOGGER.debug("gauge_auto_link: no panel matched, showing first recipe's {} missing items, recipe type {} ({})",
                        firstMissing.size(), firstType, firstTitle);
                return new Result.NoMatch(firstMissing);
            }
            LOGGER.debug("gauge_auto_link: partial match, missing {} raw items, not connecting, recipe type {} ({})",
                    missingPartial.size(), partialType, partialTitle);
            return new Result.NoMatch(missingPartial);
        }
        // 打印所有完整匹配配方的类型（uid + 显示名）
        List<String> fullTypesDesc = new ArrayList<>();
        for (int i = 0; i < fullTypes.size(); i++)
            fullTypesDesc.add(fullTypes.get(i) + " (" + fullTitles.get(i) + ")");
        LOGGER.debug("gauge_auto_link: full match recipe types {}", fullTypesDesc);
        return new Result.Full(fullTypes, fullTitles, fullAllocated, fullSlotCounts, fullOutputCounts);
    }
}
