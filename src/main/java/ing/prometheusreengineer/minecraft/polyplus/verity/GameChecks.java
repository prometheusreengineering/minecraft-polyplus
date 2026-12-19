package ing.prometheusreengineer.minecraft.polyplus.verity;

import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.util.Catalog;
import ing.prometheusreengineer.minecraft.polyplus.util.Replies;
import ing.prometheusreengineer.minecraft.polyplus.util.Saves;
import ing.prometheusreengineer.verity.api.Verity;
import org.polyfrost.polyplus.client.cosmetics.CosmeticCatalog;
import org.polyfrost.polyplus.client.cosmetics.CosmeticService;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticDefinition;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticType;
import org.polyfrost.polyplus.client.network.websocket.PolyConnection;
import org.polyfrost.polyplus.client.network.websocket.ServerboundPacket;
import org.polyfrost.polyplus.client.utils.ClientPlatform;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The unlock, checked in game against the fake server, on a thread of its own: PolyPlus loads the public catalog and
 * signs in in the background. Each phase waits for PolyPlus to get there, then checks through PolyPlus's own entry
 * points (the wardrobe's {@code CosmeticService}, the websocket's {@code PolyConnection}), so the whole path from
 * button to save runs. Nothing is restored afterwards: Verity's game and Prometheus folders are thrown away.
 * <p>
 * That nothing reached the server is checked outside the game, from the fake's record (verity.yml).
 */
final class GameChecks {
    private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(Integer.getInteger("prometheus.verity.timeout", 240));
    private static final int PARTICLE_COLOR = 0x3FA9F5;

    private GameChecks() {}

