package ing.prometheusreengineer.minecraft.polyplus.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticType;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticVariant;
import org.polyfrost.polyplus.client.network.http.responses.EmoteDefinition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** On PolyPlus's own response classes, from the build in {@code lib/polyplus.mock.jar}. */
class CatalogTest {
    @BeforeEach
    @AfterEach
    void clear() {
        Catalog.clear();
    }

    static CosmeticVariant variant(int id, String name) {
        return new CosmeticVariant(id, name, null, Collections.<BodySlot>emptyList(), "https://cdn/" + id, "hash" + id, null, null);
    }

    static CosmeticGroupResponse group(int id, boolean grouped, CosmeticType type, CosmeticVariant... variants) {
        return new CosmeticGroupResponse(id, grouped, type, "Group " + id, Collections.<BodySlot>emptyList(), Arrays.asList(variants));
    }

    private static List<Integer> ids(List<CosmeticGroupResponse> groups) {
        List<Integer> ids = new ArrayList<>();
        for (CosmeticGroupResponse g : groups) ids.add(g.getId());
        return ids;
    }

    @Test
    void theOwnedGroupsGetEveryCatalogCosmeticButEmotesAndUnknownTypes() {
        CosmeticGroupResponse owned = group(1, false, CosmeticType.Hat, variant(1, "Hat"));
        Catalog.remember(Arrays.asList(
                group(1, false, CosmeticType.Hat, variant(1, "Hat")),
                group(22, true, CosmeticType.Cape, variant(23, "Pride"), variant(24, "Aroace")),
                group(148, false, CosmeticType.Emote, variant(148, "Wave")),
                group(9, false, CosmeticType.Unknown, variant(9, "?"))));

        List<CosmeticGroupResponse> all = Catalog.withEveryCosmetic(Collections.singletonList(owned));

        assertEquals(Arrays.asList(1, 22), ids(all));
        assertSame(owned, all.get(0), "the server's own groups first, as sent");
        assertEquals(new HashSet<>(Arrays.asList(1, 23, 24)), Catalog.cosmeticIds());
        assertEquals(Collections.singleton(148), Catalog.emoteIds());
    }

    @Test
    void aPartlyOwnedGroupGetsItsOtherVariants() {
        Catalog.remember(Collections.singletonList(group(22, true, CosmeticType.Cape, variant(23, "Pride"), variant(24, "Aroace"))));

        List<CosmeticGroupResponse> all = Catalog.withEveryCosmetic(Collections.singletonList(group(22, true, CosmeticType.Cape, variant(24, "Aroace"))));

        assertEquals(1, all.size());
        assertEquals(Arrays.asList(variant(24, "Aroace"), variant(23, "Pride")), all.get(0).getVariants());
    }

    @Test
    void aGroupAndASingleCosmeticWithTheSameIdAreDifferent() {
        Catalog.remember(Arrays.asList(group(5, true, CosmeticType.Wings, variant(6, "A")), group(5, false, CosmeticType.Hat, variant(5, "B"))));
        assertEquals(Arrays.asList(5, 5), ids(Catalog.withEveryCosmetic(Collections.<CosmeticGroupResponse>emptyList())));
    }

    @Test
    void emotesBecomeEmoteDefinitions() {
        EmoteDefinition owned = new EmoteDefinition(119, "Clap", "https://cdn/119", "hash119");
        Catalog.remember(Arrays.asList(
                group(119, false, CosmeticType.Emote, variant(119, "Clap")),
                group(148, false, CosmeticType.Emote, variant(148, "Wave"))));

        List<EmoteDefinition> all = Catalog.withEveryEmote(Collections.singletonList(owned));

        assertEquals(2, all.size());
        assertSame(owned, all.get(0));
        assertEquals(new EmoteDefinition(148, "Wave", "https://cdn/148", "hash148"), all.get(1));
    }

    @Test
    void aLookupOfAFewIdsNeverShrinksTheCatalog() {
        Catalog.remember(Arrays.asList(group(1, false, CosmeticType.Hat, variant(1, "Hat")), group(2, false, CosmeticType.Cape, variant(2, "Cape"))));
        Catalog.remember(Collections.singletonList(group(2, false, CosmeticType.Cape, variant(2, "Cape, renamed"))));

        assertEquals(Arrays.asList(1, 2), ids(Catalog.groups()));
        assertEquals("Cape, renamed", Catalog.groups().get(1).getVariants().get(0).getName(), "updated in place");
    }

    @Test
    void withNoCatalogTheServersAnswerStands() {
        List<CosmeticGroupResponse> owned = Collections.singletonList(group(1, false, CosmeticType.Hat, variant(1, "Hat")));
        assertEquals(owned, Catalog.withEveryCosmetic(owned));
        assertEquals(Collections.emptyList(), Catalog.withEveryEmote(Collections.<EmoteDefinition>emptyList()));
    }
}
