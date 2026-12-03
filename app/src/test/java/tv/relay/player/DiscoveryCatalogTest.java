package tv.relay.player;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscoveryCatalogTest {
    @Test public void acceptsOnlyTitleIdentifiersAndImdbTitleLinks() throws Exception {
        assertEquals("tt1234567",DiscoveryCatalog.imdbInput("https://www.imdb.com/title/tt1234567/?ref_=abc"));
        assertEquals("tt1234567",DiscoveryCatalog.imdbInput("tt1234567"));
        assertEquals("",DiscoveryCatalog.imdbInput("https://example.org/title/tt1234567"));
        assertEquals("",DiscoveryCatalog.imdbInput("tt1234567xyz"));
        assertEquals("tt1234567",DiscoveryCatalog.imdb(new JSONObject("{\"external_ids\":{\"imdb_id\":\"tt1234567\"}}")));
        assertEquals("",DiscoveryCatalog.imdb(new JSONObject("{\"external_ids\":{\"imdb_id\":null}}")));
    }
    @Test public void requiresTheRequestedEpisodeAcrossCommonNamingConventions() {
        for(String label:new String[]{"Title.S02E03.1080p","Name 2x03","כותר עונה 2 פרק 3","Season 02 - Episode 03"})
            assertTrue(label,DiscoveryCatalog.episodeMatches(label,2,3));
        for(String label:new String[]{"S02E30","S02E031","S01E03","S12E03","12x03","No episode"})
            assertFalse(label,DiscoveryCatalog.episodeMatches(label,2,3));
        assertTrue(DiscoveryCatalog.episodeMatches("Film", -1, -1));
    }
}
