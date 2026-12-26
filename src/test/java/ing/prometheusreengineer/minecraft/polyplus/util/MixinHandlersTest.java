package ing.prometheusreengineer.minecraft.polyplus.util;

import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.cosmetics.MixinCosmeticCatalog;
import ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.http.responses.MixinCosmeticList;
import ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.http.responses.MixinPlayerCosmetics;
import ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.websocket.MixinPolyConnection;
import kotlin.Unit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticType;
import org.polyfrost.polyplus.client.network.http.responses.EmoteDefinition;
import org.polyfrost.polyplus.client.network.http.responses.PartialEquippedCosmetics;
import org.polyfrost.polyplus.client.network.websocket.ServerboundPacket;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static ing.prometheusreengineer.minecraft.polyplus.util.CatalogTest.group;
import static ing.prometheusreengineer.minecraft.polyplus.util.CatalogTest.variant;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Every mixin handler, called the way the game would once Mixin has merged it: plain methods that delegate to
 * {@code util/} and must report, never throw, when PolyPlus changes under them ({@link Problems}). Here, next to
 * {@link Saves}, to point it at a scratch file. PolyPlus's singletons ({@code CosmeticCatalog}, {@code PolyPlusClient})
 * need a running game, so the paths that reach them are checked to report and leave PolyPlus's own behavior alone.
 */
class MixinHandlersTest {
    @TempDir
    Path dir;

    private Path original;

    @BeforeEach
    void setUp() {
        original = Saves.file();
        Saves.use(dir.resolve(Saves.FILE));
        Catalog.clear();
        Problems.all(); // loads the class before clearing
        System.clearProperty("prometheus.problems");
    }

    @AfterEach
    void tearDown() {
        Saves.use(original);
        Catalog.clear();
        System.clearProperty("prometheus.problems");
    }

    private static <T> CallbackInfoReturnable<T> returning(String method, T value) {
        CallbackInfoReturnable<T> cir = new CallbackInfoReturnable<>(method, true, value);
        return cir;
    }

    private static Map<String, Integer> saved(String slot, int id) {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put(slot, id);
        return map;
    }

    private static Supplier<Map<String, Integer>> nothing() {
        return new Supplier<Map<String, Integer>>() {
            @Override
            public Map<String, Integer> get() {
                return Collections.emptyMap();
            }
        };
    }

    // ---- MixinCosmeticList and MixinPlayerCosmetics

    @Test
    void theCatalogPolyPlusReadsIsWhatThePlayerOwns() throws Exception {
        List<CosmeticGroupResponse> catalog = Arrays.asList(
                group(1, false, CosmeticType.Hat, variant(1, "Hat")),
                group(148, false, CosmeticType.Emote, variant(148, "Wave")));
        call(new MixinCosmeticList(), "prometheus$remember", returning("getContents", catalog));

        CallbackInfoReturnable<List<CosmeticGroupResponse>> owned = returning("getOwned", Collections.<CosmeticGroupResponse>emptyList());
        call(new MixinPlayerCosmetics(), "prometheus$owned", owned);
        assertEquals(1, owned.getReturnValue().size());
        assertEquals(1, owned.getReturnValue().get(0).getId());

        CallbackInfoReturnable<List<EmoteDefinition>> emotes = returning("getEmotes", Collections.<EmoteDefinition>emptyList());
        call(new MixinPlayerCosmetics(), "prometheus$emotes", emotes);
        assertEquals(148, emotes.getReturnValue().get(0).getId());
        assertEquals(Collections.emptyList(), Problems.all());
    }

    @Test
    void theServersEquipmentAndColorStandUntilThePlayerChangesThem() throws Exception {
        Map<BodySlot, Integer> server = Collections.singletonMap(BodySlot.Cape, 23);
        CallbackInfoReturnable<Map<BodySlot, Integer>> equipped = returning("getEquipped", server);
        call(new MixinPlayerCosmetics(), "prometheus$equipped", equipped);
        assertSame(server, equipped.getReturnValue());

        CallbackInfoReturnable<Integer> color = returning("getParticleColor", 5);
        call(new MixinPlayerCosmetics(), "prometheus$particleColor", color);
        assertEquals(Integer.valueOf(5), color.getReturnValue());

        Saves.equip(saved("Hat", 12), nothing());
        Saves.setParticleColor(null);
        call(new MixinPlayerCosmetics(), "prometheus$equipped", equipped);
        call(new MixinPlayerCosmetics(), "prometheus$particleColor", color);
        assertEquals(Collections.singletonMap(BodySlot.Hat, 12), equipped.getReturnValue());
        assertNull(color.getReturnValue(), "the player chose no color");
        assertEquals(Collections.emptyList(), Problems.all());
    }

