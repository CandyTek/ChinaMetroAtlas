package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class MapUrlPolicyTest {
    @Test public void acceptsManualDomainsAndCrossDomainImageHosts() {
        assertTrue(MapUrlPolicy.isAllowed("https://www.bii.com.cn/file/map.jpg"));
        assertTrue(MapUrlPolicy.isAllowed("http://www.nbmetro.com/map.jpg"));
        assertTrue(MapUrlPolicy.isAllowed("https://cdn.example.com/new-map.png"));
        assertTrue(MapUrlPolicy.isPageUrl(City.HANGZHOU.sourceUrl));
        assertTrue(MapUrlPolicy.isPageUrl(City.XIAN.sourceUrl));
    }
    @Test public void rejectsNonWebSchemesAndCredentials() {
        String[] urls = {"javascript:alert(1)", "file:///data/user/0/map.png", "content://private/map",
                "https://user:pass@example.com/map.png", "https:///no-host/map.png", "not a URL", null};
        for (String url : urls) { assertFalse(url, MapUrlPolicy.isAllowed(url)); assertFalse(url, MapUrlPolicy.isPageUrl(url)); }
    }
    @Test public void onlyAutomaticallyScrapesSelectedCityDomain() {
        assertTrue(MapUrlPolicy.isAutomaticPage(City.TIANJIN, "https://www.tjgdjt.com/contents/19/837.html"));
        assertTrue(MapUrlPolicy.isAutomaticPage(City.WUHAN, "https://www.wuhanrt.com/index-subway-line.html"));
        assertFalse(MapUrlPolicy.isAutomaticPage(City.BEIJING, "https://www.tjgdjt.com/contents/19/837.html"));
        assertFalse(MapUrlPolicy.isAutomaticPage(City.GUANGZHOU, "https://cs.gzmtr.com.evil.example/map"));
    }
    @Test public void certificatePromptSupportsEveryHttpsWebsiteAndPort() {
        for (City city : City.values()) {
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
