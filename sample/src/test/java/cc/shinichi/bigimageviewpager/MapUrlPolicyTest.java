package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class MapUrlPolicyTest {
    @Test public void acceptsManualDomainsAndCrossDomainImageHosts() {
        assertTrue(MapUrlPolicy.isAllowed("https://www.bii.com.cn/file/map.jpg"));
        assertTrue(MapUrlPolicy.isAllowed("http://www.nbmetro.com/map.jpg"));
        assertTrue(MapUrlPolicy.isAllowed("https://cdn.example.com/new-map.png"));
        assertTrue(MapUrlPolicy.isPageUrl(CityTest.bundled().get("hangzhou").sourceUrl));
        assertTrue(MapUrlPolicy.isPageUrl(CityTest.bundled().get("xian").sourceUrl));
    }
    @Test public void rejectsNonWebSchemesAndCredentials() {
        String[] urls = {"javascript:alert(1)", "file:///data/user/0/map.png", "content://private/map",
                "https://user:pass@example.com/map.png", "https:///no-host/map.png", "not a URL", null};
        for (String url : urls) { assertFalse(url, MapUrlPolicy.isAllowed(url)); assertFalse(url, MapUrlPolicy.isPageUrl(url)); }
    }
    @Test public void onlyAutomaticallyScrapesSelectedCityDomain() throws Exception {
        City site = new City(new org.json.JSONObject().put("id", "example").put("label", "示例")
                .put("mode", "page").put("sourceUrl", "https://www.metro.example/").put("selector", "img"));
        assertTrue(MapUrlPolicy.isAutomaticPage(site, "https://www.metro.example/contents/19/837.html"));
        assertTrue(MapUrlPolicy.isAutomaticPage(site, "https://map.metro.example/index-subway-line.html"));
        assertFalse(MapUrlPolicy.isAutomaticPage(site, "https://other.example/contents/19/837.html"));
        assertFalse(MapUrlPolicy.isAutomaticPage(site, "https://www.metro.example.evil.example/map"));
    }
    @Test public void certificatePromptSupportsEveryHttpsWebsiteAndPort() {
        for (City city : CityTest.bundled().cities) {
            if (city.sourceUrl.startsWith("https:")) assertTrue(MapUrlPolicy.canAskAboutCertificate(city.sourceUrl));
        }
        assertTrue(MapUrlPolicy.canAskAboutCertificate("https://manual.example/map"));
        assertTrue(MapUrlPolicy.canAskAboutCertificate("https://manual.example:8443/map#/network"));
        assertFalse(MapUrlPolicy.canAskAboutCertificate("http://manual.example/map"));
        assertFalse(MapUrlPolicy.canAskAboutCertificate("https://user:password@manual.example/map"));
        assertFalse(MapUrlPolicy.canAskAboutCertificate("file:///map.png"));
        assertFalse(MapUrlPolicy.canAskAboutCertificate("https://manual.example:65536/map"));
        assertFalse(MapUrlPolicy.canAskAboutCertificate(null));
    }
}
