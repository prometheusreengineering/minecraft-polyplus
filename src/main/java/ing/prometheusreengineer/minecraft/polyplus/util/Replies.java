package ing.prometheusreengineer.minecraft.polyplus.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import ing.prometheusreengineer.minecraft.polyplus.Logs;
import ing.prometheusreengineer.minecraft.polyplus.Problems;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.polyfrost.polyplus.client.PolyPlusClient;
import org.polyfrost.polyplus.client.network.websocket.PolyConnection;
import org.polyfrost.polyplus.client.network.websocket.ServerboundPacket;
import org.polyfrost.polyplus.client.utils.ClientPlatform;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Answers the websocket packets PolyPlus's server would refuse for cosmetics the account doesn't own: playing and
 * stopping an emote, and saving the particle (aura) color or a cosmetic's custom colors. The packet never reaches the
 * server; the reply the server would send is handed to PolyPlus as if it came over the websocket, so PolyPlus handles
 * it its usual way. Colors are saved in {@link Saves}.
 * <p>
 * The packets are read as the JSON PolyPlus would send (its own serializer), so this only depends on the wire format,
 * which the server depends on too. Replies arrive on a thread of their own, after the send returns, as a server's
 * would.
 */
public final class Replies {
    private static final ExecutorService DELIVERY = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "prometheus-polyplus-replies");
        t.setDaemon(true);
        return t;
    });

    /** PolyConnection's private {@code process(String)}, which handles each message from the server. */
    private static volatile @Nullable Method process;

    /** How many packets of each type were answered here, for the in-game checks. */
    private static final Map<String, AtomicInteger> answered = new ConcurrentHashMap<>();

    private Replies() {}

    /**
     * Answers {@code packet} here when it's one of ours.
     *
     * @return whether it was answered; if not, PolyPlus sends it to its server as usual
     */
    public static boolean answer(@NotNull ServerboundPacket packet) {
        Method deliver = processMethod();
        if (deliver == null) return false;
        String sent = PolyPlusClient.JSON.encodeToString(ServerboundPacket.Companion.serializer(), packet);
        @SuppressWarnings("deprecation") // the static parse methods don't exist in 1.8.9's Gson
        JsonObject json = new JsonParser().parse(sent).getAsJsonObject();
        List<String> replies = handle(json, String.valueOf(ClientPlatform.INSTANCE.localPlayerUuid()), System.currentTimeMillis());
        if (replies == null) return false;
        for (String reply : replies) deliver(deliver, reply);
        count(json.get("type").getAsString());
        return true;
    }

    /** How many {@code type} packets (PolyPlus's name, e.g. {@code PlayEmote}) were answered here so far. */
    public static int answered(@NotNull String type) {
        AtomicInteger n = answered.get(type);
        return n == null ? 0 : n.get();
    }

    private static void count(String type) {
        AtomicInteger n = answered.get(type);
        if (n == null) {
            answered.putIfAbsent(type, new AtomicInteger());
            n = answered.get(type);
        }
        n.incrementAndGet();
    }

    /**
     * Saves what {@code sent} changes and returns the server's replies to it, or null when it isn't one of ours.
     *
     * @param player the local player's UUID, as PolyPlus writes it
     */
    static @Nullable List<String> handle(@NotNull JsonObject sent, @NotNull String player, long now) {
        String type = string(sent, "type");
        if (type == null) return null;
        Long requestId = number(sent, "request_id");
        JsonObject reply = new JsonObject();
        switch (type) {
            case "PlayEmote": {
                int emote = sent.get("emote_id").getAsInt();
                reply.addProperty("type", "PlayerEmoteStarted");
                reply.addProperty("player", player);
                reply.addProperty("emote_id", emote);
                reply.addProperty("start_time", now);
                if (sent.has("anchor")) reply.add("anchor", sent.get("anchor"));
                if (requestId != null) reply.addProperty("request_id", requestId);
                Logs.REPLIES.info("emote %d: played locally", emote);
                return Collections.singletonList(reply.toString());
            }
            case "StopEmote": {
                reply.addProperty("type", "PlayerEmoteStopped");
                reply.addProperty("player", player);
                Logs.REPLIES.info("emote: stopped locally");
                return Collections.singletonList(reply.toString());
            }
            case "SetParticleColor": {
                Integer color = sent.has("color") && !sent.get("color").isJsonNull() ? sent.get("color").getAsInt() : null;
                Saves.setParticleColor(color);
                Logs.REPLIES.info("particle color %s: saved", color == null ? "none" : String.format("#%06x", color & 0xFFFFFF));
                if (requestId == null) return Collections.emptyList();
                reply.addProperty("type", "ParticleColorSaved");
                reply.addProperty("request_id", requestId);
                reply.add("color", color == null ? JsonNull.INSTANCE : new JsonPrimitive(color));
                return Collections.singletonList(reply.toString());
            }
            case "SetCosmeticColors": {
                int cosmetic = sent.get("cosmetic_id").getAsInt();
                boolean active = !sent.has("active") || sent.get("active").getAsBoolean();
                Map<String, Integer> parts = null;
                if (sent.has("colors") && !sent.get("colors").isJsonNull()) {
                    parts = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonElement> e : sent.getAsJsonObject("colors").entrySet()) {
                        parts.put(e.getKey(), e.getValue().getAsInt());
                    }
                }
                Saves.setColors(cosmetic, active, parts);
                Logs.REPLIES.info("cosmetic %d: colors saved (%s)", cosmetic, active ? "on" : "off");
                if (requestId == null) return Collections.emptyList();
                reply.addProperty("type", "CosmeticColorsSaved");
                reply.addProperty("request_id", requestId);
                reply.addProperty("cosmetic_id", cosmetic);
                reply.add("colors", sent.has("colors") ? sent.get("colors") : JsonNull.INSTANCE);
                reply.addProperty("active", active);
                return Collections.singletonList(reply.toString());
            }
            default:
                return null;
        }
    }

    private static void deliver(final Method process, final String message) {
        DELIVERY.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    process.invoke(PolyConnection.INSTANCE, message);
                } catch (Throwable e) {
                    Problems.report("PolyConnection.process", e);
                }
            }
        });
    }

    private static @Nullable Method processMethod() {
        Method found = process;
        if (found != null) return found;
        try {
            found = PolyConnection.class.getDeclaredMethod("process", String.class);
            found.setAccessible(true);
            process = found;
            return found;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Problems.report("PolyConnection.process", e);
            return null;
        }
    }

    private static @Nullable String string(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static @Nullable Long number(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsLong();
    }
}
