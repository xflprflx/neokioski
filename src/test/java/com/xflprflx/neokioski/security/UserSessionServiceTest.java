package com.xflprflx.neokioski.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.User;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("UserSessionService — encerra as sessões de um usuário")
class UserSessionServiceTest {

    private static User principal(String username) {
        return new User(username, "x", AuthorityUtils.createAuthorityList("ROLE_USER"));
    }

    @Test
    @DisplayName("Expira todas as sessões do usuário e só as dele")
    void expiresOnlyThatUsersSessions() {
        SessionRegistryImpl registry = new SessionRegistryImpl();
        registry.registerNewSession("s1", principal("maria"));
        registry.registerNewSession("s2", principal("maria"));
        registry.registerNewSession("s3", principal("joao"));
        UserSessionService service = new UserSessionService(registry);

        assertEquals(2, service.expireSessions("Maria"), "sem diferenciar maiúsculas");

        assertTrue(registry.getSessionInformation("s1").isExpired());
        assertTrue(registry.getSessionInformation("s2").isExpired());
        assertFalse(registry.getSessionInformation("s3").isExpired());
    }

    @Test
    @DisplayName("Usuário sem sessão ou nulo não gera erro")
    void noSessionsIsFine() {
        UserSessionService service = new UserSessionService(new SessionRegistryImpl());
        assertEquals(0, service.expireSessions("ninguem"));
        assertEquals(0, service.expireSessions(null));
    }
}
