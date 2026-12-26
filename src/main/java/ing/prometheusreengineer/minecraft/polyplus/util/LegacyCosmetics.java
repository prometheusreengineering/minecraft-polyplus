package ing.prometheusreengineer.minecraft.polyplus.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ing.prometheusreengineer.minecraft.log.Log;
import ing.prometheusreengineer.minecraft.util.http.Http;
import ing.prometheusreengineer.minecraft.util.io.AtomicFiles;
import ing.prometheusreengineer.minecraft.util.os.OS;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.libs.serialization.json.Json;
import org.polyfrost.polyplus.libs.serialization.json.JsonKt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Every cosmetic group PolyPlus's catalog has ever listed, so the ones PolyPlus takes out of it stay owned
 * ({@link Catalog}). minecraft-polyplus-data's record workflow keeps the list up to date;
 * {@code OS.getConfigFolder()/polyplus/cosmetics.json} is the last copy downloaded.
 */
public final class LegacyCosmetics {
    private static final Log log = Log.get("polyplus", "cosmetics");
    static final String DOWNLOAD_URL =
            "https://raw.githubusercontent.com/prometheusreengineering/minecraft-polyplus-data/main/cosmetics.json";

    /** The groups as JSON: this starts before PolyPlus's classes may load, so {@link #groups} makes them PolyPlus's. */
    private static JsonObject entries = new JsonObject();
    private static List<CosmeticGroupResponse> groups = Collections.emptyList();
    private static boolean read = true;

    private LegacyCosmetics() {}

    /** Where {@link #update} saves the list, from {@link #start} until then. */
    static Path pending;

    /** Reads the last copy downloaded. */
    public static synchronized void start() {
        Path file = OS.getConfigFolder().resolve("polyplus").resolve("cosmetics.json");
        load(file);
        pending = file;
    }

    /**
     * Downloads the current list, in the background; only the first call after {@link #start} does. For when the game
     * is up: while it starts, a second thread loading classes breaks Mixin, which then loses those classes for good.
     */
    public static synchronized void update() {
        Path file = pending;
        if (file == null) return;
        pending = null;
        Thread thread = new Thread(() -> download(DOWNLOAD_URL, file), "Prometheus - PolyPlus legacy cosmetics");
        thread.setDaemon(true);
        thread.start();
    }

    static void load(Path file) {
        if (!Files.exists(file)) return;
        try {
            log.info("cosmetics.json: %d groups", use(Files.readAllBytes(file)));
        } catch (Exception e) {
            log.warn("cosmetics.json: unreadable, waiting for the download: %s", e.toString());
        }
    }

    static void download(String url, Path file) {
        try {
            byte[] json = Http.get(url);
            int count = use(json);
            AtomicFiles.write(file, json);
            log.info("downloaded cosmetics.json: %d groups", count);
        } catch (Exception e) {
            log.warn("downloaded cosmetics.json: failed, keeping the last copy: %s", e.toString());
        }
    }

    private static int use(byte[] json) {
        @SuppressWarnings("deprecation") // the static parse methods don't exist in 1.8.9's Gson
        JsonObject parsed = new JsonParser().parse(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
        int count = parsed.entrySet().size();
        if (count == 0) throw new IllegalArgumentException("not a list of cosmetics");
        replace(parsed);
        return count;
    }

    private static synchronized void replace(JsonObject parsed) {
        entries = parsed;
        read = false;
    }

    /** The groups, read with PolyPlus's own serializer; one this PolyPlus can't read is left out. */
    static synchronized @NotNull List<CosmeticGroupResponse> groups() {
        if (read) return groups;
        Json json = JsonKt.Json(Json.Default, builder -> {
            builder.setIgnoreUnknownKeys(true);
            return Unit.INSTANCE;
        });
        List<CosmeticGroupResponse> all = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
            try {
                all.add(json.decodeFromString(CosmeticGroupResponse.Companion.serializer(), entry.getValue().toString()));
            } catch (RuntimeException e) {
                log.warn("cosmetics.json: %s left out: %s", entry.getKey(), e.toString());
            }
        }
        groups = Collections.unmodifiableList(all);
        read = true;
        return groups;
    }

    /** Forgets every group; tests only. */
    static synchronized void clear() {
        groups = Collections.emptyList();
        read = true;
    }
}
