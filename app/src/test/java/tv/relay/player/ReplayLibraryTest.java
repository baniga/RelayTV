package tv.relay.player;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

public class ReplayLibraryTest {
    private List<Channel> channels()throws Exception{
        String m="#EXTM3U\n#EXTINF:-1 catchup=\"shift\" catchup-days=\"2\" group-title=\"local\",Atlas HD\nhttps://unit.test/a.ts\n"
                +"#EXTINF:-1 tvg-id=\"guide1\" group-title=\"copy\",Atlas FHD\nhttps://unit.test/b.ts\n"
                +"#EXTINF:-1 catchup=\"shift\" catchup-days=\"1\",Boreal\nhttps://unit.test/c.ts\n";
        return Channels.build(m3u(new StringReader(m),new Source(),""));
    }
    private String item(String id,String start,String end,String name){
        return "<programme channel='"+id+"' start='202612"+start+" +0000' stop='202612"+end+" +0000'>"
                +"<title>"+name+"</title><sub-title>Episode One</sub-title><desc>Story</desc><icon src='/art.jpg'/></programme>";
    }
    @Test public void singleXmlPassMergesDonorGroupsRepeatedShowsAndObservesRetention()throws Exception{
        List<Channel> channels=channels();assertEquals(2,channels.size());Channel atlas=channels.get(0),boreal=channels.get(1);
        String xml="<tv><channel id='bs'><display-name>Boreal</display-name></channel>"
                +item("guide1","02100000","02110000","Bulletin")+item("guide1","01100000","01110000","Bulletin")
                +item("guide1","02100000","02110000","Duplicate")+item("guide1","02140000","02150000","Future")
                +item("bs","01100000","01110000","Expired")+item("bs","02100000","02110000","Bulletin")+"</tv>";
        long now=Provider.xmlTime("20261202130000 +0000");Map<Channel,TreeMap<Long,Program>> mapped=new IdentityHashMap<>();
        for(Channel c:channels)mapped.put(c,new TreeMap<>());
        new ArchiveXml(channels,mapped,now,"https://unit.test/guide.xml").read(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        assertEquals(2,mapped.get(atlas).size());assertEquals(1,mapped.get(boreal).size());
        Map<Channel,List<Program>> listings=new IdentityHashMap<>();for(Channel c:channels)listings.put(c,new ArrayList<>(mapped.get(c).values()));
        List<ReplayLibrary.Series> groups=ReplayLibrary.browse(listings,"atlas episode",0,now,now);
        assertEquals(1,groups.size());assertEquals(2,groups.get(0).broadcasts.size());Program latest=groups.get(0).newest();
        assertEquals("Story",latest.summary);assertEquals("https://unit.test/art.jpg",latest.art);assertEquals("Episode One",latest.episode);
        assertEquals(2,ReplayLibrary.browse(listings,"",0,now,now).size());
    }
    @Test public void directSeekClampsToArchiveAndLiveAndAccelerates(){
        long now=1000000,first=now-86400;
        assertEquals(now-30,ReplayTime.target(now,-1,0,1,now));
        assertEquals(now-300,ReplayTime.target(now,-1,3,1,now));
        assertEquals(now-900,ReplayTime.target(now,-1,10,1,now));
        assertEquals(first,ReplayTime.target(first+5,-1,10,1,now));
        assertTrue(ReplayTime.liveEdge(ReplayTime.target(now-20,1,0,1,now),now));
        assertEquals(now,ReplayTime.windowEnd(now-60,now));assertEquals(first+7200,ReplayTime.windowEnd(first,now));
    }
}
