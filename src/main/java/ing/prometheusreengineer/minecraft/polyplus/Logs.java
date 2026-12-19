package ing.prometheusreengineer.minecraft.polyplus;

import ing.prometheusreengineer.minecraft.log.Log;

/**
 * Loggers for the mixins, which can't declare static fields of their own.
 */
public final class Logs {
    private Logs() {}

    /** What the player owns: the catalog this patch hands out, and the player's cosmetics it answers. */
    public static final Log UNLOCK = Log.get("polyplus", "unlock");

    /** Requests answered here instead of by PolyPlus's server: equips, emotes, colors. */
    public static final Log REPLIES = Log.get("polyplus", "replies");
}
