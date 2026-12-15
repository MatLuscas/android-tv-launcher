package io.github.customhome.launcher.homeassistant;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HomeAssistantTest {
    @Test
    public void tokenStaysOffPlainHttpOutsideTheHomeNetwork() {
        assertTrue(HomeAssistant.safeForToken("https://ha.example.org"));
        assertTrue(HomeAssistant.safeForToken("http://192.168.1.20:8123"));
        assertTrue(HomeAssistant.safeForToken("http://10.0.0.5:8123"));
        assertTrue(HomeAssistant.safeForToken("http://172.16.0.5:8123"));
        assertTrue(HomeAssistant.safeForToken("http://homeassistant.local:8123"));
        assertFalse(HomeAssistant.safeForToken("http://ha.example.org:8123"));
        assertFalse(HomeAssistant.safeForToken("http://8.8.8.8:8123"));
        assertFalse(HomeAssistant.safeForToken("http://172.32.0.5:8123"));
        assertFalse(HomeAssistant.safeForToken("ftp://192.168.1.20"));
        assertFalse(HomeAssistant.safeForToken("not a url"));
    }
}
