package cc.shinichi.bigimageviewpager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class CityTest {
    static CityCatalog bundled() {
        try {
            return CityCatalog.parse(Files.readAllBytes(Paths.get("src/main/assets", CityCatalog.FILE)));
        } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test public void eachCityHasSeparateStableStorageAndValidSource() {
        CityCatalog catalog = bundled();
        Set<String> names = new HashSet<>();
        for (City city : catalog.cities) {
            assertTrue(city.id, names.add(city.mapFileName()));
            assertTrue(city.label, MapUrlPolicy.isPageUrl(city.sourceUrl));
            assertSame(city, catalog.get(city.id));
        }
        for (String id : ("guangzhou shenzhen beijing chengdu chongqing wuhan hangzhou xian " +
                "zhengzhou tianjin ningbo hefei shanghai nanjing suzhou changsha").split(" ")) {
            assertEquals(id, catalog.get(id).id);
        }
        assertSame(catalog.get("guangzhou"), catalog.get("unknown"));
    }

    private static JSONObject document(int version) throws Exception {
        JSONArray cities = new JSONArray();
        cities.put(new JSONObject().put("id", "guangzhou").put("label", "广州")
                .put("sourceUrl", "https://example.com/map").put("mode", "page").put("selector", ".map img"));
        return new JSONObject().put("version", version).put("schema", 1).put("cities", cities);
    }

    private static CityCatalog parse(JSONObject json) throws Exception {
        return CityCatalog.parse(json.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test public void higherVersionCanChangeSourceAndModeAndAddCity() throws Exception {
        CityCatalog initial = parse(document(1));
        JSONObject next = document(2);
        next.getJSONArray("cities").getJSONObject(0).put("selector", "#new img")
                .put("sourceUrl", "https://metro.example.com/new");
        next.getJSONArray("cities").put(new JSONObject().put("id", "other").put("label", "新城")
                .put("sourceUrl", "https://example.com/map.jpg").put("mode", "direct"));
        CityCatalog updated = parse(next);
        assertTrue(updated.canReplace(initial));
        assertFalse(updated.canReplace(updated));
        assertFalse(initial.canReplace(updated));
        assertFalse(parse(document(3)).canReplace(updated));
        assertEquals("#new img", updated.get("guangzhou").selector);
        assertEquals(City.Mode.DIRECT, updated.get("other").mode);
        assertEquals(".map img", initial.get("guangzhou").selector);
    }

    @Test public void rejectsBrokenOrExecutableRules() throws Exception {
        for (String[] entry : new String[][]{{"id", "../escape"}, {"id", ""}, {"mode", "script"},
                {"selector", ""}, {"mode", "PAGE"}, {"sourceUrl", "javascript:alert(1)"}, {"sourceUrl", "http://127.0.0.1"},
                {"sourceUrl", "file:///data/file"}, {"sourceUrl", "https://user:pass@test.example"},
                {"mode", "render"}, {"mode", "api"}, {"mode", "article"}, {"javascript", "run()"}}) {
            JSONObject doc = document(2);
            doc.getJSONArray("cities").getJSONObject(0).put(entry[0], entry[1]);
            assertThrows(entry[0], JSONException.class, () -> parse(doc));
        }
        JSONObject duplicate = document(2);
        JSONArray array = duplicate.getJSONArray("cities");
        array.put(array.get(0));
        assertThrows(JSONException.class, () -> parse(duplicate));
        assertThrows(JSONException.class, () -> parse(document(2).put("schema", 2)));
        assertThrows(JSONException.class, () -> parse(document(2).put("version", "2")));
        assertThrows(JSONException.class, () -> parse(document(0)));
        assertThrows(JSONException.class, () -> parse(document(2).put("cities", new JSONArray())));
        assertThrows(JSONException.class, () -> CityCatalog.parse((document(2) + "junk").getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> CityCatalog.read(new ByteArrayInputStream(new byte[CityCatalog.MAX_BYTES + 1])));
    }
}
