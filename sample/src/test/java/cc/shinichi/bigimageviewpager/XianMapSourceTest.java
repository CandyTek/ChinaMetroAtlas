package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class XianMapSourceTest {
    private static final String BASE = "https://www.xianrail.com/";
    @Test public void readsConfiguredResponseFields() throws Exception {
        org.json.JSONObject json = new org.json.JSONObject().put("id", "other").put("label", "新城")
                .put("mode", "api").put("sourceUrl", "https://example.com/")
                .put("endpoint", "https://example.com/v2").put("recordsKey", "list")
                .put("contentKey", "text").put("imageKey", "link");
        City city = new City(json);
        org.json.JSONObject response = new org.json.JSONObject().put("list",
                new org.json.JSONArray().put(new org.json.JSONObject().put("text", "<img src='/latest.png'>")));
        assertEquals("https://example.com/latest.png", MetadataSource.parse(city, response));
        assertThrows(java.io.IOException.class, () -> MetadataSource.parse(city, response.put("code", 400)));
    }
    @Test public void prefersCurrentArticleImageOverObsoleteFilePath() {
        assertEquals("https://www.xianrail.com/storage/new-map.jpg",
                MetadataSource.chooseImage(BASE, "<p><img src=\"https://www.xianrail.com/storage/new-map.jpg\"/></p>",
                        "http://www.xianrail.com/xamo/obsolete-map.jpg"));
    }
    @Test public void resolvesRelativeImagesAndEscapedQueryParameters() {
        assertEquals("https://www.xianrail.com/storage/map.png?a=1&b=2",
                MetadataSource.chooseImage(BASE, "<IMG class='map' SRC='/storage/map.png?a=1&amp;b=2'>", ""));
    }
    @Test public void fallsBackOnlyToValidImageAddresses() {
        assertEquals("https://www.xianrail.com/fallback.jpg", MetadataSource.chooseImage(BASE, "", "/fallback.jpg"));
        assertNull(MetadataSource.chooseImage(BASE, "<img src='javascript:alert(1)'>", "file:///private/map"));
        assertNull(MetadataSource.chooseImage(BASE, null, ""));
    }
}
