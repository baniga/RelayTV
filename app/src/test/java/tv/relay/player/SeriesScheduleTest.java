package tv.relay.player;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SeriesScheduleTest {
    @Test public void rerunsDoNotBecomePremieresAndEpisodesAreDeduplicated()throws Exception{
        JSONArray shows=new JSONArray();
        for(String date:new String[]{"2017-12-01","2026-11-25","2026-12-07",""})shows.put(new JSONObject().put("id",shows.length()+1).put("premiere",date));
        JSONArray eps=new JSONArray();
        for(String date:new String[]{"2026-11-24","2026-12-04","2026-12-02","2026-12-03"})
            eps.put(new JSONArray().put(1).put(date).put(1).put(2));
        eps.put(new JSONArray().put(2).put("2026-11-30").put(1).put(1));
        SeriesSchedule.Listings r=SeriesSchedule.select(new JSONObject().put("shows",shows).put("episodes",eps),"2026-12-03","2026-11-27","2026-12-06");
        assertEquals(2,r.week.size());assertEquals("2026-12-03",r.week.get(0).date);
        assertEquals(2,r.premieres.size());assertEquals(2,r.premieres.get(0).id());
    }
    @Test public void foreignChannelsAreExcludedAndMissingImdbIsAllowed()throws Exception{
        JSONObject network=new JSONObject().put("name","HOT3").put("country",new JSONObject().put("code","IL"));
        JSONObject item=new JSONObject().put("name","Title").put("id",123).put("network",network);
        assertEquals("",SeriesSchedule.compact(item).getString("imdb"));
        network.getJSONObject("country").put("code","US");assertNull(SeriesSchedule.compact(item));
    }
}
