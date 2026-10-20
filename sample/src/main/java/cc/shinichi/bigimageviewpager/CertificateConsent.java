package cc.shinichi.bigimageviewpager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Consent lasts for one update activity and applies only to the approved HTTPS origin and certificate errors. */
final class CertificateConsent {
    private final Set<Key> accepted = new HashSet<>();

    static Key key(String url, byte[] certificate, int errors) {
        String origin = MapUrlPolicy.certificateOrigin(url);
        if (origin == null || certificate == null || certificate.length == 0) return null;
        return new Key(origin, certificate, errors);
    }

    boolean allows(Key key) { return key != null && accepted.contains(key); }
    void accept(Key key) { if (key != null) accepted.add(key); }
    void clear() { accepted.clear(); }

    static final class Key {
        private final String origin;
        private final byte[] certificate;
        private final int errors;

        private Key(String origin, byte[] certificate, int errors) {
            this.origin = origin;
            this.certificate = certificate.clone();
            this.errors = errors;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return origin.equals(key.origin) && errors == key.errors && Arrays.equals(certificate, key.certificate);
        }

        @Override public int hashCode() {
            return 31 * (31 * origin.hashCode() + errors) + Arrays.hashCode(certificate);
        }
    }
}
