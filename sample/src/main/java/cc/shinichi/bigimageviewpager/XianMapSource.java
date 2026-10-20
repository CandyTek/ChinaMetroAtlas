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

/** Uses the same current-map metadata endpoint as the official Xi'an page. */
final class XianMapSource {
    static final String METADATA_URL = "https://www.xianrail.com/pas-gateway-api/api-web/PacController/findByMapToIn"
            + "?type=NETWORKPLANNING&page=1&limit=1";
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\ssrc\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE);

    private XianMapSource() {}

    static String resolve(String userAgent, MapStorage.Cancellation cancelled) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(METADATA_URL).openConnection();
        try {
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(20_000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", userAgent);
            connection.setRequestProperty("Referer", City.XIAN.sourceUrl);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) throw new IOException("Cannot find current Xi'an map");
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
            JSONObject response = new JSONObject(bytes.toString("UTF-8"));
            JSONArray records = response.optJSONArray("data");
            if (response.optInt("code", -1) != 0 || records == null || records.length() == 0) {
                throw new IOException("Current map not found");
            }
            JSONObject record = records.getJSONObject(0);
            String image = chooseImage(record.optString("content"), record.optString("filePath"));
            if (image == null) throw new IOException("Map image missing");
            return image;
        } finally { connection.disconnect(); }
    }

    static String chooseImage(String content, String legacyFile) {
        // The page's old filePath can point at a defunct HTTP directory. Its article
        // content carries the current HTTPS storage URL, so prefer that image.
        Matcher matcher = IMAGE.matcher(content == null ? "" : content);
        while (matcher.find()) {
            String url = normalize(matcher.group(2));
            if (url != null && url.startsWith("https://")) return url;
        }
        return normalize(legacyFile);
    }

    private static String normalize(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        try {
            String url = new URL(new URL(City.XIAN.sourceUrl), value.trim().replace("&amp;", "&")).toString();
            return MapUrlPolicy.isAllowed(url) ? url : null;
        } catch (Exception error) { return null; }
    }
}
