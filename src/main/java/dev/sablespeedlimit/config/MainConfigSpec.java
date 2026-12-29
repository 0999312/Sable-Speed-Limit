package dev.sablespeedlimit.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import dev.sablespeedlimit.dimension.DimensionFilter;
import dev.sablespeedlimit.dimension.DimensionFilter.Mode;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** 由 FML 按键纠正并写回；不能用 defineList 逐项丢弃非法端点。 */
final class MainConfigSpec {
    static final String FILE = "sable_speed_limit/main.toml";

    static final ModConfigSpec SPEC;

    private MainConfigSpec() {}

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("NONE disables filtering only. BLACKLIST excludes matches; WHITELIST includes them.")
                .define("mode", Mode.NONE.name(),
                        value -> Arrays.stream(Mode.values()).anyMatch(m -> m.name().equals(value)));
        builder.comment("Exact namespace:path, namespace:*, *:path or *:*.")
                .define("patterns", List.<String>of(), value -> value instanceof List<?> list
                        && list.stream().allMatch(DimensionFilter::isValidPattern));
        builder.comment("1-4 [speed in blocks/second, resistance percent] pairs. Last speed is the cap.")
                .define("segments", SpeedProfile.DEFAULT.segments().stream()
                        .map(point -> List.of(point.speed(), point.resistancePercent())).toList(),
                        MainConfigSpec::validSegments);
        SPEC = builder.build();
    }

    private static boolean validSegments(Object value) {
        try {
            SpeedProfile.fromRows(value);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** 事件中的值已经过 SPEC 逐键纠正，两个列表在这里脱离配置对象。 */
    static SpeedLimitConfig copy(UnmodifiableConfig source) {
        Mode mode = Mode.valueOf(source.get("mode"));
        DimensionFilter filter = new DimensionFilter(mode, Set.copyOf(source.<List<String>>get("patterns")));
        return new SpeedLimitConfig(filter, SpeedProfile.fromRows(source.get("segments")));
    }
}
