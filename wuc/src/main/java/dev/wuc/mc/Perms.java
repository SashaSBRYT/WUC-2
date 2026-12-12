package dev.wuc.mc;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.Permissions;

/**
 * Permission check isolated in one file: Mojang reworked command permissions in 1.21.11, this is the only
 * place that depends on it.
 */
final class Perms {
    private Perms() {}

    static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }
}
