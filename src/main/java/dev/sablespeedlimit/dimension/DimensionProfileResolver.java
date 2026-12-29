package dev.sablespeedlimit.dimension;

import dev.sablespeedlimit.config.SpeedLimitConfig;
import dev.sablespeedlimit.config.SpeedProfile;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** 读线程只取一次 volatile 快照。重载时主表、名单和全部覆盖共同换代。 */
public final class DimensionProfileResolver {
    public record Rules(SpeedLimitConfig main, Map<String, SpeedProfile> overrides) {
        public Rules {
            Objects.requireNonNull(main);
            overrides = Map.copyOf(overrides);
            for (String id : overrides.keySet()) {
                if (!DimensionFilter.isValidId(id)) {
                    throw new IllegalArgumentException("Expected exact dimension ID: " + id);
                }
            }
        }
    }

    public record Resolution(long generation, Optional<SpeedProfile> profile) {
        public boolean enabled() {
            return profile.isPresent();
        }
    }

    /** 名单禁用时仍可查看所配置的曲线；放行也不代表物理后端正在运行。 */
    public record Status(long generation, String dimensionId, DimensionFilter.Mode mode,
                         boolean allowed, boolean overridden, SpeedProfile profile) {}

    private record Snapshot(long generation, Rules rules) {}

    private volatile Snapshot current = new Snapshot(0, new Rules(SpeedLimitConfig.DEFAULT, Map.of()));

    /** 仅在启动或服务端刻边界发布，不在查表路径上读配置或加锁。 */
    public synchronized boolean reload(Rules rules) {
        Objects.requireNonNull(rules);
        Snapshot previous = current;
        if (rules.equals(previous.rules())) {
            return false;
        }
        current = new Snapshot(previous.generation() + 1, rules);
        return true;
    }

    public Resolution resolve(String id) {
        Snapshot snapshot = current;
        Rules rules = snapshot.rules();
        if (!rules.main().filter().allows(id)) {
            return new Resolution(snapshot.generation(), Optional.empty());
        }
        SpeedProfile profile = rules.overrides().getOrDefault(id, rules.main().profile());
        return new Resolution(snapshot.generation(), Optional.of(profile));
    }

    public Status status(String id) {
        Snapshot snapshot = current;
        Rules rules = snapshot.rules();
        DimensionFilter filter = rules.main().filter();
        SpeedProfile override = rules.overrides().get(id);
        return new Status(snapshot.generation(), id, filter.mode(), filter.allows(id),
                override != null, override != null ? override : rules.main().profile());
    }
}
