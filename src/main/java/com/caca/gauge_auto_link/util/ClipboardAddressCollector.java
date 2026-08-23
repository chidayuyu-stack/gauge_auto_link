package com.caca.gauge_auto_link.util;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockEntity;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 收集配方地址输入框的全部候选地址，与 Create AddressEditBoxHelper 规则一致：
 * 当前面板地址 + 背包中的剪贴板 + 附近 32 格内剪贴板方块中 "#xxx" 形式的条目（去重、保留顺序）。 */
public final class ClipboardAddressCollector {
    private ClipboardAddressCollector() {}

    public static List<String> collect(String localAddress) {
        List<String> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (localAddress != null && seen.add(localAddress))
            candidates.add(localAddress);
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null)
            return candidates;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++)
            appendAddresses(candidates, seen, player.getInventory().getItem(i));
        ClientLevel level = (ClientLevel) mc.level;
        if (level == null)
            return candidates;
        BlockPos origin = player.blockPosition();
        // 扫描附近 32 格球体内的剪贴板方块（点击时执行一次，开销可接受）
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-32, -32, -32), origin.offset(32, 32, 32))) {
            if (!level.isLoaded(pos) || pos.distSqr(origin) > 32 * 32)
                continue;
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof ClipboardBlockEntity cbe)
                appendAddresses(candidates, seen, cbe.components());
        }
        return candidates;
    }

    private static void appendAddresses(List<String> candidates, Set<String> seen, ItemStack item) {
        if (item == null || !AllBlocks.CLIPBOARD.isIn(item))
            return;
        appendAddresses(candidates, seen, item.getComponents());
    }

    private static void appendAddresses(List<String> candidates, Set<String> seen, DataComponentMap components) {
        for (List<ClipboardEntry> page : ClipboardEntry.readAll(components))
            for (ClipboardEntry entry : page) {
                String text = entry.text.getString();
                if (entry.checked || !text.startsWith("#") || text.length() == 1)
                    continue;
                String address = text.substring(1);
                if (address.isBlank())
                    continue;
                String trim = address.trim();
                if (seen.add(trim))
                    candidates.add(trim);
            }
    }
}
