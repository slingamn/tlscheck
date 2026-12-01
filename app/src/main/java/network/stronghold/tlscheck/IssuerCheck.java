package network.stronghold.tlscheck;

import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.security.auth.x500.X500Principal;

/**
 * Works out where each certificate in a chain was issued from: another
 * certificate in the chain, a system CA, itself, or nowhere known. A name
 * match is only reported as the issuer when that certificate's public key
 * verifies the signature.
 *
 * <p>This is the app's own analysis, for information. Android's trust verdict
 * (including its blocklist) is separate: a blocklisted intermediate can still
 * have a verified system CA as its issuer here. Plain Java, testable on the
 * JVM.
 */
final class IssuerCheck {
    /** System CA certificates by subject name (canonical X500Principal comparison). */
    private final Map<X500Principal, List<X509Certificate>> systemCas = new HashMap<>();
    private int count;

    void addSystemCa(X509Certificate ca) {
        systemCas.computeIfAbsent(ca.getSubjectX500Principal(), k -> new ArrayList<>()).add(ca);
        count++;
    }

    /** Number of system CA certificates added. */
    int size() {
        return count;
    }

    /**
     * One line describing the issuer of chain[i], e.g. "certificate [1] in
     * this chain (signature verified)". Null entries in the chain are skipped.
     */
    String describe(X509Certificate[] chain, int i) {
        X509Certificate c = chain[i];
        X500Principal issuer = c.getIssuerX500Principal();

        if (issuer.equals(c.getSubjectX500Principal()) && signedBy(c, c.getPublicKey())) {
            return isSystemCa(c)
                    ? "self-signed; this certificate is in the system CA store"
                    : "self-signed; not in the system CA store";
        }

        // Another certificate in the chain (normally the next one).
        Integer nameOnlyInChain = null;
        for (int j = 0; j < chain.length; j++) {
            if (j == i || chain[j] == null
                    || !chain[j].getSubjectX500Principal().equals(issuer)) {
                continue;
            }
            if (signedBy(c, chain[j].getPublicKey())) {
                return "certificate [" + j + "] in this chain (signature verified)";
            }
            if (nameOnlyInChain == null) nameOnlyInChain = j;
        }

        // A system CA.
        List<X509Certificate> candidates =
                systemCas.getOrDefault(issuer, Collections.emptyList());
        for (X509Certificate ca : candidates) {
            if (signedBy(c, ca.getPublicKey())) {
                return "system CA \"" + issuer.getName() + "\" (signature verified)";
            }
        }

        if (!candidates.isEmpty()) {
            return "issuer name matches system CA \"" + issuer.getName()
                    + "\", but its key didn't sign this certificate";
        }
        if (nameOnlyInChain != null) {
            return "issuer name matches certificate [" + nameOnlyInChain
                    + "] in this chain, but its key didn't sign this certificate";
        }
        return "not found (no certificate in this chain or the system CA store signed this)";
    }

    private boolean isSystemCa(X509Certificate c) {
        try {
            byte[] encoded = c.getEncoded();
            for (X509Certificate ca : systemCas.getOrDefault(
                    c.getSubjectX500Principal(), Collections.emptyList())) {
                if (Arrays.equals(encoded, ca.getEncoded())) return true;
            }
        } catch (Exception ignored) {
            // treat as not found
        }
        return false;
    }

    private static boolean signedBy(X509Certificate c, PublicKey key) {
        try {
            c.verify(key);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
