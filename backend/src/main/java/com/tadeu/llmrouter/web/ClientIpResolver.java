package com.tadeu.llmrouter.web;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Resolves the real client IP behind a reverse proxy. {@code X-Forwarded-For} is honoured only when the direct peer is
 * in {@code llm.router.trusted-proxies}; the chain is then walked right to left, skipping trusted proxies, so entries
 * a client forges on the left never win. Behind an untrusted proxy (or with an over-broad trust list) the header is
 * spoofable like {@code X-Client-Id}.
 */
@Component
public class ClientIpResolver {

    private static final Pattern IP_LITERAL = Pattern.compile("[0-9A-Fa-f:.]+");

    private final List<Cidr> trusted;

    @Autowired
    public ClientIpResolver(LlmRouterProperties props) {
        this(props.trustedProxies());
    }

    ClientIpResolver(List<String> trustedProxies) {
        this.trusted = trustedProxies == null ? List.of() : trustedProxies.stream().map(Cidr::parse).toList();
    }

    public String resolve(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String header = request.getHeader("X-Forwarded-For");
        InetAddress peer = parse(remote);
        if (header == null || header.isBlank() || peer == null || !isTrusted(peer)) {
            return remote;
        }
        String[] hops = header.split(",");
        InetAddress candidate = null;
        for (int i = hops.length - 1; i >= 0; i--) {
            candidate = parse(hops[i].strip());
            if (candidate == null) {
                return remote; // garbage in the chain: do not guess
            }
            if (!isTrusted(candidate)) {
                break;
            }
        }
        return candidate.getHostAddress();
    }

    private boolean isTrusted(InetAddress address) {
        return trusted.stream().anyMatch(c -> c.contains(address));
    }

    /** Literal-only parsing: never triggers a DNS lookup. */
    private static InetAddress parse(String value) {
        if (value == null || !IP_LITERAL.matcher(value).matches() || !(value.contains(".") || value.contains(":"))) {
            return null;
        }
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private record Cidr(byte[] network, int prefixBits) {

        static Cidr parse(String spec) {
            String[] parts = spec.strip().split("/", 2);
            InetAddress address = ClientIpResolver.parse(parts[0]);
            if (address == null) {
                throw new IllegalArgumentException("Invalid trusted proxy address: " + spec);
            }
            byte[] bytes = address.getAddress();
            int bits = bytes.length * 8;
            if (parts.length == 2) {
                try {
                    bits = Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid trusted proxy prefix: " + spec, e);
                }
                if (bits < 0 || bits > bytes.length * 8) {
                    throw new IllegalArgumentException("Invalid trusted proxy prefix: " + spec);
                }
            }
            return new Cidr(bytes, bits);
        }

        boolean contains(InetAddress candidate) {
            byte[] other = candidate.getAddress();
            if (other.length != network.length) {
                return false;
            }
            for (int i = 0; i < prefixBits; i++) {
                int mask = 0x80 >> (i % 8);
                if ((network[i / 8] & mask) != (other[i / 8] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }
}
