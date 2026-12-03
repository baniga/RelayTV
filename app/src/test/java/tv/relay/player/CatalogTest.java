package tv.relay.player;

import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;

public class CatalogTest {
    @Test public void importsOnlyDeclaredPlaylists() throws Exception {
        String data="{\"apk_url\":\"https://invalid.test/app.apk\",\"urls\":[{\"name\":\"TV\",\"url\":\"https://demo.test/sub/get.php?username=a%2Bb&password=x%2Fy&output=m3u8\"},{\"url\":\"https://demo.test/channels.m3u\"}]}";
        List<Source> sources=links(data,"");assertEquals(2,sources.size());Source s=sources.get(0);
        assertEquals("https://demo.test/sub",s.base);assertEquals("a+b",s.user);assertEquals("x/y",s.pass);
        assertEquals("m3u8",s.output);assertEquals("TV",s.name);assertFalse(sources.get(1).xc());
        assertEquals(s.url,Source.restore(s.json()).url);
    }
    @Test public void multiChannelAndVod()throws Exception{
        String m="#EXTM3U url-tvg=\"guide.xml.gz\"\n#EXTINF:-1 tvg-id=\"1\" group-title=\"News, Local\" catchup=\"append\" catchup-source=\"?u={utc}&d={duration:60}\",One, Vienna\n#EXTVLCOPT:http-user-agent=Relay Test\nlive/1.ts?token=t\n"
                +"#EXTINF:-1 group-title=\"TV\",City S02E03\nseries/ep.mkv\n#EXTINF:-1 group-title=\"Films\",Film\nmovie/a.mkv\n";
        Source s=new Source();List<Item> items=m3u(new StringReader(m),s,"https://demo.test/sub/list.m3u");
        assertEquals(3,items.size());assertEquals("One, Vienna",items.get(0).name);assertEquals("News, Local",items.get(0).group);
        assertEquals("https://demo.test/sub/guide.xml.gz",s.guide);assertEquals("Relay Test",items.get(0).headers.get("User-Agent"));
        assertTrue(hasArchive(items.get(0)));assertEquals("https://demo.test/sub/live/1.ts?token=t&u=100&d=3",archive(s,items.get(0),new Program("News",100,280,null),900));
        assertEquals(SERIES,items.get(1).kind);assertEquals("City",items.get(1).show);assertEquals("2",items.get(1).season);assertEquals(MOVIES,items.get(2).kind);
    }
    @Test public void authenticatedArchiveUsesServerWallClock()throws Exception{
        Source s=account("https://demo.test/p/","a+b","p/w","Test");Item i=new Item();i.id="42";i.days=2;
        assertEquals("https://demo.test/p/timeshift/a%2Bb/p%2Fw/2/2026-03-04:11-02/42.ts",archive(s,i,new Program("Archive",100,161,"2026-03-04 11:02:05"),500));
        s.zone="GMT+02:00";assertTrue(archive(s,i,new Program("",0,60,null),100).contains("/1970-01-01:02-00/"));
    }
    @Test public void archiveDateTokensAndDefaults()throws Exception{
        String m="#EXTM3U catchup=\"default\" catchup-days=\"2\" catchup-source=\"https://demo.test/{Y}/{m}/{d}/{H}-{M}-{S}?now=${timestamp}&end=${end}\"\n#EXTINF:-1,One\nhttps://demo.test/live\n";
        Item i=m3u(new StringReader(m),new Source(),"").get(0);
        assertEquals(2,i.days);assertEquals("https://demo.test/1970/01/01/00-00-00?now=500&end=200",archive(new Source(),i,new Program("",0,200,null),500));
    }
    @Test public void xmltvTimezoneChannelAndWindow()throws Exception{
        String xml="<tv><programme channel='unused' start='20260305120000 +0100' stop='20260305130000 +0100'><title>Wrong</title></programme><programme channel='one' start='20260305120000 +0100' stop='20260305130000 +0100'><title>Noon</title></programme></tv>";
        long start=Provider.xmlTime("20260305110000 +0000");List<Program> out=new ArrayList<>();
        Provider.xmltv(new ByteArrayInputStream(xml.getBytes("UTF-8")),"one",start-30,start+4500,out);
        assertEquals(1,out.size());assertEquals(start,out.get(0).start);assertEquals(3600,out.get(0).end-start);assertEquals("Noon",out.get(0).title);
    }
    @Test(expected=IOException.class) public void rejectsUnknownSchemes()throws Exception{link("file:///data/example","");}
}
