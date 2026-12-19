package ing.prometheusreengineer.minecraft.polyplus.util;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ing.prometheusreengineer.minecraft.log.Log;
import ing.prometheusreengineer.minecraft.util.io.AtomicFiles;
import ing.prometheusreengineer.minecraft.util.os.OS;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * What the player equips, kept in {@code OS.getConfigFolder()/polyplus/equipped.json}. PolyPlus's server never hears
 * of these changes (it would refuse cosmetics the account doesn't own), so this file is the only record of them across
 * launches, and {@code MixinPlayerCosmetics} answers the player's cosmetics from it.
 * <p>
 * Plain types only (slot names, ids, colors), so it works without PolyPlus's classes and the tests need none.
 * Slots are PolyPlus's {@code BodySlot} constant names. Gson is the game's own; Minecraft 1.8.9 ships 2.2.4, so only
 * what that version has is used.
 */
public final class Saves {
    public static final Log log = Log.get("polyplus", "saves");

    static final String FILE = "equipped.json";

    private static Path file = OS.getConfigFolder().resolve("polyplus").resolve(FILE);

    /** Null until something is equipped through the patch: then the server's equipment applies. */
    private static @Nullable Map<String, Integer> equipped;
    private static boolean hasParticleColor;
    private static @Nullable Integer particleColor;
    private static boolean hasSelectedEmote;
    private static @Nullable Integer selectedEmote;
    /** Custom colors per cosmetic id: whether they're on, and each part's color. */
    private static final Map<Integer, Colors> colors = new LinkedHashMap<>();
    private static boolean loaded;

    private Saves() {}

    /** The colors saved for one cosmetic. */
    public static final class Colors {
        public final boolean active;
        public final @Nullable Map<String, Integer> parts;

        public Colors(boolean active, @Nullable Map<String, Integer> parts) {
            this.active = active;
            this.parts = parts == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(parts));
        }
    }

    /** The slots equipped through the patch, by slot name, or null when nothing was ever equipped through it. */
    public static synchronized @Nullable Map<String, Integer> equipped() {
        load();
        return equipped == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(equipped));
    }

    /**
     * Applies an equip request on top of what's saved (or, the first time, on top of {@code current}, the server's
     * equipment, asked for only then) and saves the result. A null id empties its slot.
     *
     * @return the slots now equipped
     */
    public static synchronized @NotNull Map<String, Integer> equip(@NotNull Map<String, Integer> changes, @NotNull Supplier<Map<String, Integer>> current) {
        load();
        Map<String, Integer> next = new LinkedHashMap<>(equipped != null ? equipped : current.get());
        for (Map.Entry<String, Integer> change : changes.entrySet()) {
            if (change.getValue() == null) next.remove(change.getKey());
            else next.put(change.getKey(), change.getValue());
        }
        equipped = next;
        save();
        return Collections.unmodifiableMap(new LinkedHashMap<>(next));
    }

    public static synchronized boolean hasParticleColor() {
        load();
        return hasParticleColor;
    }

    /** The saved particle (aura) color; null means none. Only meaningful when {@link #hasParticleColor()}. */
    public static synchronized @Nullable Integer particleColor() {
        load();
        return particleColor;
    }

    public static synchronized void setParticleColor(@Nullable Integer color) {
        load();
        hasParticleColor = true;
        particleColor = color;
        save();
    }

    public static synchronized boolean hasSelectedEmote() {
        load();
        return hasSelectedEmote;
    }

    /**
     * The emote the player selected (the wardrobe's equipped emote), which PolyPlus keeps only while the game runs; null
     * means none. Only meaningful when {@link #hasSelectedEmote()}.
     */
    public static synchronized @Nullable Integer selectedEmote() {
        load();
        return selectedEmote;
    }

    /** @return whether that changed what's saved */
    public static synchronized boolean selectEmote(@Nullable Integer id) {
        load();
        if (hasSelectedEmote && Objects.equals(selectedEmote, id)) return false;
        hasSelectedEmote = true;
        selectedEmote = id;
        save();
        return true;
    }

    public static synchronized @Nullable Colors colors(int cosmeticId) {
        load();
        return colors.get(cosmeticId);
    }

    public static synchronized void setColors(int cosmeticId, boolean active, @Nullable Map<String, Integer> parts) {
        load();
        colors.put(cosmeticId, new Colors(active, parts));
        save();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            @SuppressWarnings("deprecation") // the static parse methods don't exist in 1.8.9's Gson
            JsonObject root = new JsonParser().parse(reader).getAsJsonObject();
            if (root.has("equipped")) {
                Map<String, Integer> read = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("equipped").entrySet()) {
                    read.put(e.getKey(), e.getValue().getAsInt());
                }
                equipped = read;
            }
            if (root.has("particleColor")) {
                hasParticleColor = true;
                JsonElement color = root.get("particleColor");
                particleColor = color.isJsonNull() ? null : color.getAsInt();
            }
            if (root.has("selectedEmote")) {
                hasSelectedEmote = true;
                JsonElement emote = root.get("selectedEmote");
                selectedEmote = emote.isJsonNull() ? null : emote.getAsInt();
            }
            if (root.has("colors")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("colors").entrySet()) {
                    JsonObject saved = e.getValue().getAsJsonObject();
                    Map<String, Integer> parts = null;
                    if (saved.has("parts") && !saved.get("parts").isJsonNull()) {
                        parts = new LinkedHashMap<>();
                        for (Map.Entry<String, JsonElement> p : saved.getAsJsonObject("parts").entrySet()) {
                            parts.put(p.getKey(), p.getValue().getAsInt());
                        }
                    }
                    colors.put(Integer.parseInt(e.getKey()), new Colors(!saved.has("active") || saved.get("active").getAsBoolean(), parts));
                }
            }
            log.info("%s: loaded, %s slots equipped", FILE, equipped == null ? "no" : String.valueOf(equipped.size()));
        } catch (Throwable e) {
            equipped = null;
            hasParticleColor = false;
            particleColor = null;
            hasSelectedEmote = false;
            selectedEmote = null;
            colors.clear();
            failed("unreadable, starting from the server's cosmetics", e);
        }
    }

    private static void save() {
        JsonObject root = new JsonObject();
        if (equipped != null) {
            JsonObject slots = new JsonObject();
            for (Map.Entry<String, Integer> e : equipped.entrySet()) slots.addProperty(e.getKey(), e.getValue());
            root.add("equipped", slots);
        }
        if (hasParticleColor) root.addProperty("particleColor", particleColor);
        if (hasSelectedEmote) root.addProperty("selectedEmote", selectedEmote);
        if (!colors.isEmpty()) {
            JsonObject all = new JsonObject();
            for (Map.Entry<Integer, Colors> e : colors.entrySet()) {
                JsonObject saved = new JsonObject();
                saved.addProperty("active", e.getValue().active);
                if (e.getValue().parts != null) {
                    JsonObject parts = new JsonObject();
                    for (Map.Entry<String, Integer> p : e.getValue().parts.entrySet()) parts.addProperty(p.getKey(), p.getValue());
                    saved.add("parts", parts);
                }
                all.add(String.valueOf(e.getKey()), saved);
            }
            root.add("colors", all);
        }
        try {
            Files.createDirectories(file.getParent());
            AtomicFiles.writeString(file, new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(root));
        } catch (Throwable e) {
            failed("could not save, the change lasts until the game closes", e);
        }
    }

    /**
     * Reports a failed read or write: a file not saved yet is normal (DEBUG), disk and format errors are one line, and
     * anything else is a bug, with its stack trace.
     */
    private static void failed(String outcome, Throwable e) {
        if (e instanceof NoSuchFileException) log.debug("%s: not saved yet", FILE);
        else if (e instanceof IOException || e instanceof RuntimeException && isFormatError(e)) log.warn("%s: %s: %s", FILE, outcome, e.toString());
        else log.error("%s: %s", FILE, outcome, e);
    }

    private static boolean isFormatError(Throwable e) {
        // Gson's parse errors, and a value of the wrong type (getAsInt on an object, a non-numeric key)
        return e.getClass().getName().startsWith("com.google.gson.") || e instanceof IllegalStateException
                || e instanceof NumberFormatException || e instanceof ClassCastException || e instanceof UnsupportedOperationException;
    }

    /** Points at another file and forgets what was loaded; tests only. */
    static synchronized void use(Path other) {
        file = other;
        equipped = null;
        hasParticleColor = false;
        particleColor = null;
        hasSelectedEmote = false;
        selectedEmote = null;
        colors.clear();
        loaded = false;
    }

    /** The file in use; tests only. */
    static Path file() {
        return file;
    }
}
