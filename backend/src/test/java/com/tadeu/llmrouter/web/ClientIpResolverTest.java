package com.tadeu.llmrouter.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Resolução do IP real do cliente")
class ClientIpResolverTest {

    private final ClientIpResolver resolver = new ClientIpResolver(List.of("10.0.0.0/8", "172.16.0.0/12", "::1", "192.168.1.5"));

    @Test
    @DisplayName("sem X-Forwarded-For usa o endereço remoto")
    void usesRemoteAddressWithoutForwardedHeader() {
        assertThat(resolver.resolve(request("172.18.0.2", null))).isEqualTo("172.18.0.2");
    }

    @Test
    @DisplayName("proxy confiável: usa o IP do cliente informado no X-Forwarded-For")
    void trustsForwardedForFromTrustedProxy() {
        assertThat(resolver.resolve(request("172.18.0.2", "203.0.113.9"))).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("peer não confiável: ignora X-Forwarded-For forjado")
    void ignoresForwardedForFromUntrustedPeer() {
        assertThat(resolver.resolve(request("198.51.100.7", "203.0.113.9"))).isEqualTo("198.51.100.7");
    }

    @Test
    @DisplayName("cadeia: percorre da direita para a esquerda pulando proxies confiáveis, e o IP forjado à esquerda não vence")
    void walksChainFromTheRightSkippingTrustedProxies() {
        assertThat(resolver.resolve(request("172.18.0.2", "1.2.3.4, 203.0.113.9, 10.1.1.1, 172.20.0.3")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("se toda a cadeia é confiável usa o primeiro elemento")
    void usesLeftmostWhenWholeChainIsTrusted() {
        assertThat(resolver.resolve(request("172.18.0.2", "10.9.9.9, 10.1.1.1"))).isEqualTo("10.9.9.9");
    }

    @Test
    @DisplayName("entrada inválida no cabeçalho cai para o endereço remoto")
    void invalidForwardedValueFallsBackToRemote() {
        assertThat(resolver.resolve(request("172.18.0.2", "not-an-ip"))).isEqualTo("172.18.0.2");
        assertThat(resolver.resolve(request("172.18.0.2", " "))).isEqualTo("172.18.0.2");
    }

    @Test
    @DisplayName("suporta IPv6 e IP único como proxy confiável")
    void supportsIpv6AndSingleAddressTrust() {
        assertThat(resolver.resolve(request("0:0:0:0:0:0:0:1", "2001:db8::7"))).isEqualTo("2001:db8:0:0:0:0:0:7");
        assertThat(resolver.resolve(request("192.168.1.5", "203.0.113.9"))).isEqualTo("203.0.113.9");
        assertThat(resolver.resolve(request("192.168.1.6", "203.0.113.9"))).isEqualTo("192.168.1.6");
    }

    @Test
    @DisplayName("lista vazia de proxies confiáveis nunca confia no cabeçalho")
    void emptyTrustListIgnoresHeader() {
        assertThat(new ClientIpResolver(List.of()).resolve(request("10.0.0.1", "203.0.113.9"))).isEqualTo("10.0.0.1");
    }

    @Test
    @DisplayName("configuração com CIDR inválido falha na inicialização")
    void invalidCidrFailsFast() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ClientIpResolver(List.of("10.0.0.0/99")))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ClientIpResolver(List.of("nao-e-ip")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest request(String remote, String forwardedFor) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(remote);
        if (forwardedFor != null) {
            r.addHeader("X-Forwarded-For", forwardedFor);
        }
        return r;
    }
}
