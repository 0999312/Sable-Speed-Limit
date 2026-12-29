package dev.sablespeedlimit.config;

import dev.sablespeedlimit.dimension.DimensionFilter;

import java.util.Objects;
import java.util.Set;

/** 一次主配置事件的不可变副本，不保留 NightConfig 的列表或 NeoForge 配置句柄。 */
public record SpeedLimitConfig(DimensionFilter filter, SpeedProfile profile) {
    public static final SpeedLimitConfig DEFAULT = new SpeedLimitConfig(
            new DimensionFilter(DimensionFilter.Mode.NONE, Set.of()), SpeedProfile.DEFAULT);

    public SpeedLimitConfig {
        Objects.requireNonNull(filter);
        Objects.requireNonNull(profile);
    }
}
