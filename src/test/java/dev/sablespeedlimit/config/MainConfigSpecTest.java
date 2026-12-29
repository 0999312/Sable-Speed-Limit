package dev.sablespeedlimit.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import dev.sablespeedlimit.dimension.DimensionFilter.Mode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MainConfigSpecTest {
    private SpeedLimitConfig correctAndRead(CommentedConfig config) {
        MainConfigSpec.SPEC.correct(config);
        assertTrue(MainConfigSpec.SPEC.isCorrect(config));
        return MainConfigSpec.copy(config);
    }

    @Test
    void generatedDefaultsRoundTripThroughToml() {
        CommentedConfig config = new TomlParser().parse("");
        assertEquals(SpeedLimitConfig.DEFAULT, correctAndRead(config));
        CommentedConfig parsed = new TomlParser().parse(new TomlWriter().writeToString(config));
        assertEquals(3, parsed.size());
        assertEquals("NONE", parsed.get("mode"));
        assertEquals(List.of(), parsed.get("patterns"));
        assertEquals(List.of(List.of(128.0, 0.0), List.of(340.0, 60.0),
                List.of(345.0, 35.0), List.of(1024.0, 100.0)), parsed.get("segments"));
        assertEquals("sable_speed_limit/main.toml", MainConfigSpec.FILE);
    }

    @Test
    void badModeAndOneBadPatternResetTheirFieldsButKeepTheShortCurve() {
        CommentedConfig config = new TomlParser().parse("""
                mode = "whitelist"
                patterns = ["m:*", "m:bad*"]
                segments = [[1, 100], [3.25, 0.6]]
                extra = 1
                """);
        SpeedLimitConfig result = correctAndRead(config);
        assertEquals(Mode.NONE, result.filter().mode());
        assertTrue(result.filter().patterns().isEmpty());
        assertFalse(config.contains("extra"));
        assertEquals(List.of(new SpeedProfile.Segment(1, 100), new SpeedProfile.Segment(3.25, 0.6)),
                result.profile().segments());
    }

    @Test
    void changingTheSourceCannotMutateAPublishedWhitelistOrCurve() {
        CommentedConfig config = new TomlParser().parse("""
                mode = "WHITELIST"
                patterns = ["*:world"]
                segments = [[200, 0]]
                """);
        SpeedLimitConfig snapshot = correctAndRead(config);
        config.<List<String>>get("patterns").clear();
        config.<List<List<Number>>>get("segments").getFirst().clear();
        assertTrue(snapshot.filter().allows("m:world"));
        assertFalse(snapshot.filter().allows("m:other"));
        assertEquals(200, snapshot.profile().hardLimit());
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "[[0, 0]]", "[[1, 10], [1, 20]]", "[[2, 0], [1, 0]]",
            "[[1, 0], [2, 50], [3, 101]]", "[[1, -0.1]]", "[[1, nan]]", "[[inf, 0]]",
            "[[1e-60, 0]]", "[[1e40, 0]]", "[[16777216, 0], [16777217, 0]]",
            "[[1, 0], [2, 0], [3, 0], [4, 0], [5, 0]]", "[[1, \"10\"]]", "[[1, true]]", "[[1]]", "[2, 3]"})
    void invalidPointResetsEntireCurveOnly(String segments) {
        CommentedConfig config = new TomlParser().parse("""
                mode = "BLACKLIST"
                patterns = ["a:*", "a:*"]
                segments = %s
                """.formatted(segments));
        SpeedLimitConfig result = correctAndRead(config);
        assertEquals(SpeedProfile.DEFAULT, result.profile());
        assertEquals(Mode.BLACKLIST, result.filter().mode());
        assertEquals(List.of("a:*", "a:*"), config.get("patterns"));
        assertFalse(result.filter().allows("a:world"));
    }
}
