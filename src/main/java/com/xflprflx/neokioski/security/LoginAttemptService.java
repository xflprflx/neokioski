package com.xflprflx.neokioski.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Proteção contra força bruta no login: conta falhas por <b>usuário</b> e por <b>IP</b> numa janela de tempo e,
 * ao passar do limite, bloqueia temporariamente.
 *
 * <ul>
 *   <li>por usuário (padrão 5 falhas/15 min): a conta fica bloqueada por 15 min, mesmo com a senha correta;</li>
 *   <li>por IP (padrão 20 falhas/15 min): o IP não consegue nem enviar o formulário (cobre o "spray" de muitos
 *       usuários com poucas tentativas cada).</li>
 * </ul>
 *
 * <p>Tentativas enquanto bloqueado não prorrogam o bloqueio. Um login bem-sucedido zera o contador do usuário.
 * O estado fica em memória: reiniciar a aplicação zera os contadores e, com mais de uma instância, cada uma conta
 * separado (hoje há uma só). O nginx limita a taxa de requisições em {@code /login} como primeira barreira.
 */
@Service
public class LoginAttemptService {

    private static final int PRUNE_THRESHOLD = 10_000;

    private final int maxUserAttempts;
    private final int maxIpAttempts;
    private final Duration window;
    private final Duration lockDuration;
    private final Clock clock;
    private final ConcurrentHashMap<String, Tracker> byUser = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Tracker> byIp = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptService(@Value("${neokioski.security.login.max-user-attempts:5}") int maxUserAttempts,
                               @Value("${neokioski.security.login.max-ip-attempts:20}") int maxIpAttempts,
                               @Value("${neokioski.security.login.window-minutes:15}") int windowMinutes,
                               @Value("${neokioski.security.login.lock-minutes:15}") int lockMinutes) {
        this(maxUserAttempts, maxIpAttempts, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockMinutes), Clock.systemUTC());
    }

    LoginAttemptService(int maxUserAttempts, int maxIpAttempts, Duration window, Duration lockDuration, Clock clock) {
        this.maxUserAttempts = maxUserAttempts;
        this.maxIpAttempts = maxIpAttempts;
        this.window = window;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    public void recordFailure(String username, String ip) {
        Instant now = clock.instant();
        prune(now);
        if (username != null && !username.isBlank()) {
            byUser.computeIfAbsent(normalize(username), k -> new Tracker()).failure(now, window, maxUserAttempts, lockDuration);
        }
        if (ip != null && !ip.isBlank()) {
            byIp.computeIfAbsent(ip, k -> new Tracker()).failure(now, window, maxIpAttempts, lockDuration);
        }
    }

    public void recordSuccess(String username) {
        if (username != null) {
            byUser.remove(normalize(username));
        }
    }

    public boolean isUsernameLocked(String username) {
        return username != null && isLocked(byUser.get(normalize(username)));
    }

    public boolean isIpLocked(String ip) {
        return ip != null && isLocked(byIp.get(ip));
    }

    /** Remove o bloqueio e as falhas do usuário (ex.: quando um administrador redefine a senha). */
    public void clear(String username) {
        if (username != null) {
            byUser.remove(normalize(username));
        }
    }

    private boolean isLocked(Tracker tracker) {
        return tracker != null && tracker.isLocked(clock.instant());
    }

    private static String normalize(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    /** Evita crescimento sem limite: descarta registros cuja janela e bloqueio já passaram. */
    private void prune(Instant now) {
        if (byUser.size() + byIp.size() < PRUNE_THRESHOLD) {
            return;
        }
        byUser.values().removeIf(t -> t.isIdle(now, window));
        byIp.values().removeIf(t -> t.isIdle(now, window));
    }

    private static final class Tracker {
        private int failures;
        private Instant windowStart;
        private Instant lockedUntil;

        synchronized void failure(Instant now, Duration window, int max, Duration lockDuration) {
            if (lockedUntil != null && now.isBefore(lockedUntil)) {
                return; // já bloqueado: não prorroga
            }
            if (windowStart == null || now.isAfter(windowStart.plus(window))) {
                windowStart = now;
                failures = 0;
            }
            failures++;
            if (failures >= max) {
                lockedUntil = now.plus(lockDuration);
                failures = 0;
                windowStart = null;
            }
        }

        synchronized boolean isLocked(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }

        synchronized boolean isIdle(Instant now, Duration window) {
            boolean lockExpired = lockedUntil == null || !now.isBefore(lockedUntil);
            boolean windowExpired = windowStart == null || now.isAfter(windowStart.plus(window));
            return lockExpired && windowExpired;
        }
    }
}
