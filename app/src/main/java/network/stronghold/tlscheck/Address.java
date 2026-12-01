package network.stronghold.tlscheck;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * A host and port to test, parsed from what the user typed: {@code host},
 * {@code host:port}, or an {@code https://} URL (any path is ignored, since
 * only the TLS handshake is tested). Plain Java, testable on the JVM.
 */
final class Address {
    final String host;
    final int port;

    private Address(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /** Parses an address, throwing IllegalArgumentException with a user-facing message. */
    static Address parse(String text) {
        String s = text == null ? "" : text.trim();
        if (s.isEmpty()) throw new IllegalArgumentException("Enter an address");
        if (!s.contains("://")) s = "https://" + s;
        URI uri;
        try {
            uri = new URI(s);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Not a valid address: " + e.getReason());
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("Only https:// addresses are supported");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("No valid host name in this address");
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1); // IPv6 literal
        }
        int port = uri.getPort() == -1 ? 443 : uri.getPort();
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port out of range");
        return new Address(host, port);
    }

    @Override public String toString() {
        return (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
    }
}
