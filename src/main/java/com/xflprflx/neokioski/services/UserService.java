package com.xflprflx.neokioski.services;

import org.springframework.security.access.prepost.PreAuthorize;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import com.xflprflx.neokioski.validation.PasswordPolicy;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@org.springframework.transaction.annotation.Transactional
/**
 * Serviço central para operações relacionadas aos usuários do sistema, como registro, atualização, listagem e vinculação a grupos.
 */
public class UserService {

    private final UserRepository repository;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final EntityManager entityManager;

    private AccessService accessService;
    private com.xflprflx.neokioski.security.UserSessionService sessionService;

    /** Injeção opcional: encerra as sessões do usuário quando a conta é desativada, excluída ou tem a senha redefinida. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSessionService(com.xflprflx.neokioski.security.UserSessionService sessionService) {
        this.sessionService = sessionService;
    }

    private com.xflprflx.neokioski.security.LoginAttemptService loginAttempts;

    /** Injeção opcional: ao redefinir a senha, o administrador também desfaz um bloqueio por tentativas de login. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLoginAttempts(com.xflprflx.neokioski.security.LoginAttemptService loginAttempts) {
        this.loginAttempts = loginAttempts;
    }

    private void expireSessions(User user) {
        if (sessionService != null && user != null) {
            sessionService.expireSessions(user.getUsername());
        }
    }

    private void clearLoginLock(User user) {
        if (loginAttempts != null && user != null) {
            loginAttempts.clear(user.getUsername());
        }
    }

    /** Injeção opcional (evita dependência circular e mantém os testes unitários simples). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAccessService(@org.springframework.context.annotation.Lazy AccessService accessService) {
        this.accessService = accessService;
    }

    public UserService(UserRepository repository, org.springframework.security.crypto.password.PasswordEncoder passwordEncoder, EntityManager entityManager) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.entityManager = entityManager;
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public List<User> findAll() {
        return findAll(null, false);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public List<User> findAll(String filter) {
        return findAll(filter, false);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public List<User> findAll(String filter, boolean showDeleted) {
        Session session = entityManager.unwrap(Session.class);
        if (!showDeleted) {
            session.enableFilter("deletedUserFilter").setParameter("isDeleted", false);
        } else {
            session.disableFilter("deletedUserFilter");
        }
        
        try {
            if (filter == null || filter.isEmpty()) {
                return repository.findAll();
            } else {
                return repository.findByNameContainingIgnoreCaseOrUsernameContainingIgnoreCase(filter, filter);
            }
        } finally {
            session.disableFilter("deletedUserFilter");
        }
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public Optional<User> findById(Long id) {
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return repository.findById(id);
    }

    // #improve_n+1
    /**
     * métodx otimizado para buscar múltiplos usuários em uma única query.
     */
    public List<User> findAllById(Iterable<Long> ids) {
        return repository.findAllById(ids);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('USERS')")
    public void save(User user) {
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (user == null) {
            return;
        }
        validateProfileChange(user);
        boolean passwordChanged = false;
        
        // Se o usuário já existe e a senha está vazia, mantemos a senha antiga
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (user.getId() != null && (user.getPassword() == null || user.getPassword().isEmpty())) {
            repository.findById(user.getId()).ifPresent(oldUser -> {
                user.setPassword(oldUser.getPassword());
            });
        } else if (user.getPassword() != null && !user.getPassword().isEmpty()) {
            // Se foi fornecida uma nova senha, criptografamos (a menos que já pareça um hash BCrypt)
            /*
             * Avalia uma condição (if) para desvio de fluxo da lógica principal.
             */
            if (!user.getPassword().startsWith("$2a$") && !user.getPassword().startsWith("$2b$") && !user.getPassword().startsWith("$2y$")) {
                requireNotSelf(user.getId());
                // A senha foi definida por quem administra (ele a conhece): vale a política e o usuário deverá trocá-la.
                PasswordPolicy.require(user.getPassword(), user.getUsername());
                user.setPassword(passwordEncoder.encode(user.getPassword()));
                user.setMustChangePassword(true);
                passwordChanged = true;
            }
        }
        
        repository.save(user);
        if (!user.isActive() || user.isDeleted() || passwordChanged) {
            expireSessions(user);
        }
        if (passwordChanged) {
            clearLoginLock(user);
        }
    }

    /**
     * Regras anti-escalada na troca de perfil: o ator só atribui perfis que ele mesmo pode delegar, não altera
     * o próprio perfil e o último super administrador ativo não pode ser rebaixado nem desativado.
     */
    /** Mensagem para quem tenta redefinir a própria senha pelo cadastro de usuários. */
    public static final String SELF_PASSWORD_MESSAGE =
            "Para trocar a sua própria senha, use o botão \"Senha\" no topo da tela.";

    /**
     * Impede que um administrador redefina a própria senha pelo cadastro (campo Senha ou "Gerar Senha").
     *
     * <p>Por quê: redefinir senha encerra todas as sessões do usuário afetado; sendo o próprio, a sessão em uso morre no
     * meio da requisição e o Vaadin recebe a página de login no lugar do JSON ("Invalid JSON response"). Além disso a
     * conta ficaria com troca obrigatória de uma senha que ele mesmo acabou de definir. A troca da própria senha tem
     * caminho próprio ({@code ChangePasswordView}), que confere a senha atual e não derruba a sessão.
     *
     * @param userId usuário alvo; {@code null} (cadastro novo) nunca é o próprio.
     */
    private void requireNotSelf(Long userId) {
        if (userId == null || accessService == null) {
            return;
        }
        accessService.currentUser()
                .filter(actor -> userId.equals(actor.getId()))
                .ifPresent(actor -> {
                    throw new AccessRuleException(SELF_PASSWORD_MESSAGE);
                });
    }

    private void validateProfileChange(User user) {
        boolean isExisting = user.getId() != null;
        com.xflprflx.neokioski.models.access.AccessProfile oldProfile = isExisting
                ? repository.findProfileByUserId(user.getId()).orElse(null) : null;
        com.xflprflx.neokioski.models.access.AccessProfile newProfile = user.getProfile();
        boolean changed = !java.util.Objects.equals(profileId(oldProfile), profileId(newProfile));

        if (changed) {
            if (accessService == null) {
                throw new org.springframework.security.access.AccessDeniedException("Controle de acesso indisponível para alterar o perfil.");
            }
            User actor = accessService.currentUser().orElse(null);
            if (actor != null) {
                if (isExisting && user.getId().equals(actor.getId())) {
                    throw new AccessRuleException("Você não pode alterar o seu próprio perfil de acesso.");
                }
                if (!accessService.canAssignProfile(actor, newProfile)) {
                    throw new AccessRuleException("Você não tem permissão para atribuir esse perfil. É necessário acesso de escrita ao Controle de Acesso (o perfil de sistema só é atribuído por um super administrador).");
                }
            }
        }

        boolean wasSuperAdmin = oldProfile != null && oldProfile.isSystemProfile();
        boolean stillSuperAdmin = newProfile != null && newProfile.isSystemProfile() && user.isActive() && !user.isDeleted();
        if (isExisting && wasSuperAdmin && !stillSuperAdmin) {
            ensureAnotherSuperAdminExists(user.getId());
        }
    }

    private void ensureNotLastSuperAdmin(User user) {
        if (user == null || user.getId() == null) return;
        boolean superAdmin = repository.findProfileByUserId(user.getId())
                .map(com.xflprflx.neokioski.models.access.AccessProfile::isSystemProfile).orElse(false);
        if (superAdmin) {
            ensureAnotherSuperAdminExists(user.getId());
        }
    }

    private void ensureAnotherSuperAdminExists(Long excludedId) {
        if (repository.countActiveSuperAdminsExcluding(excludedId) == 0) {
            throw new AccessRuleException("Este é o último super administrador ativo. Cadastre outro antes de rebaixar, desativar ou excluir este usuário.");
        }
    }

    private static Long profileId(com.xflprflx.neokioski.models.access.AccessProfile profile) {
        return profile == null ? null : profile.getId();
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('USERS')")
    public void delete(User user) {
        ensureNotLastSuperAdmin(user);
        repository.delete(user);
        expireSessions(user);
    }

    /**
     * Realiza a anonimização do usuário (LGPD), removendo dados pessoais e vínculos,
     * mas mantendo o registro físico para integridade das tabelas fato.
     */
    @PreAuthorize("@accessService.canWrite('USERS')")
    public void anonymizeUser(User user) {
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (user == null || user.getId() == null) return;
        ensureNotLastSuperAdmin(user);
        String previousUsername = user.getUsername(); // as sessões são localizadas pelo nome original
        
        // 1. Remover o usuário de todos os grupos (tabela tb_users_groups)
        entityManager.createNativeQuery("DELETE FROM tb_users_groups WHERE user_id = :userId")
                .setParameter("userId", user.getId())
                .executeUpdate();
        
        // 2. Sobrescrever dados sensíveis
        user.setName("USUÁRIO ANONIMIZADO");
        user.setUsername("removido_" + user.getId());
        user.setPassword("N/A");
        user.setActive(false);
        user.setDeleted(true);
        
        repository.save(user);
        if (sessionService != null) {
            sessionService.expireSessions(previousUsername);
        }
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void updateNotifyStoreOrder(Long id, boolean value) {
        repository.updateNotifyStoreOrder(id, value);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void updateNotifyChatSounds(Long id, boolean value) {
        repository.updateNotifyChatSounds(id, value);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void updateLastSeen(Long id, java.time.LocalDateTime lastSeen) {
        repository.updateLastSeen(id, lastSeen);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public boolean isPasswordValid(User user, String password) {
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (user == null || password == null || password.isEmpty()) {
            /*
             * Retorna o resultado final processado pelo métodx.
             */
            return false;
        }
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return passwordEncoder.matches(password, user.getPassword());
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void changePassword(Long userId, String newPassword) {
        repository.findById(userId).ifPresent(user -> {
            // O próprio usuário escolheu a senha: vale a política e a troca obrigatória deixa de ser exigida.
            PasswordPolicy.require(newPassword, user.getUsername());
            user.setPassword(passwordEncoder.encode(newPassword));
            user.setMustChangePassword(false);
            repository.save(user);
        });
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('USERS')")
    public String generateTemporaryPassword(Long userId) {
        requireNotSelf(userId);
        String upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        String lower = "abcdefghijklmnopqrstuvwxyz";
        String digits = "0123456789";
        String special = "@$!%*?&";
        String all = upper + lower + digits + special;
        
        StringBuilder sb = new StringBuilder();
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        
        // Garante pelo menos um de cada tipo exigido
        sb.append(upper.charAt(rnd.nextInt(upper.length())));
        sb.append(lower.charAt(rnd.nextInt(lower.length())));
        sb.append(digits.charAt(rnd.nextInt(digits.length())));
        sb.append(special.charAt(rnd.nextInt(special.length())));
        
        // Completa até 14 caracteres (a política exige no mínimo 10)
        /*
         * Inicia um laço de repetição (for) para iterar sobre os elementos.
         */
        for (int i = 0; i < 10; i++) {
            sb.append(all.charAt(rnd.nextInt(all.length())));
        }
        
        // Embaralha para que os tipos obrigatórios não fiquem sempre nas primeiras posições
        char[] passwordArray = sb.toString().toCharArray();
        /*
         * Inicia um laço de repetição (for) para iterar sobre os elementos.
         */
        for (int i = passwordArray.length - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            char temp = passwordArray[i];
            passwordArray[i] = passwordArray[j];
            passwordArray[j] = temp;
        }
        
        String tempPass = new String(passwordArray);
        repository.findById(userId).ifPresent(user -> {
            // Quem gera a senha temporária a conhece: o usuário deve trocá-la no primeiro acesso.
            user.setPassword(passwordEncoder.encode(tempPass));
            user.setMustChangePassword(true);
            repository.save(user);
            expireSessions(user);
            clearLoginLock(user);
        });
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return tempPass;
    }
}
