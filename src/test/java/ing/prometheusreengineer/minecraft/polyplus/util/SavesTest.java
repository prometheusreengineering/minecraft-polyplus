package ing.prometheusreengineer.minecraft.polyplus.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class SavesTest {
    @TempDir
    Path dir;

    private Path original;
    private Path file;

    @BeforeEach
    void useATempFile() {
        original = Saves.file();
        file = dir.resolve("polyplus").resolve(Saves.FILE);
        Saves.use(file);
    }

    @AfterEach
    void restore() {
        Saves.use(original);
    }

    private static Supplier<Map<String, Integer>> server(final Map<String, Integer> slots) {
        return new Supplier<Map<String, Integer>>() {
            @Override
            public Map<String, Integer> get() {
                return slots;
            }
        };
    }

    private static Map<String, Integer> map(Object... pairs) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], (Integer) pairs[i + 1]);
        return map;
    }

    @Test
    void nothingIsSavedAtFirst() {
        assertNull(Saves.equipped(), "the server's equipment applies");
        assertFalse(Saves.hasParticleColor());
        assertFalse(Saves.hasSelectedEmote());
        assertNull(Saves.colors(12));
        assertFalse(Files.exists(file));
    }

    @Test
    void theFirstEquipStartsFromTheServersEquipment() {
        Map<String, Integer> now = Saves.equip(map("Hat", 12), server(map("Cape", 23, "Hat", 4)));
        assertEquals(map("Cape", 23, "Hat", 12), now);
        assertEquals(map("Cape", 23, "Hat", 12), Saves.equipped());
    }

    @Test
    void laterEquipsIgnoreTheServerAndANullEmptiesTheSlot() {
        Saves.equip(map("Hat", 12), server(Collections.<String, Integer>emptyMap()));
        Map<String, Integer> now = Saves.equip(map("Hat", null, "Wings", 40), new Supplier<Map<String, Integer>>() {
            @Override
            public Map<String, Integer> get() {
                throw new AssertionError("asked for the server's equipment again");
            }
        });
        assertEquals(map("Wings", 40), now);
    }

    @Test
    void everythingSurvivesARelaunch() {
        Saves.equip(map("Hat", 12, "Cape", 23), server(Collections.<String, Integer>emptyMap()));
        Saves.setParticleColor(0x3FA9F5);
        Saves.selectEmote(148);
        Saves.setColors(12, false, map("primary", 0xFF0000));
        Saves.setColors(23, true, null);

        Saves.use(file);

        assertEquals(map("Hat", 12, "Cape", 23), Saves.equipped());
        assertTrue(Saves.hasParticleColor());
        assertEquals(Integer.valueOf(0x3FA9F5), Saves.particleColor());
        assertTrue(Saves.hasSelectedEmote());
        assertEquals(Integer.valueOf(148), Saves.selectedEmote());
        assertFalse(Saves.colors(12).active);
        assertEquals(map("primary", 0xFF0000), Saves.colors(12).parts);
        assertTrue(Saves.colors(23).active);
        assertNull(Saves.colors(23).parts);
    }

    @Test
    void noParticleColorIsSavedApartFromNeverChoosingOne() {
        Saves.setParticleColor(null);
        Saves.use(file);
        assertTrue(Saves.hasParticleColor(), "the player chose none");
        assertNull(Saves.particleColor());
    }

    @Test
    void selectingTheSameEmoteAgainChangesNothing() {
        assertTrue(Saves.selectEmote(148));
        assertFalse(Saves.selectEmote(148));
        assertTrue(Saves.selectEmote(null));
        assertFalse(Saves.selectEmote(null));
        Saves.use(file);
        assertTrue(Saves.hasSelectedEmote(), "the player unequipped it");
        assertNull(Saves.selectedEmote());
    }

    @Test
    void anUnreadableFileStartsFromTheServer() throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, "{\"equipped\": [1, 2".getBytes(StandardCharsets.UTF_8));
        assertNull(Saves.equipped());

        Saves.equip(map("Hat", 12), server(Collections.<String, Integer>emptyMap()));
        Saves.use(file);
        assertEquals(map("Hat", 12), Saves.equipped(), "the next save replaces it");
    }

    @Test
    void aValueOfTheWrongTypeStartsFromTheServer() throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, "{\"particleColor\": 5, \"selectedEmote\": 148, \"equipped\": {\"Hat\": {}}}".getBytes(StandardCharsets.UTF_8));
        assertNull(Saves.equipped());
        assertFalse(Saves.hasParticleColor(), "nothing from a file that's partly wrong");
        assertFalse(Saves.hasSelectedEmote());
    }

    @Test
    void aSaveThatFailsLastsUntilTheGameCloses() throws IOException {
        // the folder is a file, so nothing can be written under it
        Files.write(dir.resolve("blocked"), new byte[0]);
        Saves.use(dir.resolve("blocked").resolve(Saves.FILE));
        Saves.equip(map("Hat", 12), server(Collections.<String, Integer>emptyMap()));
        assertEquals(map("Hat", 12), Saves.equipped());
    }

    @Test
    void theFileIsReadableJson() throws IOException {
        Saves.equip(map("Hat", 12), server(Collections.<String, Integer>emptyMap()));
        Saves.setParticleColor(7);
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"Hat\": 12"), json);
        assertTrue(json.contains("\"particleColor\": 7"), json);
    }
}
