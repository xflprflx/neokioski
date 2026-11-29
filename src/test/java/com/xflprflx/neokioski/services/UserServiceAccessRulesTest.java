package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: UserService — regras de perfil de acesso (anti-escalada e último admin)")
class UserServiceAccessRulesTest {

    @Mock private UserRepository repository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EntityManager entityManager;
    @Mock private AccessService accessService;

    private UserService service;
    private User actor;
    private AccessProfile comercial;
    private AccessProfile admin;

    @BeforeEach
    void setUp() {
        service = new UserService(repository, passwordEncoder, entityManager);
        service.setAccessService(accessService);

        actor = new User();
        actor.setId(1L);
        actor.setUsername("gestor");
        lenient().when(accessService.currentUser()).thenReturn(Optional.of(actor));

        comercial = profile(10L, "Comercial", false);
        admin = profile(11L, "Administrador", true);
        lenient().when(repository.findProfileByUserId(any())).thenReturn(Optional.empty());
    }

    private AccessProfile profile(Long id, String name, boolean system) {
        AccessProfile p = new AccessProfile();
        p.setId(id);
        p.setName(name);
        p.setSystemProfile(system);
        return p;
    }

    private User target(Long id, AccessProfile profile) {
        User u = new User();
        u.setId(id);
        u.setUsername("u" + id);
        u.setPassword("$2a$10$hashhashhashhashhashhashhashhashhashhashhashhashhashha");
        u.setActive(true);
        u.setProfile(profile);
        return u;
    }

    @Test
    @DisplayName("Atribuir perfil permitido ao ator funciona")
    void assignAllowedProfile() {
        User u = target(2L, comercial);
        when(accessService.canAssignProfile(actor, comercial)).thenReturn(true);

        service.save(u);

        verify(repository).save(u);
    }

    @Test
    @DisplayName("Não atribui perfil com permissões que o ator não possui")
    void cannotAssignBiggerProfile() {
        User u = target(2L, admin);
        when(accessService.canAssignProfile(actor, admin)).thenReturn(false);

        assertThrows(AccessRuleException.class, () -> service.save(u));
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Ator não altera o próprio perfil")
    void cannotChangeOwnProfile() {
        User self = target(1L, comercial);
        when(repository.findProfileByUserId(1L)).thenReturn(Optional.of(profile(12L, "Outro", false)));

        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.save(self));
        assertTrue(ex.getMessage().contains("próprio perfil"));
    }

    @Test
    @DisplayName("Salvar sem trocar de perfil não aciona a regra de atribuição")
    void unchangedProfileSkipsAssignmentRule() {
        User u = target(2L, comercial);
        when(repository.findProfileByUserId(2L)).thenReturn(Optional.of(comercial));

        service.save(u);

        verify(accessService, never()).canAssignProfile(any(), any());
        verify(repository).save(u);
    }

    @Test
    @DisplayName("Troca de perfil sem serviço de acesso disponível falha fechado")
    void failsClosedWithoutAccessService() {
        UserService bare = new UserService(repository, passwordEncoder, entityManager);
        assertThrows(AccessDeniedException.class, () -> bare.save(target(2L, comercial)));
    }

    @Test
    @DisplayName("Último super administrador não pode ser rebaixado")
    void cannotDemoteLastSuperAdmin() {
        User u = target(2L, comercial);
        when(repository.findProfileByUserId(2L)).thenReturn(Optional.of(admin));
        when(accessService.canAssignProfile(actor, comercial)).thenReturn(true);
        when(repository.countActiveSuperAdminsExcluding(2L)).thenReturn(0L);

        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.save(u));
        assertTrue(ex.getMessage().contains("último super administrador"));
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Super administrador pode ser rebaixado se existir outro ativo")
    void canDemoteWhenAnotherSuperAdminExists() {
        User u = target(2L, comercial);
        when(repository.findProfileByUserId(2L)).thenReturn(Optional.of(admin));
        when(accessService.canAssignProfile(actor, comercial)).thenReturn(true);
        when(repository.countActiveSuperAdminsExcluding(2L)).thenReturn(1L);

        service.save(u);

        verify(repository).save(u);
    }

    @Test
    @DisplayName("Desativar o último super administrador é bloqueado")
    void cannotDeactivateLastSuperAdmin() {
        User u = target(2L, admin);
        u.setActive(false);
        when(repository.findProfileByUserId(2L)).thenReturn(Optional.of(admin));
        when(repository.countActiveSuperAdminsExcluding(2L)).thenReturn(0L);

        assertThrows(AccessRuleException.class, () -> service.save(u));
    }

    @Test
    @DisplayName("Excluir ou anonimizar o último super administrador é bloqueado")
    void cannotDeleteOrAnonymizeLastSuperAdmin() {
        User u = target(2L, admin);
        when(repository.findProfileByUserId(2L)).thenReturn(Optional.of(admin));
        when(repository.countActiveSuperAdminsExcluding(2L)).thenReturn(0L);

        assertThrows(AccessRuleException.class, () -> service.delete(u));
        assertThrows(AccessRuleException.class, () -> service.anonymizeUser(u));
        verify(repository, never()).delete(any(User.class));
    }
}
