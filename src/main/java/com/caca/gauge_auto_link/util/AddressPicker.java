package com.caca.gauge_auto_link.util;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 地址选择与数量配平：在完整匹配配方集合上按剪贴板候选地址两级打分选择地址（同时确定最终配方），
 * 再按选中配方的槽位份数配平数量。同分配方以"上游层数"（小者胜）决胜。纯决策，不产生网络/声音/GUI 副作用。 */
public final class AddressPicker {
    private static final Logger LOGGER = LoggerFactory.getLogger("gauge_auto_link");
    /** 原料/产物数量上限，与 Create UI 调节上限一致 */
    private static final int MAX_AMOUNT = 64;

    private AddressPicker() {}

    /** 可执行方案：连接目标面板、选中地址、配平后的产物数量与各原料数量 */
    public record Plan(List<FactoryPanelBehaviour> connectTargets, String address, int k,
                       int outputAmount, Map<FactoryPanelPosition, Integer> inputs) {}

    /** 选择入口：full 为完整匹配配方集合（RecipeMatcher.match 输出），candidates 为地址候选列表
     * （当前地址 + 剪贴板，调用方收集），monitored 为仪表监控的产物，currentAddress 为当前面板地址
     * （无候选命中时保持原值），panelPosition 仅用于日志。 */
    public static Plan pick(RecipeMatcher.Result.Full full, List<String> candidates, ItemStack monitored,
                            String currentAddress, FactoryPanelPosition panelPosition) {
        List<ResourceLocation> fullTypes = full.types();
        List<String> fullTitles = full.titles();
        List<List<FactoryPanelBehaviour>> fullAllocated = full.allocated();
        List<List<Integer>> fullSlotCounts = full.slotCounts();
        List<Integer> fullOutputCounts = full.outputCounts();
        // 上游层数与候选地址无关，一次预计算（供同分配方 tiebreak 与回退使用）
        int[] recipeDepths = new int[fullAllocated.size()];
        for (int i = 0; i < fullAllocated.size(); i++)
            recipeDepths[i] = UpstreamDepth.ofRecipe(fullAllocated.get(i));
        // 地址选择（主分/全分两级）：主分 = 种类路径/显示名子串分，全分 = 主分 + 产物名/注册名/颜色词分。
        // 跨配方族只比主分（辅分无效 → 剪贴板顺序主导，染色颜色分不会压过其他配方族的地址）；
        // 同配方族内比全分（辅分生效 → 可指定族内地址，如"染色机-黄色"赢"染色机-白色"）。
        // 三级决胜：① 分数（跨族主分 / 同族全分）② 同分比上游层数（小者胜，原料更接近源头）
        // ③ 层数相同 → 保持先出现的候选（剪贴板顺序）。连接跟随胜出的地址 —— 连接该命中配方。
        // 无任何候选命中则地址保持原值不动，回退上游层数最小的完整匹配配方（同层数取第一个）。
        String address = currentAddress;
        List<FactoryPanelBehaviour> connectTargets = null;
        int chosenIndex = -1;
        AddressMatcher.Score best = null;
        int bestDepth = Integer.MAX_VALUE;
        for (String candidate : candidates) {
            for (int i = 0; i < fullTypes.size(); i++) {
                AddressMatcher.Score score = AddressMatcher.score(
                        candidate, fullTypes.get(i), fullTitles.get(i), monitored);
                if (score.main() == 0)
                    continue;
                if (best != null) {
                    int cmp = fullTypes.get(i).equals(fullTypes.get(chosenIndex))
                            ? Integer.compare(score.full(), best.full())
                            : Integer.compare(score.main(), best.main());
                    if (cmp < 0 || (cmp == 0 && recipeDepths[i] >= bestDepth))
                        continue;
                }
                best = score;
                bestDepth = recipeDepths[i];
                address = candidate;
                connectTargets = fullAllocated.get(i);
                chosenIndex = i;
                LOGGER.debug("gauge_auto_link: matched recipe address '{}' for gauge panel {} (recipe type {} ({}), main {}, full {}, depth {})",
                        candidate, panelPosition, fullTypes.get(i), fullTitles.get(i),
                        score.main(), score.full(), recipeDepths[i]);
            }
        }
        if (connectTargets == null) {
            // 无候选命中：地址保持原值不动，回退上游层数最小的完整匹配配方（同层数取第一个）
            chosenIndex = 0;
            bestDepth = recipeDepths[0];
            for (int i = 1; i < fullAllocated.size(); i++)
                if (recipeDepths[i] < bestDepth) {
                    bestDepth = recipeDepths[i];
                    chosenIndex = i;
                }
            connectTargets = fullAllocated.get(chosenIndex);
            LOGGER.debug("gauge_auto_link: no address candidate matched, keeping address '{}', connecting shallowest full match, recipe type {} ({}, depth {})",
                    address, fullTypes.get(chosenIndex), fullTitles.get(chosenIndex), bestDepth);
        }
        // 数量配平：k = min(⌊64/产物数⌋, 各原料槽 ⌊64/需求份数⌋)，至少 1；
        // 产物数量 = 产物数×k，每个原料连接 = 需求份数×k，产物与所有原料均不超过上限
        int outCount = fullOutputCounts.get(chosenIndex);
        int k = MAX_AMOUNT / outCount;
        List<Integer> slotCounts = fullSlotCounts.get(chosenIndex);
        for (int count : slotCounts)
            k = Math.min(k, MAX_AMOUNT / count);
        k = Math.max(1, k);
        int outputAmount = outCount * k;
        Map<FactoryPanelPosition, Integer> inputs = new HashMap<>();
        for (int i = 0; i < connectTargets.size(); i++)
            inputs.put(connectTargets.get(i).getPanelPosition(), slotCounts.get(i) * k);
        return new Plan(connectTargets, address, k, outputAmount, inputs);
    }
}
