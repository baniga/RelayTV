package tv.relay.player;

import java.io.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.anchor;

public class CatalogueStoreTest {
    @Test public void accountAndPlaylistPartitionTheIndexWhilePreferencesDoNot(){
        File root=new File("private-files");
        Source a=new Source();a.base="https://example.test";a.user="one";a.pass="secret";
        CatalogueStore original=new CatalogueStore(root,a);
        a.name="new name";a.zone="Europe/Vienna";a.browseMarket="AT";a.favorites.add("xc/20");
        assertEquals(original.file,new CatalogueStore(root,a).file);
        a.pass="changed";assertNotEquals(original.file,new CatalogueStore(root,a).file);
        a.pass="secret";a.local="other.m3u";assertNotEquals(original.file,new CatalogueStore(root,a).file);
        assertFalse(original.dir.toString().contains("secret"));
    }
    @Test public void materializedFeedKeepsPlaybackHeadersGuideReplayAndFavoriteIdentity()throws Exception{
        char[] chars=new char[75000];Arrays.fill(chars,'x');
        Item feed=new Item();feed.name="תחנה";feed.url="https://example.test/channel";
        feed.tvg="guide.id";feed.mode="append";feed.template="?start={utc}";feed.days=7;
        feed.headers.put("Referer",new String(chars));feed.guideName="Station";feed.shift="1";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){CatalogueStore.item(out,feed);}
        Item copy=CatalogueStore.item(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(feed.name,copy.name);assertEquals(feed.url,copy.url);assertEquals(feed.headers,copy.headers);
        assertEquals(feed.tvg,copy.tvg);assertEquals(feed.guideName,copy.guideName);assertEquals(feed.shift,copy.shift);
        assertEquals(feed.template,copy.template);assertEquals(feed.mode,copy.mode);assertEquals(7,copy.days);
        assertEquals(anchor(feed),copy.anchorKey);copy.url+="/other";assertNotEquals(anchor(feed),anchor(copy));
    }
}
