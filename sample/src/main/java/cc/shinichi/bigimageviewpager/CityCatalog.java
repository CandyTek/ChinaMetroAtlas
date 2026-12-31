package cc.shinichi.bigimageviewpager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CityCatalog {
    // Version 1.6 rejects unknown modes and fields. Keep its remote feed intact.
    static final String FILE = "map-strategies-v2.json";
    static final int MAX_BYTES = 128 * 1024;
    final int version;
    final List<City> cities;
    private final Map<String, City> byId;

    private CityCatalog(int version, Map<String, City> index) {
        this.version = version;
        byId = index;
        List<City> ordered = new ArrayList<>(index.values());
        // Stable sort keeps the published order for cities with equal mileage.
        Collections.sort(ordered, (a, b) -> Integer.compare(b.mileageKm, a.mileageKm));
        cities = Collections.unmodifiableList(ordered);
    }

    City get(String id) {
        City city = byId.get(id);
        return city != null ? city : byId.get(City.DEFAULT_ID);
    }

    boolean canReplace(CityCatalog current) {
        return version > current.version && byId.keySet().containsAll(current.byId.keySet());
    }

    static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = input.read(buffer)) != -1) {
            if (bytes.size() + n > MAX_BYTES) throw new IOException("Strategy file too large");
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }

    static CityCatalog parse(byte[] bytes) throws JSONException {
        if (bytes.length > MAX_BYTES) throw new JSONException("Strategy file too large");
        JSONTokener input = new JSONTokener(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        Object root = input.nextValue();
        if (!(root instanceof JSONObject) || input.nextClean() != 0) throw new JSONException("Invalid strategy file");
        JSONObject doc = (JSONObject) root;
        if (doc.length() != 3 || !Integer.valueOf(2).equals(doc.opt("schema"))
                || !(doc.opt("version") instanceof Integer) || doc.getInt("version") <= 0) {
            throw new JSONException("Unsupported strategy version");
        }
        JSONArray list = doc.getJSONArray("cities");
        if (list.length() > 100) throw new JSONException("Too many cities");
        Map<String, City> index = new LinkedHashMap<>();
        for (int i = 0; i < list.length(); i++) {
            City city = new City(list.getJSONObject(i));
            if (city.mileageKm == 0) throw new JSONException("Missing mileage for " + city.id);
            if (index.put(city.id, city) != null) throw new JSONException("Duplicate city " + city.id);
        }
        if (!index.containsKey(City.DEFAULT_ID)) throw new JSONException("Missing default city");
        return new CityCatalog(doc.getInt("version"), index);
    }
}
