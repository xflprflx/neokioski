package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessAudit;
import com.xflprflx.neokioski.models.access.AccessGrant;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.repositories.AccessAuditRepository;
import com.xflprflx.neokioski.repositories.AccessGrantRepository;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: AccessAdminService — regras anti-escalada de perfis e concessões")
class AccessAdminServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");

    @Mock private AccessProfileRepository profileRepository;
    @Mock private AccessGrantRepository grantRepository;
    @Mock private AccessAuditRepository auditRepository;
    @Mock private AccessService accessService;

    private AccessAdminService service;
    private User actor;
    private User target;

    private static final Set<Permission> OPERATOR_PERMS = Set.of(
            Permission.of(AccessResource.CHAT, AccessLevel.READ),
            Permission.of(AccessResource.CHAT, AccessLevel.WRITE),
            Permission.of(AccessResource.USERS, AccessLevel.READ),
            Permission.of(AccessResource.USERS, AccessLevel.WRITE),
            Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.READ),
            Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE));

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new AccessAdminService(profileRepository, grantRepository, auditRepository, accessService, 90, clock);

        actor = new User();
        actor.setId(1L);
        actor.setUsername("gestor");
        target = new User();
        target.setId(2L);
        target.setUsername("substituto");

        lenient().when(accessService.currentUser()).thenReturn(Optional.of(actor));
        lenient().when(accessService.profilePermissions(actor)).thenReturn(OPERATOR_PERMS);
        lenient().when(accessService.isSuperAdmin(actor)).thenReturn(false);
        lenient().when(grantRepository.save(any(AccessGrant.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(profileRepository.save(any(AccessProfile.class))).thenAnswer(i -> i.getArgument(0));
    }

    private Set<Permission> perms(Permission... p) {
        return Set.of(p);
    }

    // ------------------------------------------------------------------ concessões

    @Test
    @DisplayName("Concede permissões temporárias válidas e registra auditoria")
    void grantsValidPermissions() {
        List<AccessGrant> created = service.grant(target,
                perms(Permission.of(AccessResource.USERS, AccessLevel.WRITE)),
                NOW.plus(Duration.ofDays(14)), "Cobertura de férias do Fulano");

        // WRITE traz READ junto
        assertEquals(2, created.size());
        assertTrue(created.stream().allMatch(g -> g.getUser() == target && g.getGrantedBy() == actor));
        assertEquals(1, created.stream().map(AccessGrant::getBatchId).distinct().count(), "mesmo lote");
        assertEquals(NOW, created.get(0).getValidFrom());
        verify(accessService).invalidate(2L);

        ArgumentCaptor<AccessAudit> audit = ArgumentCaptor.forClass(AccessAudit.class);
        verify(auditRepository).save(audit.capture());
        assertEquals("GRANT_CREATED", audit.getValue().getAction());
        assertTrue(audit.getValue().getDetails().contains("Cobertura de férias"));
    }

    @Test
    @DisplayName("Não concede a si mesmo")
    void cannotGrantToSelf() {
        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.grant(actor,
                perms(Permission.of(AccessResource.CHAT, AccessLevel.READ)), NOW.plusSeconds(3600), "motivo válido"));
        assertTrue(ex.getMessage().contains("a si mesmo"));
        verify(grantRepository, never()).save(any());
    }

    @Test
    @DisplayName("Quem administra o acesso concede inclusive o que não possui (ex.: Templates)")
    void canGrantPermissionsTheActorDoesNotHold() {
        // OPERATOR_PERMS não inclui TEMPLATES, e mesmo assim a concessão é permitida.
        List<AccessGrant> created = service.grant(target,
                perms(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)), NOW.plusSeconds(3600), "motivo válido");
        assertEquals(2, created.size());
        verify(accessService).invalidate(2L);
    }

    @Test
    @DisplayName("Concessão exige motivo, prazo futuro e dentro do limite")
    void validatesReasonAndPeriod() {
        Set<Permission> p = perms(Permission.of(AccessResource.CHAT, AccessLevel.READ));
        assertThrows(AccessRuleException.class, () -> service.grant(target, p, NOW.plusSeconds(60), "  "));
        assertThrows(AccessRuleException.class, () -> service.grant(target, p, NOW.plusSeconds(60), "abc"));
        assertThrows(AccessRuleException.class, () -> service.grant(target, p, null, "motivo válido"));
        assertThrows(AccessRuleException.class, () -> service.grant(target, p, NOW.minusSeconds(1), "motivo válido"), "passado");
        assertThrows(AccessRuleException.class, () -> service.grant(target, p, NOW, "motivo válido"), "agora");
        assertThrows(AccessRuleException.class,
                () -> service.grant(target, p, NOW.plus(Duration.ofDays(91)), "motivo válido"), "acima do teto");
        assertDoesNotThrow(() -> service.grant(target, p, NOW.plus(Duration.ofDays(90)), "motivo válido"), "no teto");
        assertThrows(AccessRuleException.class, () -> service.grant(target, Set.of(), NOW.plusSeconds(60), "motivo válido"));
    }

    @Test
    @DisplayName("Quem administra o acesso pode conceder também o acesso ao Controle de Acesso")
    void canGrantAccessControlToo() {
        Set<Permission> p = perms(Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE));
        assertDoesNotThrow(() -> service.grant(target, p, NOW.plusSeconds(3600), "motivo válido"));
    }

    @Test
    @DisplayName("Revoga qualquer concessão, inclusive de permissões que o ator não possui")
    void canRevokeAnyGrant() {
        AccessGrant g = new AccessGrant();
        g.setUser(target);
        g.setResource(AccessResource.TEMPLATES);
        g.setLevel(AccessLevel.WRITE);
        g.setValidFrom(NOW.minusSeconds(100));
        g.setValidUntil(NOW.plusSeconds(1000));
        when(grantRepository.findByBatchId("bx")).thenReturn(List.of(g));

        service.revokeBatch("bx");

        assertEquals(NOW, g.getRevokedAt());
    }

    @Test
    @DisplayName("Revogar encerra imediatamente as concessões vigentes do lote")
    void revokeEndsGrantsNow() {
        AccessGrant g = new AccessGrant();
        g.setUser(target);
        g.setResource(AccessResource.USERS);
        g.setLevel(AccessLevel.WRITE);
        g.setValidFrom(NOW.minusSeconds(100));
        g.setValidUntil(NOW.plusSeconds(1000));
        when(grantRepository.findByBatchId("b1")).thenReturn(List.of(g));

        service.revokeBatch("b1");

        assertEquals(NOW, g.getRevokedAt());
        assertSame(actor, g.getRevokedBy());
        assertFalse(g.isActiveAt(NOW));
        verify(accessService).invalidate(2L);
    }

    @Test
    @DisplayName("Revogar lote inexistente falha com mensagem clara")
    void revokeUnknownBatch() {
        when(grantRepository.findByBatchId("x")).thenReturn(List.of());
        assertThrows(AccessRuleException.class, () -> service.revokeBatch("x"));
    }

    @Test
    @DisplayName("Sem usuário autenticado, nenhuma operação de escrita prossegue")
    void requiresAuthenticatedActor() {
        when(accessService.currentUser()).thenReturn(Optional.empty());
        assertThrows(AccessRuleException.class, () -> service.grant(target,
                perms(Permission.of(AccessResource.CHAT, AccessLevel.READ)), NOW.plusSeconds(60), "motivo válido"));
        assertThrows(AccessRuleException.class, () -> service.saveProfile(null, "X", null, Set.of()));
        assertThrows(AccessRuleException.class, () -> service.deleteProfile(1L));
    }

    // ------------------------------------------------------------------ perfis

    @Test
    @DisplayName("Cria perfil com leitura implícita e audita")
    void createsProfile() {
        when(profileRepository.findByNameIgnoreCase("Supervisor")).thenReturn(Optional.empty());

        AccessProfile saved = service.saveProfile(null, "  Supervisor ", "desc",
                perms(Permission.of(AccessResource.CHAT, AccessLevel.WRITE)));

        assertEquals("Supervisor", saved.getName());
        assertTrue(saved.getPermissions().contains(Permission.of(AccessResource.CHAT, AccessLevel.READ)), "escrita traz leitura");
        verify(accessService).invalidateAll();
    }

    @Test
    @DisplayName("Perfil de sistema não pode ser alterado nem excluído")
    void systemProfileIsImmutable() {
        AccessProfile system = new AccessProfile();
        system.setId(9L);
        system.setName("Administrador");
        system.setSystemProfile(true);
        when(profileRepository.findById(9L)).thenReturn(Optional.of(system));

        assertThrows(AccessRuleException.class, () -> service.saveProfile(9L, "Outro", null, Set.of()));
        assertThrows(AccessRuleException.class, () -> service.deleteProfile(9L));
        verify(profileRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Cria perfil com permissões que o ator não possui")
    void canCreateProfileWithAnyPermission() {
        when(profileRepository.findByNameIgnoreCase("Templates")).thenReturn(Optional.empty());

        AccessProfile saved = service.saveProfile(null, "Templates", null,
                perms(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)));

        assertTrue(saved.getPermissions().contains(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)));
    }

    @Test
    @DisplayName("Nome de perfil duplicado e vazio são rejeitados")
    void rejectsDuplicateOrBlankName() {
        AccessProfile other = new AccessProfile();
        other.setId(5L);
        when(profileRepository.findByNameIgnoreCase("Comercial")).thenReturn(Optional.of(other));
        assertThrows(AccessRuleException.class, () -> service.saveProfile(null, "Comercial", null, Set.of()));
        assertThrows(AccessRuleException.class, () -> service.saveProfile(null, "   ", null, Set.of()));
    }

    @Test
    @DisplayName("Quem administra acesso não remove de si a própria permissão de administrar (anti-lockout)")
    void antiLockoutOnOwnProfile() {
        AccessProfile own = new AccessProfile();
        own.setId(7L);
        own.setName("Gestor");
        own.setPermissions(OPERATOR_PERMS);
        actor.setProfile(own);
        when(profileRepository.findById(7L)).thenReturn(Optional.of(own));
        when(profileRepository.findByNameIgnoreCase("Gestor")).thenReturn(Optional.of(own));

        Set<Permission> without = Set.of(Permission.of(AccessResource.CHAT, AccessLevel.READ));
        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.saveProfile(7L, "Gestor", null, without));
        assertTrue(ex.getMessage().contains("próprio perfil"));
    }

    @Test
    @DisplayName("Perfil em uso por usuários não pode ser excluído")
    void cannotDeleteProfileInUse() {
        AccessProfile p = new AccessProfile();
        p.setId(8L);
        p.setName("Em uso");
        when(profileRepository.findById(8L)).thenReturn(Optional.of(p));
        when(profileRepository.countUsersByProfile(8L)).thenReturn(3L);

        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.deleteProfile(8L));
        assertTrue(ex.getMessage().contains("3 usuário"));
        verify(profileRepository, never()).delete(any());
    }
}
