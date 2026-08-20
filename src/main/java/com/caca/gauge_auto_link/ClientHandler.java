package com.caca.gauge_auto_link;

import com.mojang.math.Axis;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.filter.FilterItem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.minecraft.core.particles.DustParticleOptions;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Gauge_auto_link.MODID, value = Dist.CLIENT)
public final class ClientHandler {
    private static final ResourceLocation WRENCH_ID = ResourceLocation.parse("create:wrench");
    private static final ResourceLocation FACTORY_GAUGE_ID = ResourceLocation.parse("create:factory_gauge");
    private static final Vector3f GREEN = new Vector3f(0.208f, 1.0f, 0.353f);
    private static final DustParticleOptions DUST = new DustParticleOptions(GREEN, 0.8f);
    private static final List<BlockPos> matches = new ArrayList<>();
    private static final RandomSource random = RandomSource.create();
    private static int ticksUntilScan;
    private static Level trackedLevel;

    private ClientHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level != trackedLevel) {
            trackedLevel = level;
            matches.clear();
            ticksUntilScan = 0;
        }

        if (level == null || minecraft.player == null || minecraft.screen != null || !Config.ENABLED.get()) {
            matches.clear();
            ticksUntilScan = 0;
            return;
        }

        ItemStack offhand = minecraft.player.getOffhandItem();
        if (!minecraft.player.isCrouching()
                || offhand.isEmpty()
                || !isItem(minecraft.player.getMainHandItem(), WRENCH_ID)) {
            matches.clear();
            ticksUntilScan = 0;
            return;
        }

        if (ticksUntilScan-- > 0) {
            return;
        }
        ticksUntilScan = Math.max(0, Config.REFRESH_INTERVAL.get() - 1);
        scan(minecraft, level);
    }

    private static void scan(Minecraft minecraft, Level level) {
        matches.clear();
        ItemStack offhand = minecraft.player.getOffhandItem();
        if (!minecraft.player.isCrouching()
                || offhand.isEmpty()
                || !isItem(minecraft.player.getMainHandItem(), WRENCH_ID)) {
            return;
        }

        int radius = Config.SCAN_RADIUS.get();
        BlockPos origin = minecraft.player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -radius, -radius),
                origin.offset(radius, radius, radius))) {
            if (!level.isLoaded(pos) || !isBlock(level.getBlockState(pos), FACTORY_GAUGE_ID)) {
                continue;
            }
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity instanceof FactoryPanelBlockEntity factoryPanel
                    && matchesAnyPanel(factoryPanel, offhand)) {
                matches.add(pos.immutable());
                spawnParticles(level, Vec3.atCenterOf(pos));
            }
        }
    }

    private static boolean matchesAnyPanel(FactoryPanelBlockEntity factoryPanel, ItemStack offhand) {
        if (factoryPanel.panels == null) {
            return false;
        }
        for (FactoryPanelBehaviour panel : factoryPanel.panels.values()) {
            if (!panel.isActive()) {
                continue;
            }
            ItemStack filter = panel.getFilter();
            if (!filter.isEmpty()
                    && !(filter.getItem() instanceof FilterItem)
                    && BuiltInRegistries.ITEM.getKey(filter.getItem()).equals(BuiltInRegistries.ITEM.getKey(offhand.getItem()))) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (matches.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.screen != null) {
            return;
        }

        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 cameraPosition = camera.getPosition();
        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();
        Vector3f look = camera.getLookVector();
        GuiGraphics graphics = event.getGuiGraphics();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        double verticalFov = minecraft.options.fov().get();

        for (BlockPos pos : matches) {
            Vec3 direction = Vec3.atCenterOf(pos).subtract(cameraPosition);
            double horizontal = -direction.dot(new Vec3(left.x, left.y, left.z));
            double vertical = direction.dot(new Vec3(up.x, up.y, up.z));
            double forward = direction.dot(new Vec3(look.x, look.y, look.z));
            DirectionIndicatorGeometry.Indicator indicator = DirectionIndicatorGeometry.project(
                    horizontal, vertical, forward, width, height, verticalFov, 16);
            drawIndicator(graphics, indicator);
        }
    }

    private static void drawIndicator(GuiGraphics graphics,
                                      DirectionIndicatorGeometry.Indicator indicator) {
        int x = (int) Math.round(indicator.x());
        int y = (int) Math.round(indicator.y());
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().mulPose(Axis.ZP.rotation((float) indicator.angle()));
        if (indicator.onScreen()) {
            graphics.fill(-1, -6, 2, 7, 0xD935FF5A);
            graphics.fill(-6, -1, 7, 2, 0xD935FF5A);
        } else {
            graphics.fill(-2, -7, 3, 5, 0xD935FF5A);
            graphics.fill(-6, -5, 7, -1, 0xD935FF5A);
        }
        graphics.pose().popPose();
    }

    private static void spawnParticles(Level level, Vec3 center) {
        for (int i = 0; i < Config.PARTICLE_COUNT.get(); i++) {
            level.addParticle(DUST,
                    center.x + (random.nextDouble() - 0.5) * 0.5,
                    center.y + (random.nextDouble() - 0.5) * 0.5,
                    center.z + (random.nextDouble() - 0.5) * 0.5,
                    0, 0.02, 0);
        }
    }

    private static boolean isItem(ItemStack stack, ResourceLocation id) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id);
    }

    private static boolean isBlock(BlockState state, ResourceLocation id) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(id);
    }
}
