package tv.relay.player;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelViewsTest {
    private Channels.Channel channel(int n) {
        Catalog.Item item = new Catalog.Item();
        item.name = String.format(Locale.ROOT, "Station %02d", n);
        item.url = "https://example.test/" + n;
        Channels.Identity id = new Channels.Identity(item);
        return new Channels.Channel(id, item);
    }

    @Test public void ranksOnlyWatchedChannelsByCountAndBreaksTiesByName() {
        List<Channels.Channel> channels = new ArrayList<>();
        Map<String,Long> counts = new HashMap<>();
        for (int i=0; i<20; i++) {
            Channels.Channel c = channel(i);
            channels.add(c);
            if(i<19) counts.put(ChannelViews.key(c), 1L);
        }
        counts.put(ChannelViews.key(channels.get(17)), 7L);
        Collections.reverse(channels);
        List<Channels.Channel> top = ChannelViews.rank(channels, counts);
        assertEquals(16, top.size());
        assertEquals("Station 17", top.get(0).name());
        assertEquals("Station 00", top.get(1).name());
        assertEquals("Station 14", top.get(15).name());
        assertTrue(ChannelViews.rank(channels, Collections.emptyMap()).isEmpty());
        assertEquals(1, ChannelViews.rank(Arrays.asList(channel(17), channel(17), channel(19)), counts).size());
    }
}
