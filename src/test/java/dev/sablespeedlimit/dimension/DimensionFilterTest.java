package dev.sablespeedlimit.dimension;

import dev.sablespeedlimit.dimension.DimensionFilter.Mode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DimensionFilterTest {
    @ParameterizedTest
    @CsvSource({
            "minecraft:overworld, minecraft:overworld, true",
            "minecraft:overworld, other:overworld, false",
            "mod_1:*, mod_1:nested/path-2.0, true",
            "mod_1:*, mod_10:world, false",
            "*:id, mod:id, true",
            "*:id, mod:folder/id, false",
            "*:folder/id, a.b-c:folder/id, true",
            "*:*, not_installed:deep/path, true"
    })
    void allowAndDenyUseTheSameWholeFieldMatch(String rule, String id, boolean matches) {
        Set<String> patterns = Set.of(rule);
        assertEquals(matches, new DimensionFilter(Mode.WHITELIST, patterns).allows(id));
        assertEquals(!matches, new DimensionFilter(Mode.BLACKLIST, patterns).allows(id));
        assertTrue(new DimensionFilter(Mode.NONE, patterns).allows(id));
    }

    @Test
    void emptyListsAndMultipleRulesUseOrSemantics() {
        assertTrue(new DimensionFilter(Mode.NONE, Set.of()).allows("a:b"));
        assertTrue(new DimensionFilter(Mode.BLACKLIST, Set.of()).allows("a:b"));
        assertFalse(new DimensionFilter(Mode.WHITELIST, Set.of()).allows("a:b"));
        DimensionFilter filter = new DimensionFilter(Mode.WHITELIST, Set.of("m:*", "*:id"));
        assertTrue(filter.allows("m:other"));
        assertTrue(filter.allows("n:id"));
        assertFalse(filter.allows("n:other"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "id", ":id", "m:", "M:id", "m:a:b", "m/i:b", "m:foo*", "a*:id", " m:id", "m:id "})
    void invalidSyntaxIsNeverNormalized(String invalid) {
        assertThrows(IllegalArgumentException.class, () -> new DimensionFilter(Mode.NONE, Set.of(invalid)));
        assertFalse(new DimensionFilter(Mode.WHITELIST, Set.of("*:*")).allows(invalid));
    }
}
