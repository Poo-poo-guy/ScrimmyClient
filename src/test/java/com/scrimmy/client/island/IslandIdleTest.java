package com.scrimmy.client.island;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import com.scrimmy.client.module.visual.Island;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IslandIdleTest {
    @Test void defaultsAreVisibleAndWeatherIsEntirelyOffline() throws Exception {
        Island module=new Island();
        assertEquals("Always visible",module.idle.get()); assertEquals("Image",module.logo.get());
        assertFalse(module.logoTint.get()); assertFalse(module.allowWeather.get());
        assertEquals("In-game",module.weatherSource.get()); assertEquals(-1,module.peekKey.get());
        IslandWeather weather=new IslandWeather();
        for(int i=0;i<100;i++) weather.tick(false,"35,33",600,i*1000);
        var pending=IslandWeather.class.getDeclaredField("pending"); pending.setAccessible(true);
        assertNull(pending.get(weather)); assertEquals("n/a",weather.value);
    }
    @Test void validatesWeatherCoordinatesWithoutNetwork() {
        assertArrayEquals(new double[]{35.17,33.36},IslandWeather.coordinates("35.17, 33.36"));
        for(String bad:new String[]{"","city","91,0","0,181","NaN,0","0,Infinity","0,0,0"}) assertNull(IslandWeather.coordinates(bad));
    }
    @Test void persistsWidgetSettingsAndInput() {
        Island a=new Island(),b=new Island();
        a.location.set("35.17, 33.36"); a.peekKey.set(80); a.display.set("Rotate"); a.widgets[7].set(true); a.widgetOrder[7].set(1.0);
        JsonObject json=new JsonObject(); a.settings().forEach(s->SettingCodec.write(json,s)); b.settings().forEach(s->SettingCodec.read(json,s));
        assertEquals(a.location.get(),b.location.get()); assertEquals(80,b.peekKey.get()); assertTrue(b.widgets[7].get());
        assertEquals(1,b.widgetOrder[7].get()); assertEquals("Rotate",b.display.get()); assertTrue(b.weatherRefresh.min()>=10);
        assertEquals("2:03:04",IslandWidgets.elapsed(7384));
    }
    @Test void bundledLogoIsInTextureNamespaceAndPngIsDecodable() throws Exception {
        try(var stream=getClass().getResourceAsStream("/assets/scrimmyclient/textures/gui/scrimmy_logo.png")) {
            assertNotNull(stream); var image=javax.imageio.ImageIO.read(stream); assertNotNull(image); assertTrue(image.getWidth()>0);
        }
    }
}
