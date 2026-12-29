package dev.sablespeedlimit.config;

import dev.sablespeedlimit.dimension.DimensionProfileResolver.Resolution;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Status;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Optional;

/** 只在逻辑服生命周期维护维度规则；远程客户端不启动文件线程。 */
public final class NeoForgeConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(NeoForgeConfig.class);
    private static volatile ConfigReloadService server;
    private static SpeedLimitConfig latest;
    private static Path directory;

    private NeoForgeConfig() {}

    public static void register(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, MainConfigSpec.SPEC, MainConfigSpec.FILE);
        modBus.addListener(ModConfigEvent.Loading.class, NeoForgeConfig::onConfig);
        modBus.addListener(ModConfigEvent.Reloading.class, NeoForgeConfig::onConfig);
        NeoForge.EVENT_BUS.addListener(NeoForgeConfig::start);
        NeoForge.EVENT_BUS.addListener(NeoForgeConfig::tick);
        NeoForge.EVENT_BUS.addListener(NeoForgeConfig::stop);
    }

    private static synchronized void onConfig(ModConfigEvent event) {
        if (event.getConfig().getSpec() != MainConfigSpec.SPEC) {
            return;
        }
        latest = MainConfigSpec.copy(event.getConfig().getLoadedConfig().config());
        directory = event.getConfig().getFullPath().resolveSibling("dimensions");
        if (server != null) {
            server.updateMain(latest);
        }
    }

    private static synchronized void start(ServerStartingEvent event) {
        if (!ModList.get().isLoaded("sable")) {
            return;
        }
        if (latest == null) {
            LOGGER.error("{} did not load; speed limiting is disabled", MainConfigSpec.FILE);
            return;
        }
        if (FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.DISABLE_CONFIG_WATCHER)) {
            LOGGER.warn("disableConfigWatcher=true: external changes to {} may require a restart; JSON watching remains enabled",
                    MainConfigSpec.FILE);
        }
        server = new ConfigReloadService(directory, latest);
    }

    private static void tick(ServerTickEvent.Pre event) {
        ConfigReloadService session = server;
        if (session != null) {
            session.applyPending();
        }
    }

    private static synchronized void stop(ServerStoppedEvent event) {
        if (server != null) {
            server.close();
            server = null;
        }
    }

    public static boolean requestReload() {
        ConfigReloadService session = server;
        return session != null && session.requestReload();
    }

    public static Optional<Status> status(String dimensionId) {
        ConfigReloadService session = server;
        return session == null ? Optional.empty() : session.status(dimensionId);
    }

    /** 供服务端桥按父世界 ID 查询。调用方负责检查 Sable 和实际执行端。 */
    public static Resolution resolve(String dimensionId) {
        ConfigReloadService session = server;
        return session == null ? new Resolution(-1, Optional.empty()) : session.resolve(dimensionId);
    }
}
