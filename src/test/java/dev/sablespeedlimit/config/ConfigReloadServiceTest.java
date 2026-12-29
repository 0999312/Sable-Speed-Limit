package dev.sablespeedlimit.config;

import dev.sablespeedlimit.dimension.DimensionFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class ConfigReloadServiceTest {
    private static final String ID = "m:world";
    private static final String RULE = """
            {"dimension":"m:world", "segments":[[80,0]]}
            """;
    private static final SpeedLimitConfig MAIN = new SpeedLimitConfig(SpeedLimitConfig.DEFAULT.filter(),
            new SpeedProfile(List.of(new SpeedProfile.Segment(240, 0))));

    @Test
    void commandsDoNotStartAMissingSessionOrExposeDefaults() {
        assertFalse(NeoForgeConfig.requestReload());
        assertTrue(NeoForgeConfig.status(ID).isEmpty());
    }

    @Test
    void manualRescanQueuesEvenWithoutEditsButStopsWithTheSession(@TempDir Path root) throws Exception {
        var session = new ConfigReloadService(root, MAIN);
        try (session) {
            var before = session.status(ID).orElseThrow();
            assertTrue(session.requestReload());
            assertTrue(session.reloadPending());
            drainWithoutChange(session);
            assertEquals(before, session.status(ID).orElseThrow());
        }
        assertFalse(session.requestReload());
        assertTrue(session.status(ID).isEmpty());
    }

    @Test
    void duplicatesFallBackOnStartupAndRecoveryAndDeletionNeedNoCommand(@TempDir Path root) throws Exception {
        Path first = Files.writeString(root.resolve("one.json"), RULE);
        Path conflict = Files.writeString(root.resolve("two.json"), RULE);
        try (var session = new ConfigReloadService(root, MAIN)) {
            assertEquals(240, session.resolve(ID).profile().orElseThrow().hardLimit());
            Files.delete(conflict);
            publishNext(session);
            assertEquals(80, session.resolve(ID).profile().orElseThrow().hardLimit());
            Files.delete(first);
            publishNext(session);
            assertEquals(240, session.resolve(ID).profile().orElseThrow().hardLimit());
        }
    }

    @Test
    void pendingMainAndJsonArePublishedTogetherOnlyOnTick(@TempDir Path root) throws Exception {
        Path file = Files.writeString(root.resolve("one.json"), RULE);
        try (var session = new ConfigReloadService(root, MAIN)) {
            var before = session.resolve(ID);
            var published = session.status(ID).orElseThrow();
            Files.writeString(file, RULE.replace("80", "90"));
            session.updateMain(SpeedLimitConfig.DEFAULT);
            session.updateMain(new SpeedLimitConfig(new DimensionFilter(
                    DimensionFilter.Mode.WHITELIST, Set.of(ID)), SpeedProfile.DEFAULT));
            assertTrue(session.requestReload());
            assertEquals(published, session.status(ID).orElseThrow());
            assertEquals(before, session.resolve(ID));
            assertTrue(session.resolve("m:other").enabled());
            publishNext(session);
            var after = session.resolve(ID);
            assertEquals(before.generation() + 1, after.generation());
            assertEquals(90, after.profile().orElseThrow().hardLimit());
            assertFalse(session.resolve("m:other").enabled());
            var status = session.status(ID).orElseThrow();
            assertEquals(after.generation(), status.generation());
            assertEquals(DimensionFilter.Mode.WHITELIST, status.mode());
            assertEquals(after.profile().orElseThrow(), status.profile());
        }
    }

    @Test
    void hotConflictKeepsBothOldTablesUntilTheConflictingFileIsRemoved(@TempDir Path root) throws Exception {
        Path first = Files.writeString(root.resolve("one.json"), RULE);
        try (var session = new ConfigReloadService(root, MAIN)) {
            var before = session.resolve(ID);
            Files.writeString(root.resolve("second.json"), RULE.replace("80", "90"));
            session.updateMain(SpeedLimitConfig.DEFAULT);
            drainWithoutChange(session);
            assertEquals(before, session.resolve(ID));
            assertEquals(240, session.resolve("m:other").profile().orElseThrow().hardLimit());
            Files.delete(first);
            publishNext(session);
            assertEquals(90, session.resolve(ID).profile().orElseThrow().hardLimit());
            assertEquals(1024, session.resolve("m:other").profile().orElseThrow().hardLimit());
        }
    }

    private static void drainWithoutChange(ConfigReloadService session) throws InterruptedException {
        while (session.reloadPending()) {
            assertFalse(session.applyPending());
            Thread.sleep(20);
        }
    }

    private static void publishNext(ConfigReloadService session) throws InterruptedException {
        while (!session.applyPending()) {
            Thread.sleep(20);
        }
    }
}
