package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Testes de {@link AdminBootstrap}: o primeiro super administrador só nasce num banco sem nenhum, com senha que atende
 * à política, e nunca sobrescreve ou promove uma conta existente.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: AdminBootstrap — super administrador inicial a partir do ambiente")
class AdminBootstrapTest {

    private static final String STRONG = "Forte#Senha2026";

    @Mock private UserRepository userRepository;
    @Mock private AccessProfileRepository profileRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private AdminBootstrap bootstrap(String username, String password, String name) {
        return new AdminBootstrap(userRepository, profileRepository, passwordEncoder, username, password, name);
    }

    private static AccessProfile systemProfile() {
        AccessProfile profile = new AccessProfile();
        profile.setId(1L);
        profile.setName("Administrador");
        profile.setSystemProfile(true);
        return profile;
    }

    @Test
    @DisplayName("Cria o super administrador com perfil de sistema, senha codificada e troca obrigatória")
    void createsAdminWhenNoneExists() {
        // Given: banco sem super administrador e variáveis válidas
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);
        when(profileRepository.findFirstBySystemProfileTrueOrderByIdAsc()).thenReturn(Optional.of(systemProfile()));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.empty());
        when(passwordEncoder.encode(STRONG)).thenReturn("$2a$10$hash");

        // When
        boolean created = bootstrap(" admin ", STRONG, "Fulano").createInitialAdminIfMissing();

        // Then
        assertTrue(created);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertEquals("admin", saved.getUsername());
        assertEquals("Fulano", saved.getName());
        assertEquals("$2a$10$hash", saved.getPassword());
        assertTrue(saved.getProfile().isSystemProfile());
        assertTrue(saved.isActive());
        assertTrue(saved.isMustChangePassword());
    }

    @Test
    @DisplayName("Usa 'Administrador' como nome quando a variável de nome está vazia")
    void defaultsName() {
        // Given
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);
        when(profileRepository.findFirstBySystemProfileTrueOrderByIdAsc()).thenReturn(Optional.of(systemProfile()));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.empty());

        // When
        bootstrap("admin", STRONG, " ").createInitialAdminIfMissing();

        // Then
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals("Administrador", captor.getValue().getName());
    }

    @Test
    @DisplayName("Não faz nada quando já existe super administrador ativo, mesmo com variáveis definidas")
    void ignoresWhenAdminExists() {
        // Given
        when(userRepository.countActiveSuperAdmins()).thenReturn(1L);

        // When
        boolean created = bootstrap("admin", STRONG, null).createInitialAdminIfMissing();

        // Then: as variáveis não alteram nem recriam ninguém
        assertFalse(created);
        verify(userRepository, never()).save(any());
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    @DisplayName("Não cria nada quando usuário ou senha não foram informados")
    void skipsWhenVariablesMissing() {
        // Given
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);

        // When / Then
        assertFalse(bootstrap("", STRONG, null).createInitialAdminIfMissing());
        assertFalse(bootstrap("admin", "", null).createInitialAdminIfMissing());
        assertFalse(bootstrap(null, null, null).createInitialAdminIfMissing());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Recusa senha fora da política, inclusive a que contém o nome de usuário")
    void rejectsWeakPassword() {
        // Given
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);

        // When / Then
        assertFalse(bootstrap("admin", "curta", null).createInitialAdminIfMissing());
        assertFalse(bootstrap("admin", "Xadmin#2026!", null).createInitialAdminIfMissing());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Não cria quando o perfil de sistema não existe")
    void skipsWithoutSystemProfile() {
        // Given
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);
        when(profileRepository.findFirstBySystemProfileTrueOrderByIdAsc()).thenReturn(Optional.empty());

        // When / Then
        assertFalse(bootstrap("admin", STRONG, null).createInitialAdminIfMissing());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Não promove nem reativa um usuário existente com o mesmo login")
    void refusesExistingUsername() {
        // Given: 'admin' existe, mas inativo (por isso não conta como super administrador ativo)
        when(userRepository.countActiveSuperAdmins()).thenReturn(0L);
        when(profileRepository.findFirstBySystemProfileTrueOrderByIdAsc()).thenReturn(Optional.of(systemProfile()));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(new User()));

        // When / Then
        assertFalse(bootstrap("admin", STRONG, null).createInitialAdminIfMissing());
        verify(userRepository, never()).save(any());
    }
}
