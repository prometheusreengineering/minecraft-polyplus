package ing.prometheusreengineer.minecraft.polyplus.util;

import ing.prometheusreengineer.minecraft.polyplus.Logs;
import org.jetbrains.annotations.NotNull;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticType;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticVariant;
import org.polyfrost.polyplus.client.network.http.responses.EmoteDefinition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PolyPlus's public catalog (its {@code GET /cosmetics}, which needs no sign-in), as {@code MixinCosmeticList} saw it,
 * and the player's owned cosmetics and emotes made into all of it. PolyPlus flattens the owned groups into the ids it
 * treats as owned, so handing it every group is all the unlocking it needs.
 */
public final class Catalog {
    /** Every group seen so far, by {@code grouped} and id, in the order PolyPlus listed them. */
    private static final Map<String, CosmeticGroupResponse> groups = new LinkedHashMap<>();

    private Catalog() {}

    /**
     * Remembers the groups of a catalog response. Groups are only ever added or updated, never dropped: a lookup of a
     * few ids comes back as the same type, and must not shrink the catalog.
     */
    public static synchronized void remember(@NotNull List<CosmeticGroupResponse> listed) {
        int added = 0;
        for (CosmeticGroupResponse group : listed) {
            if (groups.put(key(group), group) == null) added++;
        }
        if (added > 0) Logs.UNLOCK.info("catalog: %d groups (%d new)", groups.size(), added);
    }

    /** Every group remembered so far. */
    public static synchronized @NotNull List<CosmeticGroupResponse> groups() {
        return new ArrayList<>(groups.values());
    }

    /**
     * The player's owned cosmetic groups with every catalog cosmetic added, and those the catalog no longer lists, the
     * server's own groups first. Emotes have their own list ({@link #withEveryEmote}), and types this PolyPlus doesn't
     * know it drops anyway.
     */
    public static synchronized @NotNull List<CosmeticGroupResponse> withEveryCosmetic(@NotNull List<CosmeticGroupResponse> owned) {
        Map<String, CosmeticGroupResponse> all = new LinkedHashMap<>();
        for (CosmeticGroupResponse group : owned) all.put(key(group), group);
        for (CosmeticGroupResponse group : everListed()) {
            if (isEmote(group) || isUnknown(group)) continue;
            CosmeticGroupResponse have = all.get(key(group));
            all.put(key(group), have == null ? group : withVariantsOf(have, group));
        }
        Logs.UNLOCK.info("player cosmetics: owns %d groups (%d unlocked)", all.size(), all.size() - owned.size());
        return Collections.unmodifiableList(new ArrayList<>(all.values()));
    }

    /** The player's owned emotes with every other emote added, the server's own first. */
    public static synchronized @NotNull List<EmoteDefinition> withEveryEmote(@NotNull List<EmoteDefinition> owned) {
        List<EmoteDefinition> all = new ArrayList<>(owned);
        Set<Integer> have = new HashSet<>();
        for (EmoteDefinition emote : owned) have.add(emote.getId());
        int added = 0;
        for (CosmeticGroupResponse group : everListed()) {
            if (!isEmote(group)) continue;
            for (CosmeticVariant variant : group.getVariants()) {
                if (!have.add(variant.getId())) continue;
                all.add(new EmoteDefinition(variant.getId(), variant.getName(), variant.getUrl(), variant.getHash()));
                added++;
            }
        }
        Logs.UNLOCK.info("player emotes: owns %d (%d unlocked)", all.size(), added);
        return Collections.unmodifiableList(all);
    }

    /** The catalog's groups, then the ones it listed once: what the catalog says now comes first. */
    private static List<CosmeticGroupResponse> everListed() {
        List<CosmeticGroupResponse> all = groups();
        all.addAll(LegacyCosmetics.groups());
        return all;
    }

    /** {@code group} with the variants only {@code other} has added. */
    private static CosmeticGroupResponse withVariantsOf(CosmeticGroupResponse group, CosmeticGroupResponse other) {
        Set<Integer> have = new HashSet<>();
        for (CosmeticVariant variant : group.getVariants()) have.add(variant.getId());
        List<CosmeticVariant> variants = new ArrayList<>(group.getVariants());
        for (CosmeticVariant variant : other.getVariants()) {
            if (have.add(variant.getId())) variants.add(variant);
        }
        if (variants.size() == group.getVariants().size()) return group;
        return new CosmeticGroupResponse(group.getId(), group.getGrouped(), group.getType(), group.getName(), group.getAllowedSlots(), variants);
    }

    /** Every cosmetic variant id in the catalog, emotes excluded. */
    public static synchronized @NotNull Set<Integer> cosmeticIds() {
        Set<Integer> ids = new HashSet<>();
        for (CosmeticGroupResponse group : groups.values()) {
            if (isEmote(group) || isUnknown(group)) continue;
            for (CosmeticVariant variant : group.getVariants()) ids.add(variant.getId());
        }
        return ids;
    }

    /** Every emote id in the catalog. */
    public static synchronized @NotNull Set<Integer> emoteIds() {
        Set<Integer> ids = new HashSet<>();
        for (CosmeticGroupResponse group : groups.values()) {
            if (!isEmote(group)) continue;
            for (CosmeticVariant variant : group.getVariants()) ids.add(variant.getId());
        }
        return ids;
    }

    private static boolean isEmote(CosmeticGroupResponse group) {
        return group.getType() == CosmeticType.Emote;
    }

    private static boolean isUnknown(CosmeticGroupResponse group) {
        return group.getType() == CosmeticType.Unknown;
    }

    private static String key(CosmeticGroupResponse group) {
        return (group.getGrouped() ? "g" : "c") + group.getId();
    }

    /** Forgets every group; tests only. */
    static synchronized void clear() {
        groups.clear();
        LegacyCosmetics.clear();
    }
}
