package dev.sablespeedlimit.dimension;

import dev.sablespeedlimit.config.SpeedLimitConfig;
import dev.sablespeedlimit.config.SpeedProfile;
import dev.sablespeedlimit.dimension.DimensionFilter.Mode;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Rules;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Status;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DimensionProfileResolverTest {
    private static final String ID = "example_mod:example_id";
    private static final SpeedProfile LOCAL = new SpeedProfile(List.of(new SpeedProfile.Segment(512, 0)));
    private static final Map<String, SpeedProfile> OVERRIDES = Map.of(ID, LOCAL);
    private final DimensionProfileResolver resolver = new DimensionProfileResolver();

    private Rules rules(Mode mode) {
        var filter = new DimensionFilter(mode, Set.of("example_mod:*"));
        return new Rules(new SpeedLimitConfig(filter, SpeedProfile.DEFAULT), OVERRIDES);
    }

    @Test
    void filterIsFinalAndAnOverrideReplacesTheWholeProfile() {
        resolver.reload(rules(Mode.BLACKLIST));
        assertFalse(resolver.resolve(ID).enabled());
        assertTrue(resolver.resolve(ID).profile().isEmpty());
        assertTrue(resolver.resolve("minecraft:overworld").enabled());

        resolver.reload(rules(Mode.WHITELIST));
        assertEquals(LOCAL, resolver.resolve(ID).profile().orElseThrow());
        assertFalse(resolver.resolve("minecraft:overworld").enabled());
        assertEquals(SpeedProfile.DEFAULT, resolver.resolve("example_mod:other").profile().orElseThrow());

        resolver.reload(rules(Mode.NONE));
        assertEquals(512, resolver.resolve(ID).profile().orElseThrow().hardLimit());
        resolver.reload(new Rules(SpeedLimitConfig.DEFAULT, Map.of()));
        assertEquals(1024, resolver.resolve(ID).profile().orElseThrow().hardLimit());
    }

    @Test
    void blockedStatusRetainsJsonSourceEvenWhenTheCurvesAreEqual() {
        var main = rules(Mode.BLACKLIST).main();
        resolver.reload(new Rules(main, Map.of(ID, main.profile())));
        assertEquals(new Status(1, ID, Mode.BLACKLIST, false, true, main.profile()), resolver.status(ID));
        assertTrue(resolver.resolve(ID).profile().isEmpty());
        resolver.reload(new Rules(main, Map.of()));
        assertEquals(new Status(2, ID, Mode.BLACKLIST, false, false, main.profile()), resolver.status(ID));
    }

    @Test
    void snapshotsDoNotRetainMutableSourcesOrAdvanceForIdenticalData() {
        var source = new HashMap<>(OVERRIDES);
        assertTrue(resolver.reload(new Rules(SpeedLimitConfig.DEFAULT, source)));
        var before = resolver.resolve(ID);
        source.clear();
        assertFalse(resolver.reload(new Rules(SpeedLimitConfig.DEFAULT, OVERRIDES)));
        assertEquals(before, resolver.resolve(ID));
        assertThrows(IllegalArgumentException.class, () -> new Rules(SpeedLimitConfig.DEFAULT, Map.of("*:*", LOCAL)));
    }

    @Test
    void concurrentReadersSeeGenerationAndRulesFromTheSameSnapshot() throws Exception {
        Rules enabled = rules(Mode.WHITELIST);
        Rules disabled = new Rules(new SpeedLimitConfig(
                new DimensionFilter(Mode.BLACKLIST, Set.of("*:*")), SpeedProfile.DEFAULT), Map.of());
        resolver.reload(enabled);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var reader = pool.submit(() -> {
                start.countDown();
                for (int i = 0; i < 10_000; i++) {
                    var result = resolver.resolve(ID);
                    assertEquals(result.generation() % 2 == 1, result.enabled());
                    result.profile().ifPresent(profile -> assertEquals(LOCAL, profile));

                    var status = resolver.status(ID);
                    boolean odd = status.generation() % 2 == 1;
                    assertEquals(odd ? Mode.WHITELIST : Mode.BLACKLIST, status.mode());
                    assertEquals(odd, status.allowed());
                    assertEquals(odd, status.overridden());
                    assertEquals(odd ? LOCAL : SpeedProfile.DEFAULT, status.profile());
                }
            });
            assertTrue(start.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 10_000; i++) {
                resolver.reload(i % 2 == 0 ? disabled : enabled);
            }
            reader.get(10, TimeUnit.SECONDS);
        }
    }
}
