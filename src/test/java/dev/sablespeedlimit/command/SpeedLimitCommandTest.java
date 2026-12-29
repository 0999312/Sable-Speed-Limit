package dev.sablespeedlimit.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.sablespeedlimit.dimension.DimensionFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeedLimitCommandTest {
    private record Source(int permission, String dimension) {
        boolean hasPermission(int required) {
            return permission >= required;
        }
    }

    private final CommandDispatcher<Source> dispatcher = new CommandDispatcher<>();
    private final List<String> queries = new ArrayList<>();
    private int reloads;

    @BeforeEach
    void register() {
        SpeedLimitCommand.registerTree(dispatcher, Source::hasPermission, Source::dimension,
                source -> ++reloads, (source, id) -> {
                    queries.add(id);
                    return 1;
                });
    }

    @Test
    void startupConsoleCanQueueStatusBeforeTheWorldExists() {
        assertEquals("minecraft:overworld", SpeedLimitCommand.dimensionId(null));
    }

    @Test
    void statusIsPublicAndUsesSourceWorldUnlessAnIdIsGiven() throws CommandSyntaxException {
        var player = new Source(0, "minecraft:the_nether");
        dispatcher.execute("sablespeedlimit status", player);
        dispatcher.execute("sablespeedlimit status other:folder/id", player);
        assertEquals(List.of("minecraft:the_nether", "other:folder/id"), queries);
    }

    @Test
    void invalidIdsReachValidationWithoutNormalizationOrTruncation() throws CommandSyntaxException {
        var player = new Source(0, "minecraft:overworld");
        var invalid = List.of("overworld", "M:world", "m:*", "m:world extra");
        for (String id : invalid) {
            dispatcher.execute("sablespeedlimit status " + id, player);
        }
        assertEquals(invalid, queries);
        assertTrue(queries.stream().noneMatch(DimensionFilter::isValidId));
    }

    @Test
    void onlyReloadRequiresLevelTwo() throws CommandSyntaxException {
        var player = new Source(1, "minecraft:overworld");
        var operator = new Source(2, "minecraft:overworld");
        assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("sablespeedlimit reload", player));
        assertEquals(0, reloads);
        assertEquals(1, dispatcher.execute("sablespeedlimit reload", operator));
        assertEquals(1, reloads);
    }
}
