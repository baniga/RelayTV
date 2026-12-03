package tv.relay.player;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class OpenCatalogTest {
    @Test public void worldResultsExcludeKnownIsraeliTitlesAndCoproductions() throws Exception {
        Set<String> israeli=new HashSet<>(Arrays.asList("tt4565380"));
        assertTrue(OpenCatalog.knownIsraeli(new JSONObject().put("id","tt4565380"),israeli));
        assertTrue(OpenCatalog.knownIsraeli(new JSONObject().put("country","France, Israel"),israeli));
        assertFalse(OpenCatalog.knownIsraeli(new JSONObject().put("country","Germany"),israeli));
        assertTrue(DiscoveryCatalog.israeli(new JSONObject("{\"origin_country\":[\"IL\"]}")));
        assertTrue(DiscoveryCatalog.israeli(new JSONObject("{\"production_countries\":[{\"iso_3166_1\":\"IL\"}]}")));
        assertFalse(DiscoveryCatalog.israeli(new JSONObject("{\"origin_country\":[\"US\"]}")));
    }
    @Test public void episodeNumbersAreSortedAndRepeatedNumbersOccurOnce() throws Exception {
        JSONObject source=new JSONObject("{\"videos\":[{\"season\":2,\"number\":3,\"name\":\"Three\"},{\"season\":0,\"episode\":1},{\"season\":2,\"episode\":1},{\"season\":2,\"episode\":3},{\"name\":\"Trailer\"}]}");
        SortedMap<Integer,SortedMap<Integer,JSONObject>> episodes=OpenCatalog.episodes(source);
        assertEquals(Arrays.asList(0,2),new ArrayList<>(episodes.keySet()));
        assertEquals(Arrays.asList(1,3),new ArrayList<>(episodes.get(2).keySet()));
        assertTrue(OpenCatalog.episodes(null).isEmpty());
    }
    @Test public void queriesAreEncodedAsOnePathSegment() throws Exception {
        assertEquals("a%2Fb%20%26%2B",OpenCatalog.encode("a/b &+"));
    }
}
