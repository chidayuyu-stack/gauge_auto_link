package com.caca.gauge_auto_link.mixin;

import com.simibubi.create.foundation.gui.AllGuiTextures;
import net.createmod.catnip.gui.AbstractSimiScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.caca.gauge_auto_link.jei.GaugeAutoLinkJeiPlugin;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelScreen;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Mixin(FactoryPanelScreen.class)
public abstract class FactoryPanelScreenMixin extends AbstractSimiScreen {
    @Shadow private FactoryPanelBehaviour behaviour;
    @Unique private static final Logger LOGGER = LoggerFactory.getLogger("gauge_auto_link");
    @Unique private static final int WINDOW_WIDTH = AllGuiTextures.FACTORY_GAUGE_BOTTOM.getWidth();
    @Unique private static final int BUTTON_SIZE = 8;
    /** 按钮右上角内缩距离 */
    @Unique private static final int BUTTON_MARGIN = 25;
    /** 部分匹配时缺失原料图标最大显示数 */
    @Unique private static final int MISSING_ICON_LIMIT = 5;
    /** 部分匹配时缺失的原料物品（点击后填充，renderWindow 绘制） */
    @Unique private List<Item> gauge_auto_link$missingItems = List.of();

    @Unique
    private int gauge_auto_link$buttonX() {
        return guiLeft + WINDOW_WIDTH - BUTTON_MARGIN;
    }

    @Unique
    private int gauge_auto_link$buttonY() {
        return guiTop + 18;
    }

