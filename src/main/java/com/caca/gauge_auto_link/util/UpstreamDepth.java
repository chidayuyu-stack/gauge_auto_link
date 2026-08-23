package com.caca.gauge_auto_link.util;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 仪表面板的上游供给链深度：沿 targetedBy（已建立连接）向源头上溯的递归层数，无上游 = 0。
 * 深度小 = 供给链更短（更接近源头），用于槽位分配与同分配方 tiebreak 的优先级。 */
public final class UpstreamDepth {
    private UpstreamDepth() {}

    /** 配方上游最大层数：其全部原料面板深度的最大值 */
    public static int ofRecipe(List<FactoryPanelBehaviour> allocated) {
        int depth = 0;
        for (FactoryPanelBehaviour panel : allocated)
            depth = Math.max(depth, ofPanel(panel));
        return depth;
    }

    /** 面板的上游递归深度（基于客户端当前连接快照 targetedBy） */
    public static int ofPanel(FactoryPanelBehaviour panel) {
        return ofPanel(panel.getPanelPosition(), new HashSet<>());
    }

    private static int ofPanel(FactoryPanelPosition position, Set<FactoryPanelPosition> visited) {
        FactoryPanelBehaviour panel = getPanel(position);
        if (panel == null || !visited.add(position))
            return 0;
        if (panel.targetedBy.isEmpty())
            return 0;
        int depth = 0;
        for (FactoryPanelPosition upstream : panel.targetedBy.keySet())
            depth = Math.max(depth, ofPanel(upstream, visited));
        visited.remove(position);
        return 1 + depth;
    }

    /** 按需从世界取指定位置的面板 behaviour（单点查询，沿连接链递归时调用，无需整圈扫描）。
     * 注意：panels 的 key 是 PanelSlot 枚举而非 FactoryPanelPosition，误用 position 作 key 会静默返回 null。 */
    private static FactoryPanelBehaviour getPanel(FactoryPanelPosition position) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = (ClientLevel) mc.level;
        if (level == null)
            return null;
        BlockPos pos = position.pos();
        if (!level.isLoaded(pos))
            return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof FactoryPanelBlockEntity pbe)
            return pbe.panels.get(position.slot());
        return null;
    }
}
