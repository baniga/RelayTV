package tv.relay.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSourcesTest {
    @Test public void showsProviderLabelsButSuppressesUrlsAndParameters() {
        assertEquals("Demo HD", PlaybackSources.label(" Demo HD "));
        assertEquals("", PlaybackSources.label("https://example.test/stream?token=private"));
        assertEquals("", PlaybackSources.label("username=private"));
        assertEquals("", PlaybackSources.label("user:private@example.test"));
    }

}
