package ing.prometheusreengineer.minecraft.polyplus.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SelectedEmoteTest {
    private static final Set<Integer> OWNED = new HashSet<>(Arrays.asList(148, 150));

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

    @Test
    void nothingComesBackUntilThePlayerSelectsAnEmote() {
        assertNull(SelectedEmote.restore(null, OWNED));
        assertFalse(Saves.hasSelectedEmote());
    }

    @Test
    void aSelectedEmoteComesBackAfterARelaunch() {
        SelectedEmote.selected(148, OWNED);
        Saves.use(Saves.file());
        assertEquals(Integer.valueOf(148), SelectedEmote.restore(null, OWNED));
    }

    @Test
    void whatPolyPlusAlreadyHasStands() {
        SelectedEmote.selected(148, OWNED);
        Integer current = 150;
        assertSame(current, SelectedEmote.restore(current, OWNED));
    }

    @Test
    void anUnequippedEmoteStaysUnequipped() {
        SelectedEmote.selected(148, OWNED);
        SelectedEmote.selected(null, OWNED);
        Saves.use(Saves.file());
        assertTrue(Saves.hasSelectedEmote());
        assertNull(SelectedEmote.restore(null, OWNED));
    }

    @Test
    void anEmoteNotOwnedIsNeitherSavedNorRestored() {
        SelectedEmote.selected(148, OWNED);
        SelectedEmote.selected(999, OWNED); // PolyPlus drops it too
        assertEquals(Integer.valueOf(148), Saves.selectedEmote());
        // before the player's emotes load, nothing is owned yet
        assertNull(SelectedEmote.restore(null, Collections.<Integer>emptySet()));
        assertEquals(Integer.valueOf(148), SelectedEmote.restore(null, OWNED));
    }
}
