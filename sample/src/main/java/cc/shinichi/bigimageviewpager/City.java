package cc.shinichi.bigimageviewpager;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** A validated, immutable snapshot. An update in progress keeps its original rules. */
final class City {
    static final String DEFAULT_ID = "guangzhou";
    enum Mode { PAGE, EMBEDDED, DIRECT, API, RENDER, ARTICLE, MANUAL, PDF }

    final String id, label, sourceUrl, selector, renderer, endpoint;
    final String recordsKey, contentKey, imageKey, hint, imageSource;
    final City backup;
    final String backupProvider;
    final int mileageKm;
    final Mode mode;
    final String scriptConfig;
    private final String home;

    City(JSONObject json) throws JSONException {
        id = required(json, "id", 32);
        label = required(json, "label", 16);
        if (json.has("mileageKm") && (!(json.opt("mileageKm") instanceof Integer)
                || json.getInt("mileageKm") < 1 || json.getInt("mileageKm") > 100_000)) {
            throw new JSONException("Invalid mileage for " + id);
        }
        mileageKm = json.optInt("mileageKm", 0);
        if (!id.matches("[a-z][a-z0-9_]{0,31}")) throw new JSONException("Invalid city ID");
        sourceUrl = required(json, "sourceUrl", 2048);
        home = optional(json, "homeUrl", 2048);
        String modeName = required(json, "mode", 12);
        try {
            mode = Mode.valueOf(modeName.toUpperCase(Locale.ROOT));
            if (!mode.name().toLowerCase(Locale.ROOT).equals(modeName)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException error) {
            throw new JSONException("Unsupported mode for " + id);
        }
        if (!MapUrlPolicy.isSourceUrl(sourceUrl) || (!home.isEmpty() && !MapUrlPolicy.isSourceUrl(home))
                || (mode == Mode.DIRECT && !MapUrlPolicy.isAllowed(sourceUrl))) {
            throw new JSONException("Invalid source for " + id);
        }

        selector = optional(json, "selector", 512);
        renderer = optional(json, "renderer", 16);
        endpoint = optional(json, "endpoint", 2048);
        recordsKey = optional(json, "recordsKey", 64);
        contentKey = optional(json, "contentKey", 64);
        imageKey = optional(json, "imageKey", 64);
        hint = optional(json, "hint", 100);
        imageSource = optional(json, "imageSource", 16);
        if (!imageSource.isEmpty() && !Arrays.asList("first", "network").contains(imageSource)) {
            throw new JSONException("Unsupported image source for " + id);
        }
        switch (mode) {
            case PAGE:
                fields(json, "selector", "section", "heading", "keywords", "link", "imageSource");
                if (selector.isEmpty() && !json.has("link")) throw new JSONException("Missing image or link selector");
                if (json.has("imageSource")) required(json, "selector", 512);
                if (json.has("heading") || json.has("keywords")) {
                    required(json, "section", 512);
                    required(json, "heading", 512);
                    required(json, "keywords", 128);
                }
                break;
            case EMBEDDED:
                fields(json, "frame", "property", "selector", "link", "exportButton", "readySelector");
                if (!json.has("exportButton")) required(json, "frame", 512);
                if (json.has("property")) identifier(json, "property");
                if (selector.isEmpty() && !json.has("property") && !json.has("link") && !json.has("exportButton")) {
                    throw new JSONException("Missing embedded download rule");
                }
                break;
            case ARTICLE:
                fields(json, "selector", "articles", "link", "keywords", "imageSource");
                required(json, "articles", 512);
                required(json, "selector", 512);
                optional(json, "keywords", 128);
                break;
            case RENDER:
                fields(json, "selector", "renderer", "frame", "menuSelector", "menuText", "readySelector", "labels");
                required(json, "selector", 512);
                if (!Arrays.asList("svg", "routes", "dom", "parent", "canvas", "labels").contains(renderer)) {
                    throw new JSONException("Invalid renderer");
                }
                if ("labels".equals(renderer)) required(json, "labels", 512);
                if (json.has("menuSelector") || json.has("menuText")) {
                    required(json, "menuSelector", 512);
                    required(json, "menuText", 40);
                }
                break;
            case API:
                fields(json, "endpoint", "recordsKey", "contentKey", "imageKey", "selector", "renderer");
                if (!renderer.isEmpty() && !"network".equals(renderer)) throw new JSONException("Invalid API renderer");
                if (!MapUrlPolicy.isSourceUrl(endpoint) || !MapUrlPolicy.isAllowed(endpoint)
                        || !endpoint.startsWith("https://")) throw new JSONException("Invalid API endpoint");
                identifier(json, "recordsKey");
                identifier(json, "contentKey");
                identifier(json, "imageKey");
                break;
            case MANUAL:
                fields(json, "selector", "hint");
                break;
            case DIRECT:
                fields(json, "selector");
                if (!selector.isEmpty() && (home.isEmpty() || !MapUrlPolicy.isAutomaticPage(this, home))) {
                    throw new JSONException("Image fallback requires an official home URL");
                }
                break;
            case PDF:
                fields(json);
                if (!sourceUrl.startsWith("https://") || !MapUrlPolicy.isAllowed(sourceUrl)) {
                    throw new JSONException("PDF requires HTTPS");
                }
                break;
        }
        // A backup is a separately validated source for the same city. Never let
        // it change the destination file, the city order or the primary origin.
        if (json.has("backup")) {
            JSONObject alternate = new JSONObject(json.getJSONObject("backup").toString());
            if (alternate.has("backup") || alternate.has("id") || alternate.has("label")
                    || alternate.has("mileageKm") || mode == Mode.MANUAL) {
                throw new JSONException("Invalid backup for " + id);
            }
            backupProvider = required(alternate, "provider", 16);
            alternate.remove("provider");
            alternate.put("id", id).put("label", label);
            if (mileageKm > 0) alternate.put("mileageKm", mileageKm);
            backup = new City(alternate);
            if (!backup.sourceUrl.startsWith("https://")) throw new JSONException("Backup requires HTTPS");
        } else {
            backup = null;
            backupProvider = "";
        }
        // Only declarative fields enter the packaged script. Never execute downloaded code.
        scriptConfig = json.toString();
    }

    private static void fields(JSONObject json, String... extra) throws JSONException {
        List<String> common = Arrays.asList("id", "label", "mileageKm", "sourceUrl", "homeUrl", "mode", "backup");
        List<String> allowed = Arrays.asList(extra);
        for (Iterator<String> it = json.keys(); it.hasNext();) {
            String key = it.next();
            if (common.contains(key)) continue;
            if (!allowed.contains(key)) throw new JSONException("Unexpected rule field " + key);
            required(json, key, "endpoint".equals(key) ? 2048 : 512);
        }
    }

    private static String optional(JSONObject json, String name, int limit) throws JSONException {
        return json.has(name) ? required(json, name, limit) : "";
    }

    private static String required(JSONObject json, String name, int limit) throws JSONException {
        Object value = json.opt(name);
        if (!(value instanceof String)) throw new JSONException("Missing string " + name);
        String text = (String) value;
        if (text.trim().isEmpty() || text.length() > limit || text.matches("(?s).*[\\p{Cntrl}\\u2028\\u2029].*")) {
            throw new JSONException("Invalid " + name);
        }
        return text;
    }

    private static void identifier(JSONObject json, String key) throws JSONException {
        String value = required(json, key, 64);
        if (!value.matches("[a-zA-Z][a-zA-Z0-9_]*") || value.equals("constructor") || value.equals("prototype")) {
            throw new JSONException("Invalid field name");
        }
    }

    String mapFileName() { return id + ".img"; }

    String homeUrl() {
        if (!home.isEmpty()) return home;
        URI uri = URI.create(sourceUrl);
        return uri.getScheme() + "://" + uri.getAuthority() + "/";
    }
}
