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
                "zhengzhou tianjin ningbo hefei shanghai nanjing suzhou changsha " +
                "hongkong qingdao dalian jinan shenyang fuzhou changchun").split(" ")) {
            assertEquals(id, catalog.get(id).id);
        }
        assertSame(catalog.get("guangzhou"), catalog.get("unknown"));
    }

    private static JSONObject document(int version) throws Exception {
        JSONArray cities = new JSONArray();
        cities.put(new JSONObject().put("id", "guangzhou").put("label", "广州").put("mileageKm", 780)
                .put("sourceUrl", "https://example.com/map").put("mode", "page").put("selector", ".map img"));
        return new JSONObject().put("version", version).put("schema", 2).put("cities", cities);
    }

    private static CityCatalog parse(JSONObject json) throws Exception {
        return CityCatalog.parse(json.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test public void mileageOrderIsDescendingAndStableEvenForAnUnsortedFeed() throws Exception {
        JSONObject doc = document(2);
        JSONArray cities = doc.getJSONArray("cities");
        for (String id : new String[]{"tianjin", "beijing", "zhengzhou"}) {
            cities.put(new JSONObject(cities.getJSONObject(0).toString()).put("id", id)
                    .put("mileageKm", id.equals("beijing") ? 935 : 415));
        }
        CityCatalog sorted = parse(doc);
        assertEquals("beijing", sorted.cities.get(0).id);
        assertEquals("guangzhou", sorted.cities.get(1).id);
        assertEquals("tianjin", sorted.cities.get(2).id);
        assertEquals("zhengzhou", sorted.cities.get(3).id);
        assertEquals(415, sorted.get("tianjin").mileageKm);
        assertSame(sorted.get(City.DEFAULT_ID), sorted.get("unknown"));
    }

    @Test public void invalidOrMissingMileageCannotReplaceWorkingRules() throws Exception {
        for (Object invalid : new Object[]{0, -1, 100001, 42.1, "202", JSONObject.NULL, null}) {
            JSONObject doc = document(2);
            doc.getJSONArray("cities").getJSONObject(0).put("mileageKm", invalid);
            assertThrows(String.valueOf(invalid), JSONException.class, () -> parse(doc));
        }
    }

    @Test public void newDownloadRulesRequireTheRightFieldsAndOfficialFallback() throws Exception {
        JSONObject doc = document(2);
        JSONObject city = doc.getJSONArray("cities").getJSONObject(0);
        city.put("mode", "direct");
        assertThrows(JSONException.class, () -> parse(doc));
        city.put("homeUrl", "https://example.com.invalid/");
        assertThrows(JSONException.class, () -> parse(doc));
        city.put("homeUrl", "https://www.example.com/");
        assertEquals("https://www.example.com/", parse(doc).get("guangzhou").homeUrl());
        city.put("mode", "pdf").remove("selector");
        assertEquals(City.Mode.PDF, parse(doc).get("guangzhou").mode);
        city.put("sourceUrl", "http://example.com/map.pdf");
        assertThrows(JSONException.class, () -> parse(doc));
        city.put("mode", "page").put("selector", "img").put("imageSource", "javascript");
        assertThrows(JSONException.class, () -> parse(doc));
        city.remove("imageSource");
        city.put("mode", "render").put("renderer", "labels");
        assertThrows(JSONException.class, () -> parse(doc));
        city.put("labels", ".station").put("menuText", "行程查询");
        assertThrows(JSONException.class, () -> parse(doc));
        city.put("menuSelector", "nav a");
        assertEquals(".station", new JSONObject(parse(doc).get("guangzhou").scriptConfig).getString("labels"));
    }

    @Test public void secondarySourceUsesItsOwnOriginButCannotChangeTheStoredCity() throws Exception {
        JSONObject doc = document(2);
        JSONObject alternate = new JSONObject().put("provider", "备用站")
                .put("mode", "embedded").put("sourceUrl", "https://example.org/city")
                .put("exportButton", "#download").put("readySelector", "svg text");
        doc.getJSONArray("cities").getJSONObject(0).put("backup", alternate);
        City city = parse(doc).get("guangzhou");
        assertEquals("备用站", city.backupProvider);
        assertEquals(city.mapFileName(), city.backup.mapFileName());
        assertEquals(city.label, city.backup.label);
        assertEquals(city.mileageKm, city.backup.mileageKm);
        assertFalse(MapUrlPolicy.isAutomaticPage(city, city.backup.sourceUrl));
        assertTrue(MapUrlPolicy.isAutomaticPage(city.backup, city.backup.sourceUrl));
        for (String key : new String[]{"id", "label", "mileageKm", "backup", "script"}) {
            alternate.put(key, "unexpected");
            assertThrows(JSONException.class, () -> parse(doc));
            alternate.remove(key);
        }
        alternate.put("sourceUrl", "http://example.org/city");
        assertThrows(JSONException.class, () -> parse(doc));
        alternate.put("sourceUrl", "https://example.org/city").remove("exportButton");
        assertThrows(JSONException.class, () -> parse(doc));
    }

    @Test public void higherVersionCanChangeSourceAndModeAndAddCity() throws Exception {
        CityCatalog initial = parse(document(1));
        JSONObject next = document(2);
        next.getJSONArray("cities").getJSONObject(0).put("selector", "#new img")
                .put("sourceUrl", "https://metro.example.com/new");
        next.getJSONArray("cities").put(new JSONObject().put("id", "other").put("label", "新城").put("mileageKm", 200)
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
        assertThrows(JSONException.class, () -> parse(document(2).put("schema", 1)));
        assertThrows(JSONException.class, () -> parse(document(2).put("version", "2")));
        assertThrows(JSONException.class, () -> parse(document(0)));
        assertThrows(JSONException.class, () -> parse(document(2).put("cities", new JSONArray())));
        assertThrows(JSONException.class, () -> CityCatalog.parse((document(2) + "junk").getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> CityCatalog.read(new ByteArrayInputStream(new byte[CityCatalog.MAX_BYTES + 1])));
    }
}
