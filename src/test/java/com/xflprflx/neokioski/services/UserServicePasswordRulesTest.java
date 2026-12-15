package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.security.LoginAttemptService;
import com.xflprflx.neokioski.security.UserSessionService;
import com.xflprflx.neokioski.support.TestProfiles;
import com.xflprflx.neokioski.validation.PasswordPolicy;
import com.xflprflx.neokioski.validation.PasswordPolicyException;
import com.xflprflx.neokioski.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: UserService — política de senha, troca obrigatória, sessões e bloqueio de login")
class UserServicePasswordRulesTest {

    @Mock private UserRepository repository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EntityManager entityManager;
    @Mock private UserSessionService sessionService;
    @Mock private LoginAttemptService loginAttempts;
    @Mock private AccessService accessService;

    private UserService service;

    @BeforeEach
    void setUp() {
        service = new UserService(repository, passwordEncoder, entityManager);
        service.setSessionService(sessionService);
        service.setLoginAttempts(loginAttempts);
        service.setAccessService(accessService); // sem usuário autenticado: as regras de atribuição de perfil não se aplicam
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$HASHED");
        // Usuários existentes já estão no perfil Comercial (nenhuma troca de perfil nestes cenários).
        lenient().when(repository.findProfileByUserId(any())).thenReturn(Optional.of(TestProfiles.seller()));
    }

