package cc.shinichi.bigimageviewpager;

import org.junit.Test;
import static org.junit.Assert.*;

public class CertificateConsentTest {
    private static final byte[] CERTIFICATE = {1, 2, 3};

    @Test public void requiresExplicitApprovalAndNormalizesTheSameOrigin() {
        CertificateConsent consent = new CertificateConsent();
        CertificateConsent.Key first = CertificateConsent.key("https://manual.example/map", CERTIFICATE, 8);
        assertFalse(consent.allows(first));
        consent.accept(first);
        assertTrue(consent.allows(CertificateConsent.key("https://MANUAL.EXAMPLE:443/images/map.png", CERTIFICATE, 8)));
    }

    @Test public void approvalDoesNotExtendToOtherHostsPortsCertificatesOrErrors() {
        CertificateConsent consent = new CertificateConsent();
        consent.accept(CertificateConsent.key("https://one.example/map", CERTIFICATE, 8));
        assertFalse(consent.allows(CertificateConsent.key("https://two.example/map", CERTIFICATE, 8)));
        assertFalse(consent.allows(CertificateConsent.key("https://sub.one.example/map", CERTIFICATE, 8)));
        assertFalse(consent.allows(CertificateConsent.key("https://one.example:8443/map", CERTIFICATE, 8)));
        assertFalse(consent.allows(CertificateConsent.key("https://one.example/map", new byte[]{4, 5, 6}, 8)));
        assertFalse(consent.allows(CertificateConsent.key("https://one.example/map", CERTIFICATE, 9)));
    }

    @Test public void independentApprovalsAreForgottenWhenTheUpdatePageCloses() {
        CertificateConsent consent = new CertificateConsent();
        CertificateConsent.Key one = CertificateConsent.key("https://one.example/map", CERTIFICATE, 8);
        CertificateConsent.Key two = CertificateConsent.key("https://two.example/map", CERTIFICATE, 8);
        consent.accept(one);
        consent.accept(two);
        assertTrue(consent.allows(one));
        assertTrue(consent.allows(two));
        consent.clear();
        assertFalse(consent.allows(one));
        assertFalse(consent.allows(two));
        assertFalse(new CertificateConsent().allows(one));
    }

    @Test public void missingCertificateRequiresAPromptEveryTime() {
        CertificateConsent consent = new CertificateConsent();
        assertNull(CertificateConsent.key("https://one.example/map", null, 8));
        assertNull(CertificateConsent.key("https://one.example/map", new byte[0], 8));
        assertNull(CertificateConsent.key("http://one.example/map", CERTIFICATE, 8));
        consent.accept(null);
        assertFalse(consent.allows(null));
    }

    @Test public void snapshotsCertificateBytes() {
        byte[] supplied = CERTIFICATE.clone();
        CertificateConsent consent = new CertificateConsent();
        consent.accept(CertificateConsent.key("https://one.example/map", supplied, 8));
        supplied[0] = 99;
        assertTrue(consent.allows(CertificateConsent.key("https://one.example/map", CERTIFICATE, 8)));
        assertFalse(consent.allows(CertificateConsent.key("https://one.example/map", supplied, 8)));
    }
}
