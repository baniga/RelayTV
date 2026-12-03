package tv.relay.player;
import java.io.StringReader;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;
public class ChannelIndexTest {
    @Test public void searchAndCountryFiltersReferToTheSameConsolidatedChannel()throws Exception{
        String m="#EXTM3U\n#EXTINF:-1 tvg-country=\"DE\" tvg-id=\"a\" tvg-logo=\"/logo.png\" group-title=\"Basics\",Atlas HD\nhttps://unit.test/a.ts\n"
                +"#EXTINF:-1 tvg-country=\"DE\" tvg-id=\"a\" group-title=\"Backup\",Atlas 4K\nhttps://unit.test/b.ts\n"
                +"#EXTINF:-1 tvg-country=\"AT\" group-title=\"Basics\",Atlas HD\nhttps://unit.test/c.ts\n";
        List<Item> feeds=Catalog.m3u(new StringReader(m),new Source(),"https://unit.test/watch.m3u");
        assertEquals("https://unit.test/logo.png",feeds.get(0).logo);
        ChannelIndex index=new ChannelIndex(Channels.build(feeds),Collections.singleton(Channels.anchor(feeds.get(1))));
        assertEquals(2,index.all.size());assertEquals(2,index.markets.size());
        List<Channel> result=index.search(index.all,"Atlas 4K");assertEquals(1,result.size());
        assertEquals(2,result.get(0).feeds.size());assertTrue(index.stars.contains(result.get(0)));
        assertEquals("DE",ChannelIndex.marketKey(result.get(0)));
    }
    @Test public void skipDecoratedHeadingsAndKeepNumberedStations()throws Exception{
        String m="#EXTM3U\n#EXTINF:-1 group-title=\"US| Local\",#### Local ####\nhttps://unit.test/head.ts\n"
                +"#EXTINF:-1 group-title=\"US| Local\",IL: #1 News\nhttps://unit.test/news.ts\n";
        ChannelIndex index=new ChannelIndex(Channels.build(Catalog.m3u(new StringReader(m),new Source(),"")),Collections.emptySet());
        assertEquals(1,index.all.size());assertEquals("US",index.markets.get(0).key);
    }
    @Test public void oldSourcesRestoreAndFavoriteAnchorsPersist()throws Exception{
        assertTrue(Source.restore(new org.json.JSONObject()).favorites.isEmpty());Source s=new Source();s.favorites.add("xc/17");
        assertEquals(s.favorites,Source.restore(s.json()).favorites);
    }
}
