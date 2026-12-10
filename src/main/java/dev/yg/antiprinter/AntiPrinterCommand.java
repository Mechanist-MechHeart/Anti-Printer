package dev.yg.antiprinter;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

import java.util.List;
import java.util.Locale;

/**
 * {@code /antiprinter} - staff facing controls.
 */
public final class AntiPrinterCommand {

    private static final SuggestionProvider<CommandSourceStack> MODES =
            (ctx, builder) -> SharedSuggestionProvider.suggest(List.of("MONITOR", "CANCEL", "STRICT"), builder);

    private AntiPrinterCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("antiprinter")
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_MODERATOR))
                .executes(AntiPrinterCommand::status)
                .then(Commands.literal("status").executes(AntiPrinterCommand::status))
                .then(Commands.literal("list").executes(AntiPrinterCommand::list))
                .then(Commands.literal("reload").executes(AntiPrinterCommand::reload))
                .then(Commands.literal("reset")
                        .then(Commands.literal("all").executes(AntiPrinterCommand::resetAll))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(AntiPrinterCommand::resetPlayer)))
                .then(Commands.literal("info")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(AntiPrinterCommand::info)))
                .then(Commands.literal("mode")
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests(MODES)
                                .executes(AntiPrinterCommand::mode))));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        AntiPrinterConfig cfg = AntiPrinterConfig.get();
        CommandSourceStack src = ctx.getSource();
        src.sendSuccess(() -> Component.literal("Anti-Printer ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("mode=" + cfg.mode).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" cancelAt=" + fmt(cfg.scoreCancel)).withStyle(ChatFormatting.GRAY))
                .append(Component.literal(" kickAt=" + fmt(cfg.scoreKick)).withStyle(ChatFormatting.GRAY)), false);
        src.sendSuccess(() -> Component.literal("tracked=" + ProfileStore.all().size()
                + " swingLatch=" + SwingRegistry.enabled()
                + " swings=" + SwingRegistry.swings()
                + " config=" + AntiPrinterConfig.path()).withStyle(ChatFormatting.DARK_GRAY), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var profiles = ProfileStore.all();
        if (profiles.isEmpty()) {
            src.sendSuccess(() -> Component.literal("no profiles tracked yet").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        for (PlayerProfile p : profiles) {
            if (p.totalFlags == 0 && p.score <= 0.0) {
                continue;
            }
            src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                            "%-16s score=%5.1f flags=%d placements=%d kicks=%d",
                            p.name, p.score, p.totalFlags, p.totalPlacements, p.kicks))
                    .withStyle(p.score >= 10.0 ? ChatFormatting.RED : ChatFormatting.YELLOW), false);
        }
        return profiles.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        PlayerProfile p = ProfileStore.get(target);
        CommandSourceStack src = ctx.getSource();
        src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                        "%s score=%.1f flags=%d placements=%d staticTicks=%d intervalCv=%.3f meanInterval=%.0fms",
                        p.name, p.score, p.totalFlags, p.totalPlacements, p.staticTicks,
                        p.intervalCv(AntiPrinterConfig.get().cadenceMinSamples),
                        p.meanIntervalMs(AntiPrinterConfig.get().cadenceMinSamples)))
                .withStyle(ChatFormatting.WHITE), false);
        return 1;
    }

    private static int resetPlayer(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        PlayerProfile p = ProfileStore.get(target);
        p.reset();
        ctx.getSource().sendSuccess(() -> Component.literal("reset profile for " + p.name).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int resetAll(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (PlayerProfile p : ProfileStore.all()) {
            p.reset();
            n++;
        }
        final int count = n;
        ctx.getSource().sendSuccess(() -> Component.literal("reset " + count + " profiles").withStyle(ChatFormatting.GREEN), false);
        return n;
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        AntiPrinterConfig.load();
        ctx.getSource().sendSuccess(() -> Component.literal("config reloaded: mode=" + AntiPrinterConfig.get().mode)
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int mode(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT);
        AntiPrinterConfig.Mode parsed;
        try {
            parsed = AntiPrinterConfig.Mode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            ctx.getSource().sendFailure(Component.literal("unknown mode: " + raw + " (MONITOR|CANCEL|STRICT)"));
            return 0;
        }
        AntiPrinterConfig.get().mode = parsed;
        AntiPrinterConfig.get().save();
        ctx.getSource().sendSuccess(() -> Component.literal("mode set to " + parsed).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
