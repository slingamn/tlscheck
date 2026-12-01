package network.stronghold.tlscheck;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Locale;

/**
 * Identifiers for a certificate, as uppercase hex without separators (easy to
 * paste into search tools such as crt.sh). Plain Java, testable on the JVM.
 */
final class CertIds {
    private CertIds() { }

    /** The serial number, padded to whole bytes. */
    static String serial(X509Certificate c) {
        BigInteger serial = c.getSerialNumber();
        String hex = serial.signum() < 0 ? hex(serial.toByteArray()) : serial.toString(16);
        if (hex.length() % 2 != 0) hex = "0" + hex;
        return hex.toUpperCase(Locale.ROOT);
    }

    /** SHA-256 of the whole certificate (DER): the usual certificate fingerprint. */
    static String sha256(X509Certificate c) throws CertificateEncodingException {
        return sha256Hex(c.getEncoded());
    }

    /**
     * SHA-256 of the SubjectPublicKeyInfo (DER), i.e. a hash of the public key.
     * This is the kind of hash Android's certificate blocklist and public-key
     * pins use, so it identifies which certificate a blocklist matched.
     */
    static String spkiSha256(X509Certificate c) {
        return sha256Hex(c.getPublicKey().getEncoded());
    }

    private static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 is always available
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.ROOT, "%02X", b));
        return sb.toString();
    }
}
