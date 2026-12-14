package com.xflprflx.neokioski.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@DisplayName("LoginThrottleFilter — recusa o formulário de login de IP bloqueado")
class LoginThrottleFilterTest {

    private final LoginAttemptService attempts = new LoginAttemptService(5, 3, Duration.ofMinutes(15), Duration.ofMinutes(15),
            java.time.Clock.systemUTC());
    private final LoginThrottleFilter filter = new LoginThrottleFilter(attempts);
    private final FilterChain chain = mock(FilterChain.class);

    private MockHttpServletRequest post(String uri, String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRequestURI(uri);
        request.setRemoteAddr(ip);
        return request;
    }

    @Test
    @DisplayName("IP bloqueado: POST /login volta ao login com erro, sem chegar à autenticação")
    void blockedIpIsRedirected() throws Exception {
        for (int i = 0; i < 3; i++) attempts.recordFailure("u" + i, "198.51.100.5");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(post("/login", "198.51.100.5"), response, chain);

        assertEquals(302, response.getStatus());
        assertEquals("/login?error", response.getRedirectedUrl());
        verify(chain, never()).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("IP livre passa; outro caminho e GET /login nunca são filtrados")
    void otherRequestsPassThrough() throws Exception {
        for (int i = 0; i < 3; i++) attempts.recordFailure("u" + i, "198.51.100.5");

        MockHttpServletResponse free = new MockHttpServletResponse();
        filter.doFilter(post("/login", "198.51.100.9"), free, chain);
        assertEquals(200, free.getStatus());

        MockHttpServletRequest getLogin = new MockHttpServletRequest("GET", "/login");
        getLogin.setRequestURI("/login");
        getLogin.setRemoteAddr("198.51.100.5");
        MockHttpServletResponse get = new MockHttpServletResponse();
        filter.doFilter(getLogin, get, chain);
        assertEquals(200, get.getStatus(), "a página de login continua acessível");

        MockHttpServletResponse other = new MockHttpServletResponse();
        filter.doFilter(post("/chat", "198.51.100.5"), other, chain);
        assertEquals(200, other.getStatus());
    }
}
