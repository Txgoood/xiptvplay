package com.xiptvplay.app;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.file.Files;
import java.io.File;

public class DownloadTargetTest {
    @Test public void failedDuplicateCannotEraseEarlierDownload() throws Exception {
        File dir=Files.createTempDirectory("offline").toFile();
        for (String name : new String[]{"video.mp4","video.ts"}) {
            File first=DownloadTarget.reserve(dir,name);
            Files.write(first.toPath(),new byte[]{1,2,3});
            File second=DownloadTarget.reserve(dir,name);
            assertNotEquals(first,second);
            assertTrue(second.delete());
            assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(first.toPath()));
        }
        assertThrows(java.io.IOException.class,()->DownloadTarget.reserve(dir,"../video.ts"));
    }
}
