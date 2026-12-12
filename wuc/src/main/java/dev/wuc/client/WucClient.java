package dev.wuc.client;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.network.chat.Component;

/**
 * Client side is deliberately passive: it only counts chunk load/unload events for /wucc.
 * It never touches the client chunk cache, renderer or networking, so Sodium, VulkanMod and
 * server synchronisation are unaffected by construction.
 */
public final class WucClient implements ClientModInitializer {
    private static long loads;
    private static long unloads;

    @Override
    public void onInitializeClient() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            loads = 0;
            unloads = 0;
        });
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> loads++);
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> unloads++);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("wucc").executes(ctx -> {
                    ctx.getSource().sendFeedback(Component.literal("WUC client chunks: loaded events=" + loads
                            + ", unloaded events=" + unloads + ", resident=" + Math.max(0, loads - unloads)));
                    return 1;
                })));
    }
}
