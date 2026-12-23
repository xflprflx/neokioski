package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.services.SessionPolicyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Encerra a sessão de quem ficou sem uso real por mais tempo que o configurado ({@link SessionPolicyService}).
 *
 * <p>Por que não basta o timeout padrão: com uma aba aberta, o Vaadin envia um "heartbeat" a cada 5 minutos e o push
 * mantém a conexão viva, então a sessão nunca expirava. Aqui só conta como uso:</p>
 * <ul>
 *   <li>abrir ou recarregar uma página (navegação do navegador);</li>
 *   <li>mouse, teclado, toque ou rolagem na tela, avisados pelo {@code MainLayout} no máximo uma vez por minutx
 *       ({@link #markActivity(HttpSession)}).</li>
 * </ul>
 * <p>Heartbeat, push e as requisições internas do Vaadin não renovam o prazo. A verificação acontece em qualquer
 * requisição: com a aba parada, o próprio heartbeat encerra a sessão (até ~5 minutos depois do prazo) e a tela volta
 * ao login. Roda antes do Spring Security, para que a requisição já seja tratada como não autenticada.</p>
 * <p>Também ajusta o tempo de expiração da sessão HTTP para o mesmo prazo, substituindo o padrão de 30 minutos que
 * valia quando o navegador parava de se comunicar (tela apagada, aba em segundo plano, hibernação).</p>
 */
@Component
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10)
public class IdleSessionFilter extends OncePerRequestFilter {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(IdleSessionFilter.class);

    /** Atributo da sessão HTTP com o instante (epoch em ms) do último uso real. */
    public static final String LAST_ACTIVITY_ATTRIBUTE = "neokioski.lastActivity";

    private final SessionPolicyService sessionPolicyService;

    public IdleSessionFilter(SessionPolicyService sessionPolicyService) {
        this.sessionPolicyService = sessionPolicyService;
    }

    /**
     * Registra uso real agora na sessão informada.
     * @param session Sessão HTTP do usuário.
     */
    public static void markActivity(HttpSession session) {
        if (session != null) {
            session.setAttribute(LAST_ACTIVITY_ATTRIBUTE, System.currentTimeMillis());
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Object context = session != null ? session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) : null;
        if (context != null) {
            long now = System.currentTimeMillis();
            long limitMillis = sessionPolicyService.getIdleTimeoutMinutes() * 60_000L;
            Object last = session.getAttribute(LAST_ACTIVITY_ATTRIBUTE);
            if (last instanceof Long lastActivity && now - lastActivity > limitMillis) {
                String username = context instanceof SecurityContext sc && sc.getAuthentication() != null
                        ? sc.getAuthentication().getName() : "?";
                log.info("Sessão de {} encerrada após {} min sem uso (limite {} min)", username,
                        (now - lastActivity) / 60_000, limitMillis / 60_000);
                session.invalidate();
            } else {
                if (last == null || isPageLoad(request)) {
                    session.setAttribute(LAST_ACTIVITY_ATTRIBUTE, now);
                }
                // O tempo da sessão no servidor acompanha o mesmo prazo: sem isso valeria o padrão de 30 minutos
                // quando o navegador para de falar com o servidor (tablet/celular com a tela apagada, aba congelada
                // em segundo plano, computador hibernando) e o usuário cairia no login muito antes do prazo.
                int limitSeconds = (int) (limitMillis / 1000);
                if (session.getMaxInactiveInterval() != limitSeconds) {
                    session.setMaxInactiveInterval(limitSeconds);
                }
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * Indica se a requisição é a abertura/recarga de uma página pelo navegador (e não uma requisição interna do Vaadin
     * como heartbeat, push ou sincronização de tela).
     * @param request A requisição HTTP.
     * @return true para navegação de página.
     */
    static boolean isPageLoad(HttpServletRequest request) {
        if ("navigate".equalsIgnoreCase(request.getHeader("Sec-Fetch-Mode"))) {
            return true;
        }
        String accept = request.getHeader("Accept");
        return "GET".equalsIgnoreCase(request.getMethod()) && request.getParameter("v-r") == null
                && accept != null && accept.contains("text/html");
    }
}
