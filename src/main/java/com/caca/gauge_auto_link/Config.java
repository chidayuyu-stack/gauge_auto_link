package com.caca.gauge_auto_link;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("Enable gauge auto link")
            .define("enabled", true);

    public static final ModConfigSpec.IntValue SCAN_RADIUS = BUILDER
            .comment("Gauge scan radius in blocks")
            .defineInRange("scanRadius", 16, 1, 32);

    public static final ModConfigSpec.IntValue REFRESH_INTERVAL = BUILDER
            .comment("Gauge scan interval in ticks")
            .defineInRange("refreshInterval", 10, 1, 40);

    public static final ModConfigSpec.IntValue PARTICLE_COUNT = BUILDER
            .comment("Green dust particles per matching gauge")
            .defineInRange("particleCount", 3, 0, 10);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private Config() {
    }
}
