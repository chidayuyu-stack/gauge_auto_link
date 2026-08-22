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
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockEntity;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import com.simibubi.create.content.logistics.AddressEditBox;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConfigurationPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnection;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelScreen;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

@Mixin(FactoryPanelScreen.class)
public abstract class FactoryPanelScreenMixin extends AbstractSimiScreen {
    @Shadow private FactoryPanelBehaviour behaviour;
    @Shadow private AddressEditBox addressBox;
    @Unique private static final Logger LOGGER = LoggerFactory.getLogger("gauge_auto_link");
    @Unique private static final int WINDOW_WIDTH = AllGuiTextures.FACTORY_GAUGE_BOTTOM.getWidth();
    @Unique private static final int BUTTON_SIZE = 8;
    /** 按钮右上角内缩距离 */
    @Unique private static final int BUTTON_MARGIN = 25;
    /** 缺失原料图标列相对按钮的水平偏移 */
    @Unique private static final int MISSING_ICON_OFFSET = BUTTON_SIZE + 2 + 10;
    /** 缺失原料图标最大显示数，超出部分以 +N 文本省略 */
    @Unique private static final int MISSING_ICON_LIMIT = 9;
    /** 原料/产物数量上限，与 Create UI 调节上限一致 */
    @Unique private static final int MAX_AMOUNT = 64;
    /** 无配方红字提示显示时长（tick，3 秒） */
    @Unique private static final int NO_RECIPE_TIP_DURATION = 60;
    /** 部分匹配或零匹配时缺失的原料物品（点击后填充，renderWindow 绘制） */
    @Unique private List<Item> gauge_auto_link$missingItems = List.of();
    /** 无配方提示文本（加号按钮右侧红字，3 秒后消失） */
    @Unique private String gauge_auto_link$noRecipeTip = "";
    /** 无配方提示截止 tick */
    @Unique private int gauge_auto_link$noRecipeTipUntil = -1;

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

        // 缺失原料时，按钮右侧竖排显示缺失原料图标（红底，hover 显示名字），最多 MISSING_ICON_LIMIT 个
        int shown = Math.min(MISSING_ICON_LIMIT, gauge_auto_link$missingItems.size());
        for (int i = 0; i < shown; i++) {
            int ix = x + MISSING_ICON_OFFSET;
            int iy = y - 1 + i * 18;
            graphics.fill(ix - 1, iy - 1, ix + 17, iy + 17, 0x55FF4444);
            ItemStack stack = new ItemStack(gauge_auto_link$missingItems.get(i));
            graphics.renderItem(stack, ix, iy);
            if (mouseX >= ix - 1 && mouseX < ix + 17 && mouseY >= iy - 1 && mouseY < iy + 17)
                graphics.renderTooltip(font, stack.getHoverName(), mouseX, mouseY);
        }
        if (gauge_auto_link$missingItems.size() > shown)
            graphics.drawString(font, "+" + (gauge_auto_link$missingItems.size() - shown),
                    x + MISSING_ICON_OFFSET + 2, y - 1 + shown * 18, 0xFFFF4444);

