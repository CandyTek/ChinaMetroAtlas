package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.Assert.*;

public class CityTest {
    @Test public void eachCityHasSeparateStableStorageAndValidSource() {
        Set<String> names = new HashSet<>();
        assertEquals(16, City.values().length);
        for (City city : City.values()) {
            assertTrue(city.id, names.add(city.mapFileName()));
            assertTrue(city.id.matches("[a-z]+"));
            assertTrue(city.label, MapUrlPolicy.isPageUrl(city.sourceUrl));
            assertSame(city, City.fromId(city.id));
        }
        assertSame(City.GUANGZHOU, City.fromId("unknown"));
    }
    @Test public void preservesSpecialUpdateStrategies() {
        assertEquals("svg.subway-content", City.HANGZHOU.selector);
        assertEquals("div#station-ele", City.ZHENGZHOU.selector);
        assertEquals("div.mian.por", City.NINGBO.selector);
        assertEquals(City.Mode.MANUAL, City.HEFEI.mode);
        assertEquals(City.Mode.ARTICLE, City.TIANJIN.mode);
        assertEquals(City.Mode.API, City.XIAN.mode);
        for (City city : new City[]{City.SHANGHAI, City.NANJING, City.SUZHOU, City.CHANGSHA}) {
            assertEquals(City.Mode.DIRECT, city.mode);
            assertTrue(MapUrlPolicy.isAllowed(city.sourceUrl));
        }
    }
}