    @Inject(method = "renderWindow", at = @At("TAIL"))
    private void gauge_auto_link$renderWindow(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        // 已连接任何输入源 → 不显示加号按钮
        if (!behaviour.targetedBy.isEmpty())
            return;
        int x = gauge_auto_link$buttonX();
        int y = gauge_auto_link$buttonY();
        boolean hovered = mouseX >= x && mouseX < x + BUTTON_SIZE && mouseY >= y && mouseY < y + BUTTON_SIZE;

        // 悬停时画浅色底
        if (hovered)
            graphics.fill(x, y, x + BUTTON_SIZE, y + BUTTON_SIZE, 0x33FFFFFF);

        int color = hovered ? 0xFFFFFFFF : 0xFF8A8A8A;
        // 横杠（2px 粗，6px 跨度，中心对齐：左右臂各 2px）
        graphics.fill(x + 1, y + 3, x + 7, y + 5, color);
        // 竖杠（2px 粗，6px 跨度，中心对齐：上下臂各 2px）
        graphics.fill(x + 3, y + 1, x + 5, y + 7, color);

        // 部分匹配时，按钮右侧竖排显示缺失原料图标（红底，hover 显示名字）
        int shown = Math.min(MISSING_ICON_LIMIT, gauge_auto_link$missingItems.size());
        for (int i = 0; i < shown; i++) {
            int ix = x + BUTTON_SIZE + 2;
            int iy = y - 1 + i * 18;
            graphics.fill(ix - 1, iy - 1, ix + 17, iy + 17, 0x55FF4444);
            ItemStack stack = new ItemStack(gauge_auto_link$missingItems.get(i));
            graphics.renderItem(stack, ix, iy);
            if (mouseX >= ix - 1 && mouseX < ix + 17 && mouseY >= iy - 1 && mouseY < iy + 17)
                graphics.renderTooltip(font, stack.getHoverName(), mouseX, mouseY);
        }
        if (gauge_auto_link$missingItems.size() > shown)
            graphics.drawString(font, "+" + (gauge_auto_link$missingItems.size() - shown), x + BUTTON_SIZE + 4, y - 1 + shown * 18, 0xFFFF4444);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void gauge_auto_link$mouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button != 0)
            return;
        // 已连接任何输入源 → 按钮不显示，点击无效
        if (!behaviour.targetedBy.isEmpty())
            return;
        int x = gauge_auto_link$buttonX();
        int y = gauge_auto_link$buttonY();
        if (mouseX >= x && mouseX < x + BUTTON_SIZE && mouseY >= y && mouseY < y + BUTTON_SIZE) {
            ItemStack filter = behaviour.getFilter();
            if (filter.isEmpty()) {
                LOGGER.debug("gauge_auto_link: plus button clicked, no item monitored");
            } else {
                LOGGER.debug("gauge_auto_link: plus button clicked, monitored item: {}", filter.getHoverName().getString());
                // TODO 未来功能: 点击加号自动打开 JEI 合成配方页（当前已停用，仅保留日志与自动连接）
                // if (ModList.get().isLoaded("jei"))
                //     GaugeAutoLinkJeiPlugin.openRecipes(filter);
                // else
                //     LOGGER.debug("gauge_auto_link: JEI not installed, skipping recipe lookup");
            }
            gauge_auto_link$logNearbyPanels();
            cir.setReturnValue(true);
            cir.cancel();
        }
    }

    /** 扫描可连接范围内的非空面板，按配方顺序找第一个有原料面板匹配的配方，自动连接该配方的全部原料面板。 */
    @Unique
    private void gauge_auto_link$logNearbyPanels() {
        ClientLevel level = minecraft.level;
        if (level == null)
            return;
        // 已连接任何输入源的面板不参与自动连接，直接跳过（不查配方）
        if (!behaviour.targetedBy.isEmpty()) {
            LOGGER.debug("gauge_auto_link: panel already connected, skipping auto-link");
            return;
        }
        ItemStack monitored = behaviour.getFilter();
        Stream<List<Set<Item>>> recipeInputStream = monitored.isEmpty() || !ModList.get().isLoaded("jei")
                ? Stream.empty()
                : GaugeAutoLinkJeiPlugin.getRecipeInputStream(monitored);
        Iterator<List<Set<Item>>> recipeInputs = recipeInputStream.iterator();
        if (!recipeInputs.hasNext()) {
            LOGGER.debug("gauge_auto_link: no JEI recipe inputs known for {}, skipping connectable panel scan", monitored.isEmpty()
                    ? "EMPTY" : monitored.getHoverName().getString());
            return;
        }
        // 可连接性与配方无关，一次扫描全部候选。
        // 位置预筛（与 Create checkForIssues 同公式，保证不误滤）：
        // 1. 同表面 —— 两面板相对位移沿连接方向轴的分量为 0，只需扫描垂直朝向轴的平面
        // 2. 距离 —— diff.closerThan(ZERO, 16) 即欧氏距离平方 < 256
        FactoryPanelBlockEntity be = behaviour.panelBE();
        BlockPos center = be.getBlockPos();
        Direction.Axis axis = FactoryPanelBlock.connectedDirection(be.getBlockState()).getAxis();
        int x0 = center.getX();
        int y0 = center.getY();
        int z0 = center.getZ();
        List<FactoryPanelBehaviour> connectable = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int a = -16; a <= 16; a++)
            for (int b = -16; b <= 16; b++) {
                if (a * a + b * b >= 256)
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
                    if (other == behaviour || other.getFilter().isEmpty())
                        continue;
                    if (FactoryPanelConnectionHandlerAccessor.callCheckForIssues(behaviour, other) == null)
                        connectable.add(other);
                }
            }
        // 距离优先：最近的先连接（distSqr 欧氏平方，稳定排序保留等距时的扫描序）
        connectable.sort(Comparator.comparingDouble(p -> p.panelBE().getBlockPos().distSqr(center)));
        // 完整匹配优先：逐配方分配，所有槽都有面板分配的配方优先；无完整匹配时回退到第一个部分匹配的配方。
        // 逐槽分配：每个槽从 connectable（已按距离排序）取最近未使用的匹配面板，每面板只分配一次
        List<FactoryPanelBehaviour> matches = null;
        List<FactoryPanelBehaviour> partial = null;
        List<Item> missingPartial = null;
        while (recipeInputs.hasNext() && matches == null) {
            List<Set<Item>> slots = recipeInputs.next();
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
                } else {
                    missing.addAll(slot);
                }
            }
            if (allocated.isEmpty())
                continue;
            if (allocated.size() < slots.size() && partial == null) {
                partial = allocated;
                missingPartial = missing;
            }
            if (allocated.size() == slots.size())
                matches = allocated;
        }
        if (matches == null)
            matches = partial;
        if (matches == null) {
            gauge_auto_link$missingItems = List.of();
            LOGGER.debug("gauge_auto_link: no connectable recipe-input panel in range");
            return;
        }
        if (matches == partial) {
            // 部分匹配：不连接任何仪表，仅展示缺失原料
            gauge_auto_link$missingItems = missingPartial;
            LOGGER.debug("gauge_auto_link: partial match, missing {} raw items, not connecting", missingPartial.size());
            AllSoundEvents.DENY.playAt(level, center, 1, 1, false);
            return;
        }
        gauge_auto_link$missingItems = List.of();
        for (FactoryPanelBehaviour other : matches)
            LOGGER.debug("gauge_auto_link: connectable recipe-input panel {}: {}", other.getPanelPosition(),
                    other.getFilter().getHoverName().getString());

        // 声音反馈：完整匹配 → 连接音
        if (minecraft.player != null)
            minecraft.player.playSound(SoundEvents.AMETHYST_BLOCK_PLACE, 1, 1);

        for (FactoryPanelBehaviour target : matches) {
            LOGGER.debug("gauge_auto_link: auto-connecting {} to {}", target.getPanelPosition(), behaviour.getPanelPosition());
            CatnipServices.NETWORK.sendToServer(new FactoryPanelConnectionPacket(
                    target.getPanelPosition(), behaviour.getPanelPosition(), false));
        }
    }
}
