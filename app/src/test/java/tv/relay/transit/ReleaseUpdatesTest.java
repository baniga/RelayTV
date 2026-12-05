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
    @Test public void prefersTheDeviceAbiRegardlessOfAssetOrder()throws Exception{
        for(String pkg:new String[]{ReleaseUpdates.COMMUNITY,ReleaseUpdates.PERSONAL}){
            String name=new ReleaseUpdates(pkg).prefix+"1.14.0";
            JSONObject json=release(name+".apk");JSONArray assets=json.getJSONArray("assets");
            for(String abi:new String[]{"armeabi-v7a","arm64-v8a"}){
                assets.put(new JSONObject(assets.getJSONObject(0).toString()).put("name",name+"-"+abi+".apk").put("id",assets.length()));
            }
            assertEquals(2,new ReleaseUpdates(pkg,"arm64-v8a","armeabi-v7a").select(json,"1.13.0").id);
            assertEquals(1,new ReleaseUpdates(pkg,"armeabi-v7a").select(json,"1.13.0").id);
            assertEquals(12,new ReleaseUpdates(pkg,"x86_64","arm64-v8a").select(json,"1.13.0").id);
            assets.remove(2);
            assertEquals(12,new ReleaseUpdates(pkg,"arm64-v8a").select(json,"1.13.0").id);
        }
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