    @Test
    void ownershipThatCannotBeReadIsReportedAndLeftAlone() throws Exception {
        Catalog.remember(Arrays.asList(group(1, false, CosmeticType.Hat, variant(1, "Hat")),
                group(148, false, CosmeticType.Emote, variant(148, "Wave"))));
        CallbackInfoReturnable<List<CosmeticGroupResponse>> owned = returning("getOwned", null);
        call(new MixinPlayerCosmetics(), "prometheus$owned", owned);
        CallbackInfoReturnable<List<EmoteDefinition>> emotes = returning("getEmotes", null);
        call(new MixinPlayerCosmetics(), "prometheus$emotes", emotes);

        assertNull(owned.getReturnValue());
        assertNull(emotes.getReturnValue());
        assertEquals(Arrays.asList("PlayerCosmetics.getOwned", "PlayerCosmetics.getEmotes"), Problems.all());
    }

    // ---- MixinCosmeticCatalog

    @Test
    void anEquipIsSavedAndReportedDone() throws Exception {
        Saves.equip(saved("Hat", 12), nothing()); // saved before: the server's equipment isn't asked for
        Map<BodySlot, Integer> changes = new LinkedHashMap<>();
        changes.put(BodySlot.Hat, null);
        changes.put(BodySlot.Wings, 40);
        CallbackInfoReturnable<Object> cir = returning("setEquipped-gIAlu-s", null);

        call(new MixinCosmeticCatalog(), "prometheus$setEquipped", new PartialEquippedCosmetics(changes), null, cir);

        assertTrue(cir.isCancelled(), "never sent");
        assertSame(Unit.INSTANCE, cir.getReturnValue(), "Result.success(Unit), unboxed");
        assertEquals(saved("Wings", 40), Saves.equipped());
        assertEquals(Collections.emptyList(), Problems.all());
    }

    @Test
    void anEquipThatCannotBeSavedIsReportedAndGoesToTheServer() throws Exception {
        // the first equip asks CosmeticCatalog for the server's equipment, which needs a running game
        CallbackInfoReturnable<Object> cir = returning("setEquipped-gIAlu-s", null);
        call(new MixinCosmeticCatalog(), "prometheus$setEquipped",
                new PartialEquippedCosmetics(Collections.<BodySlot, Integer>singletonMap(BodySlot.Hat, 12)), null, cir);

        assertFalse(cir.isCancelled());
        assertEquals(Collections.singletonList("CosmeticCatalog.setEquipped"), Problems.all());
    }

    @Test
    void anotherPlayersEquipmentIsLeftAloneWhenNothingIsSaved() throws Exception {
        CallbackInfo ci = new CallbackInfo("applyRemoteEquipped", true);
        call(new MixinCosmeticCatalog(), "prometheus$keepSaved", UUID.randomUUID(), Collections.singletonMap(BodySlot.Hat, 1), ci);
        assertFalse(ci.isCancelled());
        assertEquals(Collections.emptyList(), Problems.all());
    }

    @Test
    void anOutfitThatCannotBeKeptIsReportedAndTheServersApplied() throws Exception {
        Saves.equip(saved("Hat", 12), nothing());
        CallbackInfo ci = new CallbackInfo("applyRemoteEquipped", true);
        // telling the local player apart needs a running game
        call(new MixinCosmeticCatalog(), "prometheus$keepSaved", UUID.randomUUID(), Collections.singletonMap(BodySlot.Hat, 1), ci);
        assertFalse(ci.isCancelled());
        assertEquals(Collections.singletonList("CosmeticCatalog.applyRemoteEquipped"), Problems.all());
    }

    // ---- MixinPolyConnection

    @Test
    void aPacketThatCannotBeAnsweredIsReportedAndSent() throws Exception {
        // answering encodes the packet with PolyPlusClient's JSON, which needs a running game
        CallbackInfoReturnable<Object> cir = returning("sendPacket-IoAF18A", null);
        call(new MixinPolyConnection(), "prometheus$answer", new ServerboundPacket.PlayEmote(148, null, null), cir);

        assertFalse(cir.isCancelled(), "PolyPlus sends it as usual");
        assertEquals(Collections.singletonList("PolyConnection.sendPacket"), Problems.all());
    }

    /** Runs the one method called {@code name}, throwing what it throws. */
    private static Object call(Object target, String name, Object... args) throws Exception {
        Method found = null;
        for (Method method : target.getClass().getDeclaredMethods()) {
            if (!method.getName().equals(name)) continue;
            assertNull(found, "one " + name);
            found = method;
        }
        assertNotNull(found, name);
        found.setAccessible(true);
        try {
            return found.invoke(target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw (Error) e.getCause();
        }
    }
}
