package ing.prometheusreengineer.minecraft.polyplus.util;

import org.jetbrains.annotations.NotNull;
import org.polyfrost.polyplus.client.cosmetics.CosmeticCatalog;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Converts PolyPlus's slot maps to and from the slot names {@link Saves} keeps. A saved slot this PolyPlus build no
 * longer has is left out, as is {@code Unknown}, which PolyPlus drops itself.
 */
public final class Slots {
    private Slots() {}

    public static @NotNull Map<String, Integer> names(@NotNull Map<BodySlot, Integer> slots) {
        Map<String, Integer> names = new LinkedHashMap<>();
        for (Map.Entry<BodySlot, Integer> e : slots.entrySet()) {
            if (e.getKey() != BodySlot.Unknown) names.put(e.getKey().name(), e.getValue());
        }
        return names;
    }

    public static @NotNull Map<BodySlot, Integer> slots(@NotNull Map<String, Integer> names) {
        Map<BodySlot, Integer> slots = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : names.entrySet()) {
            BodySlot slot = slot(e.getKey());
            if (slot != null && slot != BodySlot.Unknown && e.getValue() != null) slots.put(slot, e.getValue());
        }
        return slots;
    }

    /**
     * The equipment PolyPlus's server last confirmed, by slot name, asked for only when called. Here rather than in the
     * mixin: a mixin's own inner classes can't be loaded.
     */
    public static @NotNull Supplier<Map<String, Integer>> serverEquipment() {
        return new Supplier<Map<String, Integer>>() {
            @Override
            public Map<String, Integer> get() {
                // CosmeticCatalog is a Kotlin object: INSTANCE is the one the mixin is applied to
                return names(CosmeticCatalog.INSTANCE.serverEquipment());
            }
        };
    }

    private static BodySlot slot(String name) {
        for (BodySlot slot : BodySlot.values()) {
            if (slot.name().equals(name)) return slot;
        }
        return null;
    }
}
