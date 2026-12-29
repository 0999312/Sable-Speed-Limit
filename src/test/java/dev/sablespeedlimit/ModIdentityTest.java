package dev.sablespeedlimit;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import net.neoforged.fml.common.Mod;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ModIdentityTest {
    @Test
    void entrypointAndProcessedMetadataDeclareTheSameSingleMod() throws IOException {
        String expectedId = "sable_speed_limit";
        Mod entrypoint = SableSpeedLimit.class.getDeclaredAnnotation(Mod.class);
        assertNotNull(entrypoint, "入口类缺少 @Mod");
        assertEquals(expectedId, entrypoint.value(), "@Mod 的 ID 与约定不一致");

        Path metadata = Path.of(System.getProperty("ssl.modMetadata"));
        UnmodifiableConfig descriptor = new TomlParser().parse(Files.readString(metadata));
        assertEquals("javafml", descriptor.<String>get("modLoader"));
        assertEquals("[4,)", descriptor.<String>get("loaderVersion"));

        List<UnmodifiableConfig> mods = descriptor.get("mods");
        assertNotNull(mods, "处理后的 TOML 缺少 [[mods]]");
        assertEquals(1, mods.size(), "只能声明一个 [[mods]]");
        String declaredId = mods.getFirst().get("modId");
        assertEquals(expectedId, declaredId, "处理后的 TOML 声明了错误的 modId");
    }
}
