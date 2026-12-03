package tv.relay.player;

import androidx.media3.common.PlaybackException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSourcesTest {
    private static class TimedError extends PlaybackException {
        TimedError(String message, Throwable cause, int code) { super(message, cause, code, android.os.Bundle.EMPTY, 0); }
    }

    @Test public void showsProviderLabelsButSuppressesUrlsAndParameters() {
        assertEquals("Demo HD", PlaybackSources.label(" Demo HD "));
        assertEquals("", PlaybackSources.label("https://example.test/stream?token=private"));
        assertEquals("", PlaybackSources.label("username=private"));
        assertEquals("", PlaybackSources.label("user:private@example.test"));
    }

    @Test public void networkReasonsNeverEchoExceptionMessages() {
        String sensitive = "https://example.test/private";
        PlaybackException dns = new TimedError(sensitive, new UnknownHostException(sensitive),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED);
        assertEquals("לא ניתן לאתר את השרת (DNS)", PlaybackSources.reason(dns));
        PlaybackException timeout = new TimedError(sensitive, new SocketTimeoutException(sensitive),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT);
        assertEquals("פג הזמן להמתנה לתשובת השרת", PlaybackSources.reason(timeout));
    }
}
