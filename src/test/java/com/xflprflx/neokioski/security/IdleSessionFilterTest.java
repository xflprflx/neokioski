package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.services.SessionPolicyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("Unit Test: IdleSessionFilter — encerra a sessão após o tempo sem uso real")
class IdleSessionFilterTest {

    private static final long MINUTE = 60_000L;

    private IdleSessionFilter filter;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        SessionPolicyService policy = mock(SessionPolicyService.class);
        when(policy.getIdleTimeoutMinutes()).thenReturn(60);
        filter = new IdleSessionFilter(policy);
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new UsernamePasswordAuthenticationToken("maria", null, List.of())));
    }

    @Test
    @DisplayName("Heartbeat do Vaadin não renova o prazo")
    void heartbeat_doesNotRefreshActivity() throws Exception {
        // Given: último uso há 10 minutos
        long last = System.currentTimeMillis() - 10 * MINUTE;
        session.setAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE, last);
        // When
        MockFilterChain chain = run(heartbeat());
        // Then
        assertEquals(last, session.getAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE));
        assertFalse(session.isInvalid());
        assertNotNull(chain.getRequest());
    }

    @Test
    @DisplayName("Passado o prazo, o próximo heartbeat encerra a sessão (a tela volta ao login)")
    void expired_heartbeatInvalidatesSession() throws Exception {
        // Given: último uso há 61 minutos, limite de 60
        session.setAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE, System.currentTimeMillis() - 61 * MINUTE);
        // When
        MockFilterChain chain = run(heartbeat());
        // Then: sessão encerrada e a requisição segue para o Spring Security já sem login
        assertTrue(session.isInvalid());
        assertNotNull(chain.getRequest());
    }

    @Test
    @DisplayName("Abrir ou recarregar uma página conta como uso")
    void pageLoad_refreshesActivity() throws Exception {
        // Given
        long last = System.currentTimeMillis() - 30 * MINUTE;
        session.setAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE, last);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/chat/1");
        request.addHeader("Sec-Fetch-Mode", "navigate");
        // When
        run(request);
        // Then
        assertTrue((Long) session.getAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE) > last);
    }

    @Test
    @DisplayName("Primeira requisição após o login começa a contar o prazo")
    void firstAuthenticatedRequest_startsCounting() throws Exception {
        // When
        run(heartbeat());
        // Then
        assertNotNull(session.getAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE));
    }

    @Test
    @DisplayName("O tempo da sessão no servidor passa a ser o prazo configurado, e não os 30 minutos padrão")
    void sessionTimeout_followsConfiguredLimit() throws Exception {
        // Given: sessão com o padrão do servidor (30 min) e prazo configurado de 60 min
        session.setMaxInactiveInterval(30 * 60);
        // When: qualquer requisição de quem está logado (até um heartbeat)
        run(heartbeat());
        // Then: a sessão só expira sozinha (navegador parado) depois de 60 min
        assertEquals(60 * 60, session.getMaxInactiveInterval());
    }

    @Test
    @DisplayName("Sessão sem login mantém o tempo padrão do servidor")
    void anonymousSession_keepsDefaultTimeout() throws Exception {
        // Given
        session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        session.setMaxInactiveInterval(30 * 60);
        // When
        run(heartbeat());
        // Then
        assertEquals(30 * 60, session.getMaxInactiveInterval());
    }

    @Test
    @DisplayName("Sessão sem login (tela de login) não é controlada")
    void anonymousSession_isIgnored() throws Exception {
        // Given
        session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        // When
        run(heartbeat());
        // Then
        assertNull(session.getAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE));
        assertFalse(session.isInvalid());
    }

    @Test
    @DisplayName("markActivity (mouse/teclado/toque avisados pela tela) renova o prazo")
    void markActivity_refreshes() {
        // Given
        session.setAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE, 0L);
        // When
        IdleSessionFilter.markActivity(session);
        // Then
        assertTrue((Long) session.getAttribute(IdleSessionFilter.LAST_ACTIVITY_ATTRIBUTE) > 0L);
    }

    private MockHttpServletRequest heartbeat() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
        request.setParameter("v-r", "heartbeat");
        return request;
    }

    private MockFilterChain run(MockHttpServletRequest request) throws Exception {
        request.setSession(session);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return chain;
    }
}
