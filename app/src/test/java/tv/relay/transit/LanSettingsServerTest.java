package tv.relay.transit;

import java.net.InetAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public class LanSettingsServerTest {
    @Test public void restrictsPairingToPrivateOnLinkAddresses() throws Exception {
        InetAddress tv=InetAddress.getByName("192.168.10.5");
        assertTrue(LanSettingsServer.sameSubnet(tv,InetAddress.getByName("192.168.10.31"),27));
        assertFalse(LanSettingsServer.sameSubnet(tv,InetAddress.getByName("192.168.10.32"),27));
        InetAddress ula=InetAddress.getByName("fd12:3456:0:0:0:0:0:5");
        assertEquals("[fd12:3456::5]",LanSettingsServer.urlHost(ula));
        assertTrue(LanSettingsServer.sameSubnet(ula,InetAddress.getByName("fd12:3456::20"),64));
        assertFalse(LanSettingsServer.sameSubnet(ula,InetAddress.getByName("fd12:3456:0:1::20"),64));
        assertFalse(LanSettingsServer.usable(InetAddress.getByName("2001:db8::1"),64));
        assertFalse(LanSettingsServer.usable(InetAddress.getByName("8.8.8.8"),24));
    }
}
