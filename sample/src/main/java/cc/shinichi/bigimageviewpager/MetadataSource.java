package cc.shinichi.bigimageviewpager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetch the current article directly without loading the site's application. */
final class MetadataSource {
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\ssrc\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE);

    private MetadataSource() {}

    static JSONObject fetch(City city, String userAgent, MapStorage.Cancellation cancelled) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(city.endpoint).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(20_000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", userAgent);
            connection.setRequestProperty("Referer", city.sourceUrl);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) throw new IOException("Cannot find current map");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (cancelled.isCancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (bytes.size() + count > 1024 * 1024) throw new IOException("Map metadata too large");
                    bytes.write(buffer, 0, count);
                }
            }
            return new JSONObject(bytes.toString("UTF-8"));
        } finally { connection.disconnect(); }
    }

    static String parse(City city, JSONObject response) throws Exception {
        JSONArray records = response.optJSONArray(city.recordsKey);
        int code = response.optInt("code", 0);
        if (code != 0 && code != 200) throw new IOException("Current map not found");
        if (records != null && records.length() > 0) {
            JSONObject record = records.getJSONObject(0);
            String image = chooseImage(city.sourceUrl, record.optString(city.contentKey, ""),
                    record.isNull(city.imageKey) ? null : record.optString(city.imageKey));
            if (image != null) return image;
        }
        if ("network".equals(city.renderer) && response.optJSONArray("lines") != null) {
            JSONObject meta = response.optJSONObject("meta");
            JSONObject image = meta == null ? null : meta.optJSONObject("image");
            String url = image == null ? null : normalize(city.sourceUrl, image.optString("url", ""));
            return url != null && url.startsWith("https://") ? url : null;
        }
        throw new IOException("Map image missing");
    }

    static String chooseImage(String baseUrl, String content, String legacyFile) {
        // The page's old filePath can point at a defunct HTTP directory. Its article
        // content carries the current HTTPS storage URL, so prefer that image.
        Matcher matcher = IMAGE.matcher(content == null ? "" : content);
        while (matcher.find()) {
            String url = normalize(baseUrl, matcher.group(2));
            if (url != null && url.startsWith("https://")) return url;
        }
        return normalize(baseUrl, legacyFile);
    }

    private static String normalize(String baseUrl, String value) {
        if (value == null || value.trim().isEmpty()) return null;
        try {
            String url = new URL(new URL(baseUrl), value.trim().replace("&amp;", "&")).toString();
            return MapUrlPolicy.isAllowed(url) ? url : null;
        } catch (Exception error) { return null; }
    }
}
