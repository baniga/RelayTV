package tv.relay.player;

import org.json.*;
import org.junit.Test;
import java.io.StringReader;
import java.util.*;
import static org.junit.Assert.*;

public class SeasonCatalogTest {
    @Test public void playlistRetainsGenreYearImageAndEpisode()throws Exception{
        String m="#EXTM3U\n#EXTINF:-1 tvg-genre=\"Drama\" tvg-year=\"2022\" tvg-logo=\"still.jpg\",Show S02E03\nseries/3.mp4\n";
        Catalog.Item e=Catalog.m3u(new StringReader(m),new Catalog.Source(),"https://example.test/a.m3u").get(0);
        assertEquals(3,e.episode);assertEquals("2",e.season);assertEquals("2022",e.release);
        assertEquals("Drama",e.genre);assertEquals("https://example.test/still.jpg",e.logo);
    }
    @Test public void catalogueImagesAndDescriptionsStayWithTheirEpisode()throws Exception{
        JSONObject meta=new JSONObject("{videos:[{season:2,episode:3,name:'Episode 3',description:'Plot',thumbnail:'still.jpg'}]}");
        JSONObject e=OpenCatalog.episodes(meta).get(2).get(3);
        assertEquals("still.jpg",e.getString("still_path"));assertEquals("Plot",e.getString("overview"));
        assertEquals("",HebrewText.episodeName(e.getString("name"),3));
        assertEquals("פתיחה",HebrewText.episodeName("פתיחה",3));assertFalse(HebrewText.needs("פתיחה"));
        assertTrue(HebrewText.needs("The visitor arrives."));assertFalse(HebrewText.needs("2026"));
    }
    @Test public void intersectionAndChronologicalOrderKeepUnknownYearsLast(){
        CatalogFilters f=new CatalogFilters();f.genre="קומדיה";f.year="2026";
        assertTrue(f.accepts("2026","Drama,Comedy"));assertFalse(f.accepts("2025","Comedy"));assertFalse(f.accepts("2026","Drama"));
        assertTrue(f.accepts("2026","דרמה קומית"));f.order=1;assertTrue(f.compare("2026","2025")<0);
        assertTrue(f.compare("","2026")>0);f.order=2;assertTrue(f.compare("2026","2025")>0);assertTrue(f.compare("","2025")>0);
    }
}
