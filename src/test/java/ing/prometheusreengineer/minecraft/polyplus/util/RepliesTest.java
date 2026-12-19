package ing.prometheusreengineer.minecraft.polyplus.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The replies, from the JSON PolyPlus sends (its field names, {@code type} as the class discriminator) to the JSON its
 * server would answer, which PolyPlus decodes into its {@code ClientboundPacket}s.
 */
class RepliesTest {
    private static final String PLAYER = "5f2e8b4e-0000-4000-8000-000000000001";

    @TempDir
    Path dir;

    private Path original;

    @BeforeEach
    void useATempFile() {
        original = Saves.file();
        Saves.use(dir.resolve(Saves.FILE));
    }

    @AfterEach
    void restore() {
        Saves.use(original);
    }

    private static JsonObject json(String text) {
        @SuppressWarnings("deprecation")
        JsonObject parsed = new JsonParser().parse(text).getAsJsonObject();
        return parsed;
    }

    private static JsonObject only(List<String> replies) {
        assertNotNull(replies, "answered");
        assertEquals(1, replies.size());
        return json(replies.get(0));
    }

    @Test
    void anEmotePlaysForTheLocalPlayerWithItsAnchorAndRequest() {
        JsonObject reply = only(Replies.handle(json("{\"type\":\"PlayEmote\",\"emote_id\":148,\"anchor\":{\"x\":1.5},\"request_id\":7}"), PLAYER, 1000L));
        assertEquals(json("{\"type\":\"PlayerEmoteStarted\",\"player\":\"" + PLAYER + "\",\"emote_id\":148,\"start_time\":1000,"
                + "\"anchor\":{\"x\":1.5},\"request_id\":7}"), reply);
    }

    @Test
    void anEmoteWithoutAnchorOrRequestPlaysToo() {
        JsonObject reply = only(Replies.handle(json("{\"type\":\"PlayEmote\",\"emote_id\":148,\"anchor\":null,\"request_id\":null}"), PLAYER, 5L));
        assertEquals(148, reply.get("emote_id").getAsInt());
        assertFalse(reply.has("request_id"));
    }

    @Test
    void stoppingAnEmoteStopsTheLocalPlayers() {
        JsonObject reply = only(Replies.handle(json("{\"type\":\"StopEmote\",\"emote_id\":null,\"start_time\":null}"), PLAYER, 0L));
        assertEquals(json("{\"type\":\"PlayerEmoteStopped\",\"player\":\"" + PLAYER + "\"}"), reply);
    }

    @Test
    void aParticleColorIsSavedAndConfirmed() {
        JsonObject reply = only(Replies.handle(json("{\"type\":\"SetParticleColor\",\"color\":4172277,\"request_id\":3}"), PLAYER, 0L));
        assertEquals(json("{\"type\":\"ParticleColorSaved\",\"request_id\":3,\"color\":4172277}"), reply);
        assertEquals(Integer.valueOf(4172277), Saves.particleColor());
    }

    @Test
    void clearingTheParticleColorWithoutARequestIdIsSavedWithNoReply() {
        assertEquals(Collections.emptyList(), Replies.handle(json("{\"type\":\"SetParticleColor\",\"color\":null,\"request_id\":null}"), PLAYER, 0L));
        assertTrue(Saves.hasParticleColor());
        assertNull(Saves.particleColor());
    }

    @Test
    void customColorsAreSavedAndConfirmed() {
        JsonObject reply = only(Replies.handle(json("{\"type\":\"SetCosmeticColors\",\"cosmetic_id\":23,\"colors\":{\"primary\":255},"
                + "\"active\":false,\"request_id\":9}"), PLAYER, 0L));
        assertEquals(json("{\"type\":\"CosmeticColorsSaved\",\"request_id\":9,\"cosmetic_id\":23,\"colors\":{\"primary\":255},\"active\":false}"), reply);
        assertFalse(Saves.colors(23).active);
        assertEquals(Integer.valueOf(255), Saves.colors(23).parts.get("primary"));
    }

    @Test
    void customColorsWithoutColorsOrRequestAreSavedWithNoReply() {
        assertEquals(Collections.emptyList(), Replies.handle(json("{\"type\":\"SetCosmeticColors\",\"cosmetic_id\":23,\"colors\":null}"), PLAYER, 0L));
        assertTrue(Saves.colors(23).active);
        assertNull(Saves.colors(23).parts);
    }

    @Test
    void everythingElseGoesToTheServer() {
        assertNull(Replies.handle(json("{\"type\":\"SubscribePlayers\",\"players\":[]}"), PLAYER, 0L));
        assertNull(Replies.handle(json("{\"type\":\"SharedEmoteRequest\",\"emote_id\":1,\"target\":\"x\"}"), PLAYER, 0L));
        assertNull(Replies.handle(json("{\"players\":[]}"), PLAYER, 0L), "no type");
        assertEquals(0, Replies.answered("SubscribePlayers"));
    }
}