    private User user(Long id, String username) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setActive(true);
        u.setProfile(TestProfiles.seller());
        return u;
    }

    // ------------------------------------------------------------------ save

    @Test
    @DisplayName("Senha fraca definida no cadastro é recusada no servidor, sem gravar")
    void saveRejectsWeakPassword() {
        User u = user(null, "maria");
        u.setPassword("abc123");
        assertThrows(PasswordPolicyException.class, () -> service.save(u));
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Senha contendo o nome de usuário é recusada")
    void saveRejectsPasswordContainingUsername() {
        User u = user(null, "maria");
        u.setPassword("Maria-2026-Forte!");
        assertThrows(PasswordPolicyException.class, () -> service.save(u));
    }

    @Test
    @DisplayName("Senha forte definida por administrador: grava, exige troca, encerra sessões e desbloqueia")
    void saveStrongPasswordRequiresChangeAndResetsSessions() {
        User u = user(7L, "maria");
        u.setPassword("Nova-Senha#2026");

        service.save(u);

        assertTrue(u.isMustChangePassword(), "quem define a senha a conhece: o usuário deve trocá-la");
        verify(sessionService).expireSessions("maria");
        verify(loginAttempts).clear("maria");
        verify(repository).save(u);
    }

    @Test
    @DisplayName("Salvar sem mexer na senha não exige troca nem encerra sessões")
    void saveWithoutPasswordChangeKeepsSessions() {
        User existing = user(7L, "maria");
        existing.setPassword("$2a$10$OLD");
        when(repository.findById(7L)).thenReturn(Optional.of(existing));
        User form = user(7L, "maria");
        form.setPassword(null);

        service.save(form);

        assertFalse(form.isMustChangePassword());
        verify(sessionService, never()).expireSessions(anyString());
    }

    @Test
    @DisplayName("Desativar o usuário encerra as sessões dele")
    void deactivatingExpiresSessions() {
        User existing = user(7L, "maria");
        existing.setPassword("$2a$10$OLD");
        when(repository.findById(7L)).thenReturn(Optional.of(existing));
        User form = user(7L, "maria");
        form.setPassword(null);
        form.setActive(false);

        service.save(form);

        verify(sessionService).expireSessions("maria");
    }

    @Test
    @DisplayName("Excluir o usuário encerra as sessões dele")
    void deletingExpiresSessions() {
        User u = user(7L, "maria");
        service.delete(u);
        verify(sessionService).expireSessions("maria");
    }

    // ------------------------------------------------------------------ própria conta

    @Test
    @DisplayName("Gerar senha temporária para a própria conta é recusado sem tocar na senha nem na sessão")
    void generateTemporaryPasswordForSelfIsRejected() {
        // Given: o administrador logado é o próprio alvo
        when(accessService.currentUser()).thenReturn(Optional.of(user(7L, "chefe")));

        // When / Then
        AccessRuleException ex = assertThrows(AccessRuleException.class, () -> service.generateTemporaryPassword(7L));
        assertEquals(UserService.SELF_PASSWORD_MESSAGE, ex.getMessage());
        verify(repository, never()).save(any());
        verify(sessionService, never()).expireSessions(anyString());
    }

    @Test
    @DisplayName("Gerar senha temporária para outra conta continua funcionando")
    void generateTemporaryPasswordForOtherUserWorks() {
        // Given
        when(accessService.currentUser()).thenReturn(Optional.of(user(1L, "chefe")));
        User target = user(7L, "maria");
        when(repository.findById(7L)).thenReturn(Optional.of(target));

        // When
        String temp = service.generateTemporaryPassword(7L);

        // Then
        assertTrue(PasswordPolicy.isValid(temp, "maria"));
        assertTrue(target.isMustChangePassword());
        verify(sessionService).expireSessions("maria");
    }

    @Test
    @DisplayName("Definir a própria senha pelo cadastro é recusado; editar outros dados da própria conta não")
    void savingOwnPasswordIsRejected() {
        // Given
        when(accessService.currentUser()).thenReturn(Optional.of(user(7L, "chefe")));
        User withPassword = user(7L, "chefe");
        withPassword.setPassword("Nova-Senha#2026");

        // When / Then: com senha nova, recusa sem gravar
        assertThrows(AccessRuleException.class, () -> service.save(withPassword));
        verify(repository, never()).save(any());

        // Given: só o nome muda (senha em branco = manter)
        User existing = user(7L, "chefe");
        existing.setPassword("$2a$10$OLD");
        when(repository.findById(7L)).thenReturn(Optional.of(existing));
        User nameOnly = user(7L, "chefe");
        nameOnly.setName("Novo Nome");

        // When
        service.save(nameOnly);

        // Then
        verify(repository).save(nameOnly);
        verify(sessionService, never()).expireSessions(anyString());
    }

    // ------------------------------------------------------------------ changePassword

    @Test
    @DisplayName("Troca pelo próprio usuário valida a política e remove a exigência de troca")
    void changePasswordEnforcesPolicyAndClearsFlag() {
        User u = user(7L, "maria");
        u.setMustChangePassword(true);
        when(repository.findById(7L)).thenReturn(Optional.of(u));

        assertThrows(PasswordPolicyException.class, () -> service.changePassword(7L, "fraca"));
        verify(repository, never()).save(any());
        assertTrue(u.isMustChangePassword());

        service.changePassword(7L, "Minha-Senha#2026");

        assertFalse(u.isMustChangePassword());
        verify(repository).save(u);
    }

    // ------------------------------------------------------------------ senha temporária

    @Test
    @DisplayName("Senha temporária: 14 caracteres, atende à política, exige troca, encerra sessões e desbloqueia")
    void temporaryPasswordMeetsPolicyAndRequiresChange() {
        User u = user(7L, "maria");
        when(repository.findById(7L)).thenReturn(Optional.of(u));

        String temp = service.generateTemporaryPassword(7L);

        assertEquals(14, temp.length());
        assertTrue(u.isMustChangePassword());
        verify(sessionService).expireSessions("maria");
        verify(loginAttempts).clear("maria");
    }

    @Test
    @DisplayName("Toda senha temporária gerada atende à política (300 amostras)")
    void everyGeneratedPasswordMeetsPolicy() {
        for (int i = 0; i < 300; i++) {
            User u = user(7L, "zz" + i);
            when(repository.findById(7L)).thenReturn(Optional.of(u));
            String temp = service.generateTemporaryPassword(7L);
            assertNull(PasswordPolicy.error(temp, null), temp);
        }
    }
}
