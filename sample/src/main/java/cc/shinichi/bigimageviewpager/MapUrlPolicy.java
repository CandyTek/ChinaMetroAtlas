package cc.shinichi.bigimageviewpager;

import java.net.URI;

/** Manual browsing and CDN downloads support HTTP(S), never local files or script URLs. */
final class MapUrlPolicy {

    private MapUrlPolicy() {}

    static boolean isAllowed(String url) {
        try {
            URI uri = new URI(url);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && !uri.getHost().isEmpty()
                    && (uri.getPort() == -1 || (uri.getPort() > 0 && uri.getPort() <= 65535))
                    && uri.getRawUserInfo() == null
                    && uri.getFragment() == null;
        } catch (Exception error) {
            return false;
        }
    }

    static boolean isPageUrl(String url) {
        if (url == null) return false;
        int hash = url.indexOf('#');
        if (!isAllowed(hash < 0 ? url : url.substring(0, hash))) return false;
        try { return new URI(url).getHost() != null; }
        catch (Exception error) { return false; }
    }

    // Remote strategy entries name web sites, never device-local hosts or IP literals.
    static boolean isSourceUrl(String url) {
        if (!isPageUrl(url)) return false;
        String host = URI.create(url).getHost().toLowerCase(java.util.Locale.ROOT);
        return host.matches("[a-z0-9.-]+\\.[a-z]{2,63}") && !host.endsWith(".localhost")
                && !host.endsWith(".local") && !host.endsWith(".internal");
    }

    static boolean isAutomaticPage(City city, String url) {
        if (!isPageUrl(url)) return false;
        String host = URI.create(url).getHost().toLowerCase(java.util.Locale.ROOT);
        String official = URI.create(city.sourceUrl).getHost().toLowerCase(java.util.Locale.ROOT);
        if (official.startsWith("www.")) official = official.substring(4);
        return host.equals(official) || host.endsWith("." + official);
    }

    static boolean canAskAboutCertificate(String url) {
        return certificateOrigin(url) != null;
    }

    static String certificateOrigin(String url) {
        if (!isPageUrl(url)) return null;
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
        return uri.getHost().toLowerCase(java.util.Locale.ROOT) + ":" + (uri.getPort() == -1 ? 443 : uri.getPort());
    }
}
