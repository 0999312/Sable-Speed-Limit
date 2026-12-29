package dev.sablespeedlimit.config;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.sablespeedlimit.dimension.DimensionFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** 只读取给定目录的直接子文件。单文件失败不阻塞其它维度，重复 ID 则拒绝整批。 */
public final class DimensionProfileLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger(DimensionProfileLoader.class);
    private static final String EXAMPLE_NAME = "example.json";
    private static final String EXAMPLE = """
            {
              "dimension": "example_mod:example_id",
              "segments": [[64, 0], [150, 50], [160, 25], [512, 100]]
            }
            """;

    private final Path directory;
    // 每个加载器由单个文件线程使用。同一文件的同一错误只在首次出现时记录。
    private final Map<Path, String> problems = new HashMap<>();

    public DimensionProfileLoader(Path directory) {
        this.directory = directory;
    }

    public Map<String, SpeedProfile> load() throws IOException {
        return parse(readSources());
    }

    static boolean isRuleFile(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".json") && !name.equals(EXAMPLE_NAME);
    }

    private void prepareDirectory() throws IOException {
        Files.createDirectories(directory);
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) {
            throw new IOException("Expected a real directory: " + directory);
        }
        Path example = directory.resolve(EXAMPLE_NAME);
        if (Files.notExists(example, NOFOLLOW_LINKS)) {
            try {
                Files.writeString(example, EXAMPLE, StandardCharsets.UTF_8, CREATE_NEW);
            } catch (FileAlreadyExistsException ignored) {
                // 检查和创建之间已有文件，绝不截断用户内容。
            }
        }
    }

    // 轮询比较原文，不依赖文件大小或修改时间。读取和解析使用同一份内容。
    Map<Path, String> readSources() throws IOException {
        prepareDirectory();
        problems.keySet().removeIf(file -> Files.notExists(file, NOFOLLOW_LINKS));
        Map<Path, String> sources = new TreeMap<>();
        try (var files = Files.newDirectoryStream(directory, DimensionProfileLoader::isRuleFile)) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    continue;
                }
                try (var stream = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                    sources.put(file, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException error) {
                    skip(file, error);
                }
            }
        }
        return sources;
    }

    private void skip(Path file, Exception error) {
        String reason = error.toString();
        if (!reason.equals(problems.put(file, reason))) {
            LOGGER.error("Skipping invalid dimension file {}: {}", file, reason);
        }
    }

    Map<String, SpeedProfile> parse(Map<Path, String> sources) throws IOException {
        Map<String, SpeedProfile> profiles = new HashMap<>();
        Map<String, List<Path>> owners = new TreeMap<>();
        for (var entry : sources.entrySet()) {
            try {
                DimensionRule rule = parseRule(entry.getValue());
                problems.remove(entry.getKey());
                owners.computeIfAbsent(rule.id(), ignored -> new ArrayList<>()).add(entry.getKey());
                profiles.putIfAbsent(rule.id(), rule.profile());
            } catch (IOException | IllegalArgumentException | IllegalStateException error) {
                skip(entry.getKey(), error);
            }
        }
        owners.values().removeIf(paths -> paths.size() == 1);
        if (!owners.isEmpty()) {
            throw new IOException("Duplicate dimension IDs: " + owners);
        }
        return Map.copyOf(profiles);
    }

    private record DimensionRule(String id, SpeedProfile profile) {}

    // 不经 JsonObject（会吞掉重复键），也不用会将字符串数字转型的反序列化器。
    private static DimensionRule parseRule(String source) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(source))) {
            reader.setLenient(false);
            reader.beginObject();
            String id = null;
            SpeedProfile profile = null;
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (key.equals("dimension") && id == null) {
                    id = reader.peek() == JsonToken.STRING ? reader.nextString() : null;
                    if (!DimensionFilter.isValidId(id)) {
                        throw new IOException("dimension: expected an exact namespace:path");
                    }
                } else if (key.equals("segments") && profile == null) {
                    profile = readSegments(reader);
                } else {
                    throw new IOException("Unexpected or duplicate key: " + key);
                }
            }
            reader.endObject();
            if (id == null || profile == null || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("Expected one object with dimension and segments");
            }
            return new DimensionRule(id, profile);
        }
    }

    private static SpeedProfile readSegments(JsonReader reader) throws IOException {
        List<SpeedProfile.Segment> points = new ArrayList<>();
        reader.beginArray();
        while (reader.hasNext()) {
            if (points.size() == SpeedProfile.MAX_SEGMENTS) {
                throw new IOException("segments: expected at most 4 pairs");
            }
            reader.beginArray();
            points.add(new SpeedProfile.Segment(number(reader), number(reader)));
            reader.endArray();
        }
        reader.endArray();
        return new SpeedProfile(points);
    }

    private static double number(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) {
            throw new IOException("Expected a number at " + reader.getPath());
        }
        return reader.nextDouble();
    }
}
