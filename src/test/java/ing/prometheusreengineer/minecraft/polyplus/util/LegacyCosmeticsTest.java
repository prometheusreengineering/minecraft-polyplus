package ing.prometheusreengineer.minecraft.polyplus.util;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticType;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticVariant;
import org.polyfrost.polyplus.client.network.http.responses.EmoteDefinition;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static ing.prometheusreengineer.minecraft.polyplus.util.CatalogTest.group;
import static ing.prometheusreengineer.minecraft.polyplus.util.CatalogTest.variant;
import static org.junit.jupiter.api.Assertions.*;

/** The list of every cosmetic ever listed, read with PolyPlus's own serializer, and what the player owns with it. */
class LegacyCosmeticsTest {
    private static final String CAPES = "\"g22\": {\"id\": 22, \"grouped\": true, \"type\": \"cape\", \"name\": \"Pride\","
            + " \"allowed_slots\": [\"cape\"], \"variants\": [{\"id\": 23, \"name\": \"Old name\", \"hash\": \"a\"},"
            + " {\"id\": 24, \"name\": \"Gone\", \"hash\": \"b\"}]}";
    private static final String HAT = "\"c9\": {\"id\": 9, \"type\": \"hat\", \"added_later\": 1, \"variants\": [{\"id\": 9, \"name\": \"Hat\", \"hash\": \"c\"}]}";
    private static final String EMOTE = "\"c148\": {\"id\": 148, \"type\": \"emote\", \"variants\": [{\"id\": 148, \"name\": \"Wave\", \"hash\": \"d\"}]}";

    @TempDir
    Path folder;

    @BeforeEach
    @AfterEach
    void clear() {
        Catalog.clear();
    }

    private Path file(String name, String... entries) throws Exception {
        return Files.write(folder.resolve(name), ("{" + String.join(",", entries) + "}").getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> variants(CosmeticGroupResponse group) {
        List<String> names = new ArrayList<>();
        for (CosmeticVariant variant : group.getVariants()) names.add(variant.getName());
        return names;
    }

    @Test
    void whatPolyPlusNoLongerListsStaysOwned() throws Exception {
        Catalog.remember(Collections.singletonList(group(22, true, CosmeticType.Cape, variant(23, "Pride"))));
        LegacyCosmetics.load(file("list.json", CAPES, HAT, EMOTE, "\"c1\": \"not a group\""));

        List<CosmeticGroupResponse> owned = Catalog.withEveryCosmetic(Collections.<CosmeticGroupResponse>emptyList());
        assertEquals(2, owned.size());
        assertEquals(Arrays.asList("Pride", "Gone"), variants(owned.get(0)), "the catalog's own variants stand");
        assertEquals(Collections.singletonList("Hat"), variants(owned.get(1)));

        List<EmoteDefinition> emotes = Catalog.withEveryEmote(Collections.<EmoteDefinition>emptyList());
        assertEquals(1, emotes.size());
        assertEquals(148, emotes.get(0).getId());
    }

    @Test
    void theDownloadReplacesTheCopyAndAFailedOneKeepsIt() throws Exception {
        Path file = folder.resolve("cosmetics.json");
        LegacyCosmetics.load(file); // the first start: nothing there yet
        byte[] list = ("{" + HAT + "}").getBytes(StandardCharsets.UTF_8);
        AtomicReference<byte[]> served = new AtomicReference<>(list);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, served.get().length);
            exchange.getResponseBody().write(served.get());
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/cosmetics.json";
            LegacyCosmetics.download(url, file);
            assertArrayEquals(list, Files.readAllBytes(file));
            for (String broken : new String[]{"{}", "[1"}) {
                served.set(broken.getBytes(StandardCharsets.UTF_8));
                LegacyCosmetics.download(url, file);
            }
        } finally {
            server.stop(0);
        }
        LegacyCosmetics.load(Files.write(folder.resolve("broken.json"), new byte[]{'['}));

        assertEquals(1, LegacyCosmetics.groups().size());
        assertEquals(9, LegacyCosmetics.groups().get(0).getId());
        assertArrayEquals(list, Files.readAllBytes(file));
    }

    @Test
    void nothingRunsInTheBackgroundWhileTheGameStarts() {
        LegacyCosmetics.pending = null; // another test may have started the patch
        Set<Thread> before = downloads();
        try {
            LegacyCosmetics.update();
            LegacyCosmetics.start();
            assertTrue(before.containsAll(downloads()), "neither update before start nor start itself downloads");
            assertNotNull(LegacyCosmetics.pending, "the download waits for update");
        } finally {
            LegacyCosmetics.pending = null;
        }
    }

    private static Set<Thread> downloads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("Prometheus - PolyPlus legacy cosmetics")).collect(Collectors.toSet());
    }
}
