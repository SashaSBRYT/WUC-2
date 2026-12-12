package dev.wuc;

import dev.wuc.mc.ServerBinding;
import dev.wuc.mc.WucCommands;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Common entrypoint: runs on dedicated servers, in singleplayer (integrated server) and on the client. */
public final class WucMod implements ModInitializer {
    public static final String ID = "wuc";
    public static final Logger LOG = LoggerFactory.getLogger("WUC");

    @Override
    public void onInitialize() {
        WucConfig.loadOrCreate();
        ServerBinding.register();
        WucCommands.register();
        LOG.info("Without Unnecessary Chunks loaded (enabled={}, delay={} ms, releasable tickets={})",
                WucConfig.get().enabled(), WucConfig.get().unloadDelayMs(), WucConfig.get().releasableTickets());
    }
}