        // 无配方提示：屏幕下方居中红字（3 秒后消失），风格对齐 Create 的红字状态标签
        if (!gauge_auto_link$noRecipeTip.isEmpty()
                && gauge_auto_link$noRecipeTipUntil > minecraft.gui.getGuiTicks()) {
            int tipX = (graphics.guiWidth() - font.width(gauge_auto_link$noRecipeTip)) / 2;
            graphics.drawString(font, gauge_auto_link$noRecipeTip, tipX, graphics.guiHeight() - 18, 0xFFFF5555);
        }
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
        Stream<GaugeAutoLinkJeiPlugin.RecipeInputInfo> recipeInputStream = monitored.isEmpty() || !ModList.get().isLoaded("jei")
                ? Stream.empty()
                : GaugeAutoLinkJeiPlugin.getRecipeInputStream(monitored);
        Iterator<GaugeAutoLinkJeiPlugin.RecipeInputInfo> recipeInputs = recipeInputStream.iterator();
        if (!recipeInputs.hasNext()) {
            // 空物品静默（误操作）；有物品但无配方时声音 + 加号按钮右侧红字提示
            if (monitored.isEmpty()) {
                LOGGER.debug("gauge_auto_link: no item monitored, skipping connectable panel scan");
                return;
            }
            if (ModList.get().isLoaded("jei")) {
                gauge_auto_link$noRecipeTip = "No known recipes for " + monitored.getHoverName().getString();
            } else {
                gauge_auto_link$noRecipeTip = "JEI is not installed - cannot look up recipes";
            }
            gauge_auto_link$noRecipeTipUntil = minecraft.gui.getGuiTicks() + NO_RECIPE_TIP_DURATION;
            AllSoundEvents.DENY.playAt(level, behaviour.panelBE().getBlockPos(), 1, 1, false);
            LOGGER.debug("gauge_auto_link: no JEI recipe inputs known for {}, skipping connectable panel scan",
                    monitored.getHoverName().getString());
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
                } else {
                    missing.addAll(slot);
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
                gauge_auto_link$missingItems = firstMissing;
                LOGGER.debug("gauge_auto_link: no panel matched, showing first recipe's {} missing items, recipe type {} ({})",
                        firstMissing.size(), firstType, firstTitle);
            } else {
                gauge_auto_link$missingItems = missingPartial;
                LOGGER.debug("gauge_auto_link: partial match, missing {} raw items, not connecting, recipe type {} ({})",
                        missingPartial.size(), partialType, partialTitle);
            }
            AllSoundEvents.DENY.playAt(level, center, 1, 1, false);
            return;
        }
        gauge_auto_link$missingItems = List.of();
        // 打印所有完整匹配配方的类型（uid + 显示名）
        List<String> fullTypesDesc = new ArrayList<>();
        for (int i = 0; i < fullTypes.size(); i++)
            fullTypesDesc.add(fullTypes.get(i) + " (" + fullTitles.get(i) + ")");
        LOGGER.debug("gauge_auto_link: full match recipe types {}", fullTypesDesc);
        // 连接成功：打印当前仪表面板配方地址输入框的全部候选地址
        List<String> candidates = gauge_auto_link$collectAddressCandidates(behaviour.recipeAddress);
        LOGGER.debug("gauge_auto_link: gauge panel {} recipe address candidates {}",
                behaviour.getPanelPosition(), candidates);
        // 地址选择（剪贴板顺序优先）：按剪贴板顺序扫描候选地址（首项即当前地址），
        // 第一个命中任一完整匹配配方类型的地址被选中；连接跟随地址 —— 连接该命中配方。
        // 选中地址与当前地址相同则跳过设置（已匹配）；无任何候选命中则地址保持原值不动，回退连接第一个完整匹配配方。
        String address = behaviour.recipeAddress;
        List<FactoryPanelBehaviour> connectTargets = null;
        int chosenIndex = -1;
        outer:
        for (String candidate : candidates) {
            for (int i = 0; i < fullTypes.size(); i++) {
                if (gauge_auto_link$addressMatchScore(candidate, fullTypes.get(i), fullTitles.get(i),
                        behaviour.getFilter()) > 0) {
                    address = candidate;
                    connectTargets = fullAllocated.get(i);
                    chosenIndex = i;
                    LOGGER.debug("gauge_auto_link: matched recipe address '{}' for gauge panel {} (recipe type {} ({}))",
                            candidate, behaviour.getPanelPosition(), fullTypes.get(i), fullTitles.get(i));
                    break outer;
                }
            }
        }
        if (connectTargets == null) {
            // 无候选命中：地址保持原值不动，回退连接第一个完整匹配配方
            connectTargets = fullAllocated.get(0);
            chosenIndex = 0;
            LOGGER.debug("gauge_auto_link: no address candidate matched, keeping address '{}', connecting first full match, recipe type {} ({})",
                    behaviour.recipeAddress, fullTypes.get(0), fullTitles.get(0));
        }
        // 声音反馈：完整匹配 → 连接音
        if (minecraft.player != null)
            minecraft.player.playSound(SoundEvents.AMETHYST_BLOCK_PLACE, 1, 1);

        // 先发连接包建立所有连接，再发配置包（服务端按序处理：配置包执行时连接已存在，原料数量才能生效）
        for (FactoryPanelBehaviour target : connectTargets) {
            LOGGER.debug("gauge_auto_link: auto-connecting {} to {}", target.getPanelPosition(), behaviour.getPanelPosition());
            CatnipServices.NETWORK.sendToServer(new FactoryPanelConnectionPacket(
                    target.getPanelPosition(), behaviour.getPanelPosition(), false));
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
        FactoryPanelConfigurationPacket packet = new FactoryPanelConfigurationPacket(
                behaviour.getPanelPosition(), address, inputs,
                behaviour.activeCraftingArrangement, outputAmount,
                behaviour.promiseClearingInterval, null, false, false, false);
        CatnipServices.NETWORK.sendToServer(packet);
        // 同步客户端状态：数量 + 地址（行为字段与当前 GUI 地址框立即显示）
        behaviour.recipeOutput = outputAmount;
        // 本地模拟服务端状态：新连接直接写入 targetedBy（配平数量），使 GUI 的 updateConfigs 与
        // 关闭 GUI 时 sendIt 发出的都是真值，避免网络时序（同步慢于配置包处理）下被 GUI 快照回滚；
        // 服务端同步包返回后覆盖为最终一致
        for (int i = 0; i < connectTargets.size(); i++)
            behaviour.targetedBy.put(connectTargets.get(i).getPanelPosition(),
                    new FactoryPanelConnection(connectTargets.get(i).getPanelPosition(), slotCounts.get(i) * k));
        // 地址覆盖：选中地址与当前地址不同才设置（相同 = 当前地址已匹配，跳过）
        if (!address.equals(behaviour.recipeAddress)) {
            behaviour.recipeAddress = address;
            addressBox.setValue(address);
        }
        LOGGER.debug("gauge_auto_link: balanced gauge panel {} k={}, output {}, inputs {}",
                behaviour.getPanelPosition(), k, outputAmount, inputs);
    }

    /** 候选地址的匹配分数：配方种类路径（去命名空间，如 crafting）与显示名在地址中的出现次数总和（忽略大小写）；
     * 反向匹配：地址为关键词的简称子串（如"搅拌"是"自动搅拌"的子串）也计一次，要求地址至少 2 字符防误匹配。
     * 染色产物（如红色羊毛）额外加入颜色词（英文名与本地化显示名，如 red / 红色）。0 = 不匹配。 */
    @Unique
    private static int gauge_auto_link$addressMatchScore(String address, ResourceLocation type, String title,
                                                         ItemStack output) {
        String lower = address.toLowerCase(Locale.ROOT);
        int score = 0;
        List<String> keywords = new ArrayList<>(List.of(type.getPath(), title));
        // 染色产物：加入颜色词（英文名 + 当前语言显示名），地址如"红色-羊毛" / "red-wool" 可命中
        DyeColor color = DyeColor.getColor(output);
        if (color != null) {
            keywords.add(color.getName());
            keywords.add(Component.translatable("color.minecraft." + color.getName()).getString());
        }
        for (String keyword : keywords) {
            String key = keyword.toLowerCase(Locale.ROOT);
            boolean forward = false;
            for (int idx = lower.indexOf(key); idx != -1; idx = lower.indexOf(key, idx + key.length())) {
                score++;
                forward = true;
            }
            // 反向：地址是关键词的简称子串（至少 2 字符，且未正向命中时避免重复计分）
            if (!forward && lower.length() >= 2 && key.indexOf(lower) != -1)
                score++;
        }
        return score;
    }

    /** 收集配方地址输入框的全部候选地址，与 Create AddressEditBoxHelper 规则一致：
     * 当前面板地址 + 背包中的剪贴板 + 附近 32 格内剪贴板方块中 "#xxx" 形式的条目（去重、保留顺序）。 */
    @Unique
    private static List<String> gauge_auto_link$collectAddressCandidates(String localAddress) {
        List<String> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (localAddress != null && seen.add(localAddress))
            candidates.add(localAddress);
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null)
            return candidates;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++)
            gauge_auto_link$appendAddresses(candidates, seen, player.getInventory().getItem(i));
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
                gauge_auto_link$appendAddresses(candidates, seen, cbe.components());
        }
        return candidates;
    }

    @Unique
    private static void gauge_auto_link$appendAddresses(List<String> candidates, Set<String> seen, ItemStack item) {
        if (item == null || !AllBlocks.CLIPBOARD.isIn(item))
            return;
        gauge_auto_link$appendAddresses(candidates, seen, item.getComponents());
    }

    @Unique
    private static void gauge_auto_link$appendAddresses(List<String> candidates, Set<String> seen, DataComponentMap components) {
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
