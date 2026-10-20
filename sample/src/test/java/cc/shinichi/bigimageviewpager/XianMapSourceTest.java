package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class XianMapSourceTest {
    @Test public void prefersCurrentArticleImageOverObsoleteFilePath() {
        assertEquals("https://www.xianrail.com/storage/new-map.jpg",
                XianMapSource.chooseImage("<p><img src=\"https://www.xianrail.com/storage/new-map.jpg\"/></p>",
                        "http://www.xianrail.com/xamo/obsolete-map.jpg"));
    }
    @Test public void resolvesRelativeImagesAndEscapedQueryParameters() {
        assertEquals("https://www.xianrail.com/storage/map.png?a=1&b=2",
                XianMapSource.chooseImage("<IMG class='map' SRC='/storage/map.png?a=1&amp;b=2'>", ""));
    }
    @Test public void fallsBackOnlyToValidImageAddresses() {
        assertEquals("https://www.xianrail.com/fallback.jpg", XianMapSource.chooseImage("", "/fallback.jpg"));
        assertNull(XianMapSource.chooseImage("<img src='javascript:alert(1)'>", "file:///private/map"));
        assertNull(XianMapSource.chooseImage(null, ""));
    }
}
