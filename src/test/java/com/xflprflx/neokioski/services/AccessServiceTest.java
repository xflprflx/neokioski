package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessGrant;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.models.enums.Role;
import com.xflprflx.neokioski.repositories.AccessGrantRepository;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: AccessService — decisão de acesso (perfil + concessões temporárias)")
class AccessServiceTest {

    @Mock private AccessProfileRepository profileRepository;
    @Mock private AccessGrantRepository grantRepository;
    @Mock private UserRepository userRepository;

    private MutableClock clock;
    private AccessService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-10T12:00:00Z"));
        service = new AccessService(profileRepository, grantRepository, userRepository, clock);
        lenient().when(grantRepository.findActiveByUser(any(), any())).thenReturn(List.of());
    }

    private AccessProfile profile(Long id, String name, boolean system, Permission... perms) {
        AccessProfile p = new AccessProfile();
        p.setId(id);
        p.setName(name);
        p.setSystemProfile(system);
        p.setPermissions(Set.of(perms));
        lenient().when(profileRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private User user(Long id, AccessProfile profile) {
        User u = new User();
        u.setId(id);
        u.setUsername("u" + id);
        u.setRole(Role.SELLER);
        u.setProfile(profile);
        return u;
    }

    private AccessGrant grant(User u, AccessResource r, AccessLevel l, Instant from, Instant until) {
        AccessGrant g = new AccessGrant();
        g.setUser(u);
        g.setResource(r);
        g.setLevel(l);
        g.setValidFrom(from);
        g.setValidUntil(until);
        return g;
    }

    @Test
    @DisplayName("Perfil de sistema (super admin) tem todas as permissões")
    void superAdminCanEverything() {
        User admin = user(1L, profile(1L, "Administrador", true));
        for (AccessResource r : AccessResource.values()) {
            assertTrue(service.can(admin, r, AccessLevel.READ), r + " READ");
            assertTrue(service.can(admin, r, AccessLevel.WRITE), r + " WRITE");
        }
    }

    @Test
    @DisplayName("Usuário só tem o que o perfil concede; sem permissão = negado")
    void profilePermissionsAreEnforced() {
        User u = user(2L, profile(2L, "Comercial",
                false, Permission.of(AccessResource.CHAT, AccessLevel.READ), Permission.of(AccessResource.CHAT, AccessLevel.WRITE)));
        assertTrue(service.canRead(u, AccessResource.CHAT));
        assertTrue(service.canWrite(u, AccessResource.CHAT));
        assertFalse(service.canRead(u, AccessResource.USERS));
        assertFalse(service.canWrite(u, AccessResource.USERS));
    }

    @Test
    @DisplayName("Escrita implica leitura mesmo sem a linha de leitura gravada")
    void writeImpliesRead() {
        User u = user(3L, profile(3L, "P", false, Permission.of(AccessResource.GROUPS, AccessLevel.WRITE)));
        assertTrue(service.canRead(u, AccessResource.GROUPS));
    }

    @Test
    @DisplayName("Concessão vigente soma-se ao perfil")
    void activeGrantAddsPermission() {
        User u = user(4L, profile(4L, "P", false, Permission.of(AccessResource.CHAT, AccessLevel.READ)));
        Instant now = clock.instant();
        when(grants(u)).thenReturn(List.of(grant(u, AccessResource.USERS, AccessLevel.WRITE, now.minusSeconds(60), now.plus(Duration.ofDays(3)))));

        assertTrue(service.canWrite(u, AccessResource.USERS));
        assertTrue(service.canRead(u, AccessResource.USERS));
        assertFalse(service.canWrite(u, AccessResource.GROUPS));
    }

    @Test
    @DisplayName("Expiração é avaliada na decisão: após o vencimento o acesso some sem job")
    void grantExpiresWithoutAnyJob() {
        User u = user(5L, profile(5L, "P", false));
        Instant now = clock.instant();
        AccessGrant g = grant(u, AccessResource.USERS, AccessLevel.WRITE, now.minusSeconds(60), now.plusSeconds(5));
        // Simula o repositório: só devolve a concessão enquanto ela está vigente (como a query real faz).
        when(grantRepository.findActiveByUser(eq(5L), any())).thenAnswer(inv ->
                g.isActiveAt(inv.getArgument(1)) ? List.of(g) : List.of());

        assertTrue(service.canWrite(u, AccessResource.USERS), "dentro do prazo");
        clock.advance(Duration.ofSeconds(6));
        assertFalse(service.canWrite(u, AccessResource.USERS), "o cache não pode sobreviver ao vencimento da concessão");
    }

    @Test
    @DisplayName("Concessão ainda não iniciada ou revogada não vale")
    void futureOrRevokedGrantIsIgnored() {
        User u = user(6L, profile(6L, "P", false));
        Instant now = clock.instant();
        AccessGrant future = grant(u, AccessResource.USERS, AccessLevel.WRITE, now.plusSeconds(3600), now.plusSeconds(7200));
        AccessGrant revoked = grant(u, AccessResource.GROUPS, AccessLevel.WRITE, now.minusSeconds(10), now.plusSeconds(7200));
        revoked.setRevokedAt(now.minusSeconds(1));
        assertFalse(future.isActiveAt(now));
        assertFalse(revoked.isActiveAt(now));
        assertTrue(future.isActiveAt(now.plusSeconds(3600)));
    }

    @Test
    @DisplayName("Resultado é cacheado, e invalidate força nova consulta")
    void cachesUntilInvalidated() {
        User u = user(7L, profile(7L, "P", false, Permission.of(AccessResource.CHAT, AccessLevel.READ)));
        service.canRead(u, AccessResource.CHAT);
        service.canRead(u, AccessResource.CHAT);
        verify(grantRepository, times(1)).findActiveByUser(eq(7L), any());

        service.invalidate(7L);
        service.canRead(u, AccessResource.CHAT);
        verify(grantRepository, times(2)).findActiveByUser(eq(7L), any());
    }

    @Test
    @DisplayName("Dados legados sem perfil: role ADMIN continua super admin; demais usam o perfil de mesmo nome")
    void legacyUserWithoutProfileFallsBackToRole() {
        User admin = user(8L, null);
        admin.setRole(Role.ADMIN);
        assertTrue(service.canWrite(admin, AccessResource.USERS));

        User seller = user(9L, null);
        AccessProfile comercial = profile(20L, "Comercial", false, Permission.of(AccessResource.CHAT, AccessLevel.READ));
        when(profileRepository.findByNameIgnoreCase("Comercial")).thenReturn(Optional.of(comercial));
        assertTrue(service.canRead(seller, AccessResource.CHAT));
        assertFalse(service.canRead(seller, AccessResource.USERS));
    }

    @Test
    @DisplayName("Usuário nulo ou sem dados nunca tem acesso")
    void nullIsDenied() {
        assertFalse(service.can(null, AccessResource.HOME, AccessLevel.READ));
        User noProfile = user(10L, null);
        noProfile.setRole(null);
        assertFalse(service.can(noProfile, AccessResource.HOME, AccessLevel.READ));
    }

    @Test
    @DisplayName("Atribuição de perfil: só o que o ator possui; perfil de sistema só por super admin")
    void assignProfileRules() {
        AccessProfile operator = profile(30L, "Operador", false,
                Permission.of(AccessResource.USERS, AccessLevel.WRITE), Permission.of(AccessResource.CHAT, AccessLevel.READ));
        AccessProfile small = profile(31L, "Pequeno", false, Permission.of(AccessResource.CHAT, AccessLevel.READ));
        AccessProfile big = profile(32L, "Grande", false, Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE));
        AccessProfile system = profile(33L, "Administrador", true);

        User manager = user(11L, operator);
        assertTrue(service.canAssignProfile(manager, small));
        assertFalse(service.canAssignProfile(manager, big), "tem permissão que o ator não possui");
        assertFalse(service.canAssignProfile(manager, system), "perfil de sistema é exclusivo de super admin");

        User superAdmin = user(12L, system);
        assertTrue(service.canAssignProfile(superAdmin, big));
        assertTrue(service.canAssignProfile(superAdmin, system));
    }

    @Test
    @DisplayName("Delegável = só o que vem do perfil (concessão temporária não se repassa)")
    void temporaryGrantsAreNotDelegable() {
        User u = user(13L, profile(13L, "P", false, Permission.of(AccessResource.CHAT, AccessLevel.READ)));
        Instant now = clock.instant();
        when(grants(u)).thenReturn(List.of(grant(u, AccessResource.USERS, AccessLevel.WRITE, now.minusSeconds(1), now.plusSeconds(600))));

        assertTrue(service.effectivePermissions(u).contains(Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
        assertFalse(service.profilePermissions(u).contains(Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
    }

    @Test
    @DisplayName("Catálogo: leitura para todos os recursos; escrita só onde há ação de escrita")
    void catalogHasConsistentPermissions() {
        Set<Permission> all = AccessService.allPermissions();
        for (AccessResource r : AccessResource.values()) {
            assertTrue(all.contains(Permission.of(r, AccessLevel.READ)));
            assertEquals(r.supportsWrite(), all.contains(Permission.of(r, AccessLevel.WRITE)), r.name());
        }
    }

    private List<AccessGrant> grants(User u) {
        return grantRepository.findActiveByUser(eq(u.getId()), any());
    }

    private static <T> org.mockito.stubbing.OngoingStubbing<T> when(T call) {
        return org.mockito.Mockito.when(call);
    }

    /** Relógio controlável pelo teste. */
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
