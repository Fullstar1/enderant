package com.example.langton;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Langton's Enderman - entry point.
 *
 * The mod is entirely server-side logic: it spawns a special Enderman with vanilla AI
 * disabled and drives it from the server tick using a tiny, blind rule-set inspired by
 * Langton's ant. All block changes are recorded so the whole experiment can be undone
 * with /langton restart.
 */
@Mod(LangtonEndermanMod.MODID)
public class LangtonEndermanMod {

    public static final String MODID = "langtonenderman";
    public static final Logger LOGGER = LogUtils.getLogger();

    public LangtonEndermanMod(IEventBus modBus, ModContainer container) {
        // Game-bus listeners (commands, ticks, enderman overrides)
        NeoForge.EVENT_BUS.register(new GameEvents());
        LOGGER.info("[Langton's Enderman] loaded - use /langton to control the ant.");
    }
}
