package dev.sablespeedlimit.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import dev.sablespeedlimit.config.NeoForgeConfig;
import dev.sablespeedlimit.dimension.DimensionFilter;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Status;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/** 每次服务端重建分发器时注册，不在命令树中保存配置会话。 */
public final class SpeedLimitCommand {
    private SpeedLimitCommand() {}

    public static void register(RegisterCommandsEvent event) {
        registerTree(event.getDispatcher(), CommandSourceStack::hasPermission,
                source -> dimensionId(source.getLevel()),
                SpeedLimitCommand::reload, SpeedLimitCommand::status);
    }

    // 专服控制台可以在主世界创建前就将命令源放入队列。
    static String dimensionId(ServerLevel level) {
        return (level == null ? Level.OVERWORLD : level.dimension()).location().toString();
    }

    static <S> void registerTree(CommandDispatcher<S> dispatcher, BiPredicate<S, Integer> hasPermission,
                                 Function<S, String> dimension, ToIntFunction<S> reload,
                                 ToIntBiFunction<S, String> status) {
        var reloadNode = LiteralArgumentBuilder.<S>literal("reload")
                .requires(source -> hasPermission.test(source, 2))
                .executes(ctx -> reload.applyAsInt(ctx.getSource()));
        // 保留冒号、斜杠及任何多余输入，由 status 对整个字符串做严格校验。
        var dimensionNode = RequiredArgumentBuilder.<S, String>argument("dimension", StringArgumentType.greedyString())
                .executes(ctx -> status.applyAsInt(ctx.getSource(), StringArgumentType.getString(ctx, "dimension")));
        var statusNode = LiteralArgumentBuilder.<S>literal("status")
                .executes(ctx -> status.applyAsInt(ctx.getSource(), dimension.apply(ctx.getSource())))
                .then(dimensionNode);
        dispatcher.register(LiteralArgumentBuilder.<S>literal("sablespeedlimit").then(reloadNode).then(statusNode));
    }

    private static int reload(CommandSourceStack source) {
        if (!NeoForgeConfig.requestReload()) {
            return unavailable(source);
        }
        source.sendSuccess(() -> Component.translatable("commands.sable_speed_limit.reload.queued"), false);
        return 1;
    }

    private static int status(CommandSourceStack source, String dimension) {
        if (!DimensionFilter.isValidId(dimension)) {
            source.sendFailure(Component.translatable("commands.sable_speed_limit.invalid_dimension"));
            return 0;
        }
        var status = NeoForgeConfig.status(dimension);
        if (status.isEmpty()) {
            return unavailable(source);
        }
        source.sendSuccess(() -> describe(status.orElseThrow()), false);
        return 1;
    }

    private static Component describe(Status status) {
        String curve = status.profile().segments().stream()
                .map(point -> point.speed() + " → " + point.resistancePercent() + "%")
                .collect(Collectors.joining(", "));
        return Component.translatable("commands.sable_speed_limit.status",
                status.dimensionId(), status.generation(), status.mode().name(),
                Component.translatable(status.allowed() ? "commands.sable_speed_limit.status.allowed"
                        : "commands.sable_speed_limit.status.blocked"),
                Component.translatable(status.overridden() ? "commands.sable_speed_limit.status.json"
                        : "commands.sable_speed_limit.status.main"),
                curve, status.profile().hardLimit());
    }

    private static int unavailable(CommandSourceStack source) {
        source.sendFailure(Component.translatable("commands.sable_speed_limit.unavailable"));
        return 0;
    }
}
