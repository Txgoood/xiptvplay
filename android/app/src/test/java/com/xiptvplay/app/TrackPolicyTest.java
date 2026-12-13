package com.xiptvplay.app;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrackPolicyTest {
    @Test public void profileProgressDoesNotCollideOrExposeSource() {
        assertNotEquals(TrackPolicy.progressKey("parent","Aa"),TrackPolicy.progressKey("parent","BB"));
        assertNotEquals(TrackPolicy.progressKey("child","Aa"),TrackPolicy.progressKey("parent","Aa"));
        assertFalse(TrackPolicy.progressKey("parent","stream-url").contains("stream-url"));
    }
    @Test public void languageNamesAndFallback() {
        assertEquals("Türkçe",TrackPolicy.label("tur",null,false,1));
        assertEquals("İngilizce",TrackPolicy.label("eng",null,true,1));
        assertEquals("Ses 2",TrackPolicy.label("und",null,false,2));
        assertEquals("Altyazı 1",TrackPolicy.label(null,null,true,1));
        assertEquals("en-US",TrackPolicy.language("en_US"));
    }
    @Test public void retriesAreBoundedAndSkipAccessErrors() {
        assertTrue(TrackPolicy.retry(503,false,0));
        assertTrue(TrackPolicy.retry(0,true,1));
        assertFalse(TrackPolicy.retry(500,false,2));
        for (int code : new int[]{401,403,404,410,429}) assertFalse(TrackPolicy.retry(code,true,0));
    }
}
