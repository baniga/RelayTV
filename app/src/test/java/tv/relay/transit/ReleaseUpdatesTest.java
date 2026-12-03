package tv.relay.transit;

import org.junit.Test;
import org.json.*;
import java.net.URL;
import java.io.IOException;
import static org.junit.Assert.*;

public class ReleaseUpdatesTest {
    private JSONObject release(String filename)throws Exception{
        return new JSONObject().put("tag_name","v1.14.0").put("draft",false).put("prerelease",false)
                .put("assets",new JSONArray().put(new JSONObject().put("name",filename).put("id",12)
                        .put("state","uploaded").put("size",20)));
    }
    @Test public void stableAndCorrectEditionOnly()throws Exception {
        ReleaseUpdates c=new ReleaseUpdates(ReleaseUpdates.COMMUNITY);
        JSONObject json=release("RelayTV-Community-1.14.0.apk");
        assertEquals(12,c.select(json,"1.9.9").id);assertNull(c.select(json,"1.14.0"));
        assertNull(c.select(json,"2.0.0"));
        assertThrows(IOException.class,()->new ReleaseUpdates(ReleaseUpdates.PERSONAL).select(json,"1.9.9"));
        assertThrows(IOException.class,()->c.select(json.put("prerelease",true),"1.9.9"));
    }
    @Test public void rejectsUnexpectedDigestsAndRedirects()throws Exception {
        JSONObject json=release("RelayTV-Transit-Lab-1.14.0.apk");
        json.getJSONArray("assets").getJSONObject(0).put("digest","sha256:0123");
        assertThrows(IOException.class,()->new ReleaseUpdates(ReleaseUpdates.PERSONAL).select(json,"1.13.0"));
        assertTrue(ReleaseUpdates.trusted(new URL("https://release-assets.githubusercontent.com/file")));
        for(String url:new String[]{"http://api.github.com/file","https://api.github.com.evil.example/file","https://evil@github.com/file","https://github.com:9090/file"})
            assertFalse(ReleaseUpdates.trusted(new URL(url)));
    }
}
