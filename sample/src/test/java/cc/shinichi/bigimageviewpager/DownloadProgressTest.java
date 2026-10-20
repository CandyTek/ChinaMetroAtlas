package cc.shinichi.bigimageviewpager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DownloadProgressTest {
    @Test
    public void usesServerSizeWhenAvailable() {
        long size = DownloadProgress.parseContentLength(" 10485760 ");
        assertEquals(10L * 1024 * 1024, DownloadProgress.expectedBytes(size));
        assertEquals(50, DownloadProgress.percent(5L * 1024 * 1024, size));
    }

    @Test
    public void usesFiveMegabytesForMissingOrInvalidSizes() {
        String[] headers = {null, "", "invalid", "-1", "0", "999999999999999999999999"};
        for (String header : headers) {
            long expected = DownloadProgress.expectedBytes(DownloadProgress.parseContentLength(header));
            assertEquals(5L * 1024 * 1024, expected);
            assertEquals(50, DownloadProgress.percent(2560L * 1024, expected));
        }
    }

    @Test
    public void doesNotMarkOversizedOrUnvalidatedDownloadsComplete() {
        assertEquals(0, DownloadProgress.percent(0, -1));
        assertEquals(99, DownloadProgress.percent(5L * 1024 * 1024, -1));
        assertEquals(99, DownloadProgress.percent(20L * 1024 * 1024, -1));
        assertEquals(99, DownloadProgress.percent(1000, 1000));
    }
}
