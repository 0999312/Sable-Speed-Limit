package dev.sablespeedlimit.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DimensionProfileLoaderTest {
    private static final String VALID = """
            {"segments": [[1, 100], [2.25, 0.6], [3, 0]], "dimension": "other:folder/test"}
            """;

    @Test
    void exampleIsCreatedOnceAndOnlyItsReservedNameIsIgnored(@TempDir Path temp) throws IOException {
        Path directory = temp.resolve("config/sable_speed_limit/dimensions");
        DimensionProfileLoader loader = new DimensionProfileLoader(directory);
        assertTrue(loader.load().isEmpty());
        Path example = directory.resolve("example.json");
        String original = Files.readString(example);
        assertTrue(original.startsWith("{"));
        assertFalse(original.contains("\r"));
        Path copy = Files.copy(example, directory.resolve("custom.json"));
        Files.writeString(example, VALID);
        Files.writeString(directory.resolve("ignored.JSON"), VALID);
        Files.writeString(Files.createDirectory(directory.resolve("nested")).resolve("inside.json"), VALID);
        Files.createDirectory(directory.resolve("folder.json"));
        var rules = loader.load();
        assertEquals(1, rules.size());
        assertEquals(List.of(new SpeedProfile.Segment(64, 0), new SpeedProfile.Segment(150, 50),
                        new SpeedProfile.Segment(160, 25), new SpeedProfile.Segment(512, 100)),
                rules.get("example_mod:example_id").segments());
        Files.delete(copy);
        assertTrue(loader.load().isEmpty());
        assertEquals(VALID, Files.readString(example));
    }

    @Test
    void malformedFileDoesNotChangeBytesOrBlockAnotherDimension(@TempDir Path directory) throws IOException {
        Path file = Files.writeString(directory.resolve("island.json"),
                "{\"dimension\":\"m:id\",\"segments\":[[10,101]]}");
        byte[] before = Files.readAllBytes(file);
        Files.writeString(directory.resolve("unrelated.json"), VALID);
        var profiles = new DimensionProfileLoader(directory).load();
        assertEquals(1, profiles.size());
        assertEquals(3, profiles.get("other:folder/test").hardLimit());
        assertArrayEquals(before, Files.readAllBytes(file));
        assertFalse(Files.exists(directory.resolve("island.json.bak")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "[]",
            "{",
            "{\"dimension\":\"m:id\"}",
            "{\"segments\":[[1,0]]}",
            "{\"dimension\":\"m:id\",\"segments\":[[1,0]],\"other\":1}",
            "{\"dimension\":\"m:id\",\"dimension\":\"m:id\",\"segments\":[[1,0]]}",
            "{\"dimension\":\"m:id\",\"segments\":[[1,0]],\"segments\":[[2,0]]}",
            "{\"dimension\":\"m:id\",\"segments\":[[1,0]],}",
            "{\"dimension\":\"m:id\",/*comment*/\"segments\":[[1,0]]}",
            "{\"dimension\":\"m:id\",\"segments\":[[1,0]]}{}",
            "{\"dimension\":\"m:*\",\"segments\":[[1,0]]}",
            "{\"dimension\":\"Overworld\",\"segments\":[[1,0]]}",
            "{\"dimension\":12,\"segments\":[[1,0]]}"
    })
    void rejectsMalformedDocumentsAndNonExactIds(String invalid, @TempDir Path directory) throws IOException {
        assertSkipped(directory, invalid);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]", "[1,0]", "[[1]]", "[[1,0,1]]", "[[0,0]]", "[[-10,0]]",
            "[[1,0],[1,1]]", "[[2,0],[1,0]]", "[[1,0],[2,0],[3,0],[4,0],[5,0]]",
            "[[1,-1]]", "[[1,101]]", "[[\"1\",0]]", "[[1,\"0\"]]", "[[1,null]]",
            "[[true,1]]", "[[1,NaN]]", "[[1e500,0]]", "[[1e-50,0]]", "[[1,0],[1.00000001,0]]"
    })
    void rejectsInvalidSegmentTables(String segments, @TempDir Path directory) throws IOException {
        assertSkipped(directory, """
                {"dimension":"m:id","segments":%s}
                """.formatted(segments));
    }

    private static void assertSkipped(Path directory, String invalid) throws IOException {
        Files.writeString(directory.resolve("bad.json"), invalid);
        assertTrue(new DimensionProfileLoader(directory).load().isEmpty());
    }

    @Test
    void duplicateIdReportsEveryOwnerInsteadOfChoosingAFile(@TempDir Path directory) throws IOException {
        List<String> names = List.of("a.json", "c.json", "b.json");
        for (String name : names) {
            Files.writeString(directory.resolve(name), VALID);
        }
        DimensionProfileLoader loader = new DimensionProfileLoader(directory);
        IOException duplicate = assertThrows(IOException.class, loader::load);
        assertTrue(duplicate.getMessage().contains("other:folder/test"));
        for (String name : names) {
            assertTrue(duplicate.getMessage().contains(name));
            assertEquals(VALID, Files.readString(directory.resolve(name)));
        }
    }
}
