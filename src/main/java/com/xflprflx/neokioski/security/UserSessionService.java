package com.xflprflx.neokioski.security;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

/**
 * Encerra as sessões ativas de um usuário. Usado quando a conta é desativada, excluída, anonimizada ou tem a senha
 * redefinida por um administrador: sem isso, quem já está logado continuaria usando o sistema (e recebendo mensagens
 * do chat) até a sessão expirar sozinha.
 *
 * <p>A sessão é marcada como expirada; na próxima requisição (navegação, ação ou heartbeat do Vaadin) o usuário é
 * redirecionado ao login.
 */
@Service
public class UserSessionService {

    private final SessionRegistry sessionRegistry;

    public UserSessionService(SessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    /** @return quantas sessões foram expiradas */
    public int expireSessions(String username) {
        if (username == null) {
            return 0;
        }
        int expired = 0;
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal instanceof UserDetails details && username.equalsIgnoreCase(details.getUsername())) {
                for (SessionInformation session : sessionRegistry.getAllSessions(principal, false)) {
                    session.expireNow();
                    expired++;
                }
            }
        }
        return expired;
    }
}