    static void start(final boolean online) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (online) runChecks();
                } catch (Throwable e) {
                    Verity.fail("in-game checks", e);
                } finally {
                    if (Problems.all().isEmpty()) Verity.pass("no problems reported");
                    else Verity.fail("no problems reported", String.join("; ", Problems.all()));
                    Coverage.dump(); // Verity stops the game once it's told
                    Verity.finish();
                }
            }
        }, "prometheus-verity-checks");
        t.setDaemon(true);
        t.start();
    }

    private static void runChecks() throws Exception {
        final CosmeticCatalog catalog = CosmeticCatalog.INSTANCE;
        if (!await("the public catalog", () -> !Catalog.cosmeticIds().isEmpty() && !Catalog.emoteIds().isEmpty())) return;
        Verity.pass("the public catalog loaded through the fake (" + Catalog.groups().size() + " groups)");

        if (!await("the player's cosmetics", () -> catalog.ownedCosmeticIds().containsAll(Catalog.cosmeticIds()))) {
            Set<Integer> missing = new HashSet<>(Catalog.cosmeticIds());
            missing.removeAll(catalog.ownedCosmeticIds());
            Verity.fail("every catalog cosmetic owned", "not owned: " + missing);
            return;
        }
        Verity.pass("every catalog cosmetic owned (" + Catalog.cosmeticIds().size() + ")");
        // emotes can come in a moment after the cosmetics, as the catalog's last groups load
        if (await("the player's emotes", () -> catalog.ownedEmoteIds().containsAll(Catalog.emoteIds()))) {
            Verity.pass("every catalog emote owned (" + Catalog.emoteIds().size() + ")");
        } else {
            Set<Integer> missing = new HashSet<>(Catalog.emoteIds());
            missing.removeAll(catalog.ownedEmoteIds());
            Verity.fail("every catalog emote owned", "not owned: " + missing);
        }

        Verity.test("an equip is saved instead of sent, and shown", GameChecks::equip);
        Verity.test("an emote plays without the server", () -> {
            int emote = Catalog.emoteIds().iterator().next();
            send(new ServerboundPacket.PlayEmote(emote, null, null));
            if (Replies.answered("PlayEmote") == 0) throw new AssertionError("PlayEmote went to the server");
        });
        Verity.test("the equipped emote is saved, and comes back when PolyPlus forgets it", GameChecks::equipEmote);
        Verity.test("the particle color is saved instead of sent", () -> {
            send(new ServerboundPacket.SetParticleColor(PARTICLE_COLOR, null));
            Integer saved = Saves.particleColor();
            if (!Saves.hasParticleColor() || saved == null || saved != PARTICLE_COLOR) throw new AssertionError("saved " + saved);
        });
    }

    /** Equips, through the wardrobe's own call, a catalog cosmetic the player wasn't wearing. */
    private static void equip() {
        final UUID player = ClientPlatform.INSTANCE.localPlayerUuid();
        Map<BodySlot, Integer> before = CosmeticCatalog.INSTANCE.getRemoteEquipped(player);
        final CosmeticDefinition pick = pick(before);
        if (pick == null) throw new AssertionError("no catalog cosmetic to equip");
        try {
            final Method equip = Suspend.hashed(CosmeticService.class, "equip", "$default");
            // equip(id, slot = default, colourTicket = default): bits 1 and 2 of the defaults mask
            Object result = Suspend.run(continuation -> equip.invoke(null, CosmeticService.INSTANCE, pick.getId(), null, 0L, continuation, 6, null), 60);
            Throwable failed = Suspend.failure(result);
            if (failed != null) throw new AssertionError("equipping " + pick.getId() + " failed", failed);
        } catch (AssertionError e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("equipping " + pick.getId() + " threw", e);
        }
        Map<String, Integer> saved = Saves.equipped();
        if (saved == null || !saved.containsValue(pick.getId())) throw new AssertionError(pick.getId() + " not saved: " + saved);
        boolean shown = await("the equip to show", () -> {
            Map<BodySlot, Integer> worn = CosmeticCatalog.INSTANCE.getRemoteEquipped(player);
            return worn != null && worn.containsValue(pick.getId());
        });
        if (!shown) throw new AssertionError(pick.getId() + " saved but not worn: " + CosmeticCatalog.INSTANCE.getRemoteEquipped(player));
    }

    /**
     * Equips an emote through the wardrobe's own call, then empties PolyPlus's field for it, as a relaunch does: the
     * saved emote has to come back.
     */
    private static void equipEmote() {
        final int emote = Catalog.emoteIds().iterator().next();
        try {
            final Method equip = Suspend.hashed(CosmeticService.class, "equipEmote", "");
            Throwable failed = Suspend.failure(Suspend.run(continuation -> equip.invoke(CosmeticService.INSTANCE, emote, continuation), 60));
            if (failed != null) throw new AssertionError("equipping emote " + emote + " failed", failed);
            if (!Saves.hasSelectedEmote() || !Integer.valueOf(emote).equals(Saves.selectedEmote())) {
                throw new AssertionError("emote " + emote + " not saved: " + Saves.selectedEmote());
            }
            Field selected = CosmeticCatalog.class.getDeclaredField("selectedEmoteId");
            selected.setAccessible(true);
            selected.set(null, null);
            Integer back = CosmeticCatalog.INSTANCE.selectedEmoteId();
            if (!Integer.valueOf(emote).equals(back)) throw new AssertionError("emote " + emote + " saved, but PolyPlus answers " + back);
            if (!Integer.valueOf(emote).equals(selected.get(null))) throw new AssertionError("emote " + emote + " answered but not selected again");
        } catch (AssertionError e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("equipping emote " + emote + " threw", e);
        }
    }

    /** A cosmetic whose fit doesn't depend on the skin (no waiting for it to load), with a slot, not worn yet. */
    private static CosmeticDefinition pick(Map<BodySlot, Integer> worn) {
        List<CosmeticDefinition> all = new ArrayList<>(CosmeticCatalog.INSTANCE.allDefinitions());
        for (CosmeticDefinition d : all) {
            if (d.getType() == CosmeticType.Emote || d.getModel() != null || d.preferredSlot() == null) continue;
            if (!Catalog.cosmeticIds().contains(d.getId())) continue;
            if (worn != null && worn.containsValue(d.getId())) continue;
            return d;
        }
        return null;
    }

    /** Sends a packet through PolyPlus's websocket, as PolyPlus does; it must come back a success. */
    private static void send(ServerboundPacket packet) {
        try {
            Method send = Suspend.hashed(PolyConnection.class, "sendPacket", "");
            Throwable failed = Suspend.failure(send.invoke(PolyConnection.INSTANCE, packet));
            if (failed != null) throw new AssertionError(packet + " failed", failed);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot send " + packet, e);
        }
    }

    private interface Condition {
        boolean met() throws Exception;
    }

    /** Waits for {@code condition}; a timeout fails the check named after {@code what}. */
    private static boolean await(String what, Condition condition) {
        long deadline = System.nanoTime() + TIMEOUT_NANOS;
        Throwable last = null;
        while (System.nanoTime() < deadline) {
            try {
                if (condition.met()) return true;
            } catch (Exception | LinkageError e) {
                last = e;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        Verity.fail("waiting for " + what, last == null ? "timed out" : "timed out, last error: " + last);
        return false;
    }
}
