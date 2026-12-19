package ing.prometheusreengineer.minecraft.polyplus.util;

import ing.prometheusreengineer.minecraft.polyplus.Logs;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * The wardrobe's equipped emote ({@code CosmeticCatalog.selectedEmoteId}). The server has no field for it, so PolyPlus
 * keeps it only while the game runs; {@code MixinCosmeticCatalog} keeps it in {@link Saves} across launches.
 */
public final class SelectedEmote {
    private SelectedEmote() {}

    /**
     * Saves a selection, as {@code setSelectedEmote} gets it. PolyPlus keeps only an emote the player owns, so one it
     * would drop isn't saved either.
     */
    public static void selected(@Nullable Integer id, @NotNull Set<Integer> owned) {
        if (id != null && !owned.contains(id)) return;
        if (!Saves.selectEmote(id)) return;
        if (id == null) Logs.REPLIES.info("emote: unequipped, saved");
        else Logs.REPLIES.info("emote %d: equipped, saved", id);
    }

    /**
     * What {@code selectedEmoteId} should answer when PolyPlus has none ({@code current} null): the saved emote, once
     * the player owns it. The caller selects it again, so PolyPlus keeps it.
     *
     * @return the emote to answer, or {@code current} when nothing changes
     */
    public static @Nullable Integer restore(@Nullable Integer current, @NotNull Set<Integer> owned) {
        if (current != null || !Saves.hasSelectedEmote()) return current;
        Integer saved = Saves.selectedEmote();
        if (saved == null || !owned.contains(saved)) return current;
        Logs.REPLIES.info("emote %d: restored the saved selection", saved);
        return saved;
    }
}
