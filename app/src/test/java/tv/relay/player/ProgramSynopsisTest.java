package tv.relay.player;

import java.io.ByteArrayInputStream;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.Program;

public class ProgramSynopsisTest {
    @Test public void liveXmlReadsEpisodeAndDescriptionAcrossTextChunks()throws Exception{
        String xml="<tv><programme channel='test' start='20261201103000 +0000' stop='20261201110000 +0000'>"
            +"<title>Show</title><sub-title>City market</sub-title><desc>Meet the baker &amp; his family.</desc></programme></tv>";
        List<Program> programs=new ArrayList<>();
        Provider.xmltv(new ByteArrayInputStream(xml.getBytes("UTF-8")),"test",0,Long.MAX_VALUE,programs);
        assertEquals(1,programs.size());Program p=programs.get(0);
        assertEquals("City market",p.episode);assertEquals("Meet the baker & his family.",p.summary);
    }
    @Test public void onlyMatchingBroadcastsCanSupplyMissingDetails(){
        TreeMap<Long,Program> guide=new TreeMap<>();Program original=new Program("Show",10,70,"local");original.donor="winner";
        Provider.addProgram(guide,original);
        Program other=new Program("Other",10,70,null);other.summary="Wrong";Provider.addProgram(guide,other);
        assertEquals("",guide.get(10L).summary);
        Program duplicate=new Program("Show",10,70,null);duplicate.summary="Synopsis";duplicate.episode="Episode";
        Provider.addProgram(guide,duplicate);assertEquals("Synopsis",guide.get(10L).summary);
        assertEquals("Episode",guide.get(10L).episode);assertEquals("winner",guide.get(10L).donor);
        assertEquals("",original.summary);
    }
}
