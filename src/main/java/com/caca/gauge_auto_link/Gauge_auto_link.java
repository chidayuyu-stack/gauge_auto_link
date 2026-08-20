package com.caca.gauge_auto_link;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

@Mod(Gauge_auto_link.MODID)
public final class Gauge_auto_link {
    public static final String MODID = "gauge_auto_link";

    public Gauge_auto_link(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, Config.SPEC);
    }
}
