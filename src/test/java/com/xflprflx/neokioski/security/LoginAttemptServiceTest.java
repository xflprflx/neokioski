package com.xflprflx.neokioski.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("LoginAttemptService — bloqueio por tentativas de login")
class LoginAttemptServiceTest {

    private MutableClock clock;
    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-14T10:00:00Z"));
        service = new LoginAttemptService(5, 20, Duration.ofMinutes(15), Duration.ofMinutes(15), clock);
    }

    private void fail(String user, String ip, int times) {
        for (int i = 0; i < times; i++) service.recordFailure(user, ip);
    }

    @Test
    @DisplayName("Bloqueia o usuário na 5ª falha, não antes")
    void locksUserAtThreshold() {
        fail("maria", "10.0.0.1", 4);
        assertFalse(service.isUsernameLocked("maria"));
        fail("maria", "10.0.0.1", 1);
        assertTrue(service.isUsernameLocked("maria"));
    }

    @Test
    @DisplayName("Usuário não diferencia maiúsculas nem espaços nas pontas (não dá para burlar variando o nome)")
    void usernameIsNormalized() {
        fail("Maria", "10.0.0.1", 3);
        fail("  MARIA ", "10.0.0.2", 2);
        assertTrue(service.isUsernameLocked("maria"));
    }

    @Test
    @DisplayName("O bloqueio expira depois de 15 minutos")
    void lockExpires() {
        fail("maria", "10.0.0.1", 5);
        clock.advance(Duration.ofMinutes(14));
        assertTrue(service.isUsernameLocked("maria"));
        clock.advance(Duration.ofMinutes(2));
        assertFalse(service.isUsernameLocked("maria"));
    }

    @Test
    @DisplayName("Falhas fora da janela de 15 minutos não se acumulam")
    void failuresOutsideWindowDoNotAccumulate() {
        fail("maria", "10.0.0.1", 4);
        clock.advance(Duration.ofMinutes(16));
        fail("maria", "10.0.0.1", 4);
        assertFalse(service.isUsernameLocked("maria"));
    }

    @Test
    @DisplayName("Tentar durante o bloqueio não o prorroga")
    void attemptsWhileLockedDoNotExtendIt() {
        fail("maria", "10.0.0.1", 5);
        clock.advance(Duration.ofMinutes(10));
        fail("maria", "10.0.0.1", 50);
        clock.advance(Duration.ofMinutes(6));
        assertFalse(service.isUsernameLocked("maria"), "16 min após o bloqueio original");
    }

    @Test
    @DisplayName("Login bem-sucedido e clear() zeram o contador do usuário")
    void successAndClearResetCounter() {
        fail("maria", "10.0.0.1", 4);
        service.recordSuccess("maria");
        fail("maria", "10.0.0.1", 4);
        assertFalse(service.isUsernameLocked("maria"));

        fail("maria", "10.0.0.1", 1);
        assertTrue(service.isUsernameLocked("maria"));
        service.clear("maria");
        assertFalse(service.isUsernameLocked("maria"));
    }

    @Test
    @DisplayName("Bloqueia o IP depois de 20 falhas, mesmo com usuários diferentes (spray)")
    void locksIpAcrossManyUsers() {
        for (int i = 0; i < 19; i++) service.recordFailure("user" + i, "203.0.113.7");
        assertFalse(service.isIpLocked("203.0.113.7"));
        service.recordFailure("user19", "203.0.113.7");
        assertTrue(service.isIpLocked("203.0.113.7"));
        assertFalse(service.isIpLocked("203.0.113.8"), "outro IP não é afetado");
        assertFalse(service.isUsernameLocked("user3"), "cada usuário teve só 1 falha");
    }

    @Test
    @DisplayName("Valores nulos ou em branco são ignorados sem erro")
    void ignoresNullsAndBlanks() {
        assertDoesNotThrow(() -> service.recordFailure(null, null));
        assertDoesNotThrow(() -> service.recordFailure(" ", " "));
        assertFalse(service.isUsernameLocked(null));
        assertFalse(service.isIpLocked(null));
    }

    static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
