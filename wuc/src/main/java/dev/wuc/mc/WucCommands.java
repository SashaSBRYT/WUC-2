package dev.wuc.mc;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.wuc.WucConfig;
import dev.wuc.core.Settings;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** /wuc stats | toggle | delay &lt;ms&gt; | reload  (stats for everyone, the rest for gamemasters/ops). */
public final class WucCommands {
    private WucCommands() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("wuc")
                        .then(Commands.literal("stats").executes(c -> stats(c)))
                        .then(Commands.literal("toggle").requires(Perms::isAdmin).executes(c -> toggle(c)))
                        .then(Commands.literal("reload").requires(Perms::isAdmin).executes(c -> reload(c)))
                        .then(Commands.literal("delay").requires(Perms::isAdmin)
                                .then(Commands.argument("ms", IntegerArgumentType.integer(0, 60_000))
                                        .executes(c -> delay(c, IntegerArgumentType.getInteger(c, "ms")))))
                        .executes(c -> stats(c))));
    }

    private static void say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
    }

    private static int stats(CommandContext<CommandSourceStack> c) {
        Settings s = WucConfig.get();
        say(c, "WUC " + (s.enabled() ? "ON" : "OFF") + ", delay " + s.unloadDelayMs() + " ms, releasable tickets "
                + s.releasableTickets());
        say(c, ServerBinding.snapshot().format("total"));
        String per = ServerBinding.perLevelReport();
        if (!per.isEmpty()) say(c, per);
        return 1;
    }

    private static int toggle(CommandContext<CommandSourceStack> c) {
        WucConfig.update(s -> s.withEnabled(!s.enabled()));
        say(c, "WUC is now " + (WucConfig.get().enabled() ? "ON" : "OFF"));
        return 1;
    }

    private static int delay(CommandContext<CommandSourceStack> c, int ms) {
        WucConfig.update(s -> s.withDelayMs(ms));
        say(c, "WUC unload delay = " + WucConfig.get().unloadDelayMs() + " ms");
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> c) {
        WucConfig.reload();
        say(c, "WUC config reloaded from " + WucConfig.file().getFileName());
        return 1;
    }
}
