package dev.sablespeedlimit;

import dev.sablespeedlimit.command.SpeedLimitCommand;
import dev.sablespeedlimit.config.NeoForgeConfig;
import dev.sablespeedlimit.physics.SablePhysics;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(SableSpeedLimit.MOD_ID)
public final class SableSpeedLimit {
    public static final String MOD_ID = "sable_speed_limit";

    public SableSpeedLimit(IEventBus modBus, ModContainer container) {
        NeoForgeConfig.register(modBus, container);
        NeoForge.EVENT_BUS.addListener(SpeedLimitCommand::register);
        if (ModList.get().isLoaded("sable")) {
            SablePhysics.register();
        }
    }
}
