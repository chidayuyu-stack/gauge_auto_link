package com.caca.gauge_auto_link.mixin;

import com.caca.gauge_auto_link.jei.GaugeAutoLinkJeiPlugin;
import com.caca.gauge_auto_link.util.AddressPicker;
import com.caca.gauge_auto_link.util.ClipboardAddressCollector;
import com.caca.gauge_auto_link.util.RecipeMatcher;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.logistics.AddressEditBox;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConfigurationPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnection;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelScreen;
import com.simibubi.create.foundation.gui.AllGuiTextures;
import net.createmod.catnip.gui.AbstractSimiScreen;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Iterator;
import java.util.List;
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

    /** 自动连接主流程（薄壳）：获取配方流 → 决策交给 RecipeMatcher（配方集合）与 AddressPicker（地址+配平）
     * → 按结果执行副作用（提示/声音/发包/状态同步）。 */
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
        // 核心决策一：配方集合确定（面板扫描 + 槽位分配）
        RecipeMatcher.Result result = RecipeMatcher.match(behaviour, level, recipeInputs);
        if (result instanceof RecipeMatcher.Result.NoMatch noMatch) {
            // 无完整匹配：不连接，展示缺失原料 + 拒绝音
            gauge_auto_link$missingItems = noMatch.missingItems();
            AllSoundEvents.DENY.playAt(level, behaviour.panelBE().getBlockPos(), 1, 1, false);
            return;
        }
        // 收集候选地址（当前地址 + 背包剪贴板 + 附近 32 格剪贴板方块），供地址选择使用
        List<String> candidates = ClipboardAddressCollector.collect(behaviour.recipeAddress);
        LOGGER.debug("gauge_auto_link: gauge panel {} recipe address candidates {}",
                behaviour.getPanelPosition(), candidates);
        // 核心决策二：地址选择（两级打分，同时确定配方）+ 数量配平
        AddressPicker.Plan plan = AddressPicker.pick((RecipeMatcher.Result.Full) result, candidates,
                behaviour.getFilter(), behaviour.recipeAddress, behaviour.getPanelPosition());
        gauge_auto_link$missingItems = List.of();
        // 声音反馈：完整匹配 → 连接音
        if (minecraft.player != null)
            minecraft.player.playSound(SoundEvents.AMETHYST_BLOCK_PLACE, 1, 1);

        // 先发连接包建立所有连接，再发配置包（服务端按序处理：配置包执行时连接已存在，原料数量才能生效）
        for (FactoryPanelBehaviour target : plan.connectTargets()) {
            LOGGER.debug("gauge_auto_link: auto-connecting {} to {}", target.getPanelPosition(), behaviour.getPanelPosition());
            CatnipServices.NETWORK.sendToServer(new FactoryPanelConnectionPacket(
                    target.getPanelPosition(), behaviour.getPanelPosition(), false));
        }
        FactoryPanelConfigurationPacket packet = new FactoryPanelConfigurationPacket(
                behaviour.getPanelPosition(), plan.address(), plan.inputs(),
                behaviour.activeCraftingArrangement, plan.outputAmount(),
                behaviour.promiseClearingInterval, null, false, false, false);
        CatnipServices.NETWORK.sendToServer(packet);
        // 同步客户端状态：数量 + 地址（行为字段与当前 GUI 地址框立即显示）
        behaviour.recipeOutput = plan.outputAmount();
        // 本地模拟服务端状态：新连接直接写入 targetedBy（配平数量），使 GUI 的 updateConfigs 与
        // 关闭 GUI 时 sendIt 发出的都是真值，避免网络时序（同步慢于配置包处理）下被 GUI 快照回滚；
        // 服务端同步包返回后覆盖为最终一致
        for (FactoryPanelBehaviour target : plan.connectTargets())
            behaviour.targetedBy.put(target.getPanelPosition(),
                    new FactoryPanelConnection(target.getPanelPosition(), plan.inputs().get(target.getPanelPosition())));
        // 地址覆盖：选中地址与当前地址不同才设置（相同 = 当前地址已匹配，跳过）
        if (!plan.address().equals(behaviour.recipeAddress)) {
            behaviour.recipeAddress = plan.address();
            addressBox.setValue(plan.address());
        }
        LOGGER.debug("gauge_auto_link: balanced gauge panel {} k={}, output {}, inputs {}",
                behaviour.getPanelPosition(), plan.k(), plan.outputAmount(), plan.inputs());
    }
}
