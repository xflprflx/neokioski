package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import com.xflprflx.neokioski.validation.PasswordPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Cria o primeiro super administrador quando o banco não tem nenhum, a partir de variáveis de ambiente.
 *
 * <p>Por que existe: as migrations não semeiam mais usuários (os hashes ficariam no repositório). Num banco novo,
 * sem este componente, ninguém conseguiria entrar para cadastrar o resto. As credenciais vêm de
 * {@code NEOKIOSKI_BOOTSTRAP_ADMIN_USERNAME} / {@code NEOKIOSKI_BOOTSTRAP_ADMIN_PASSWORD} (e opcionalmente
 * {@code NEOKIOSKI_BOOTSTRAP_ADMIN_NAME}), que em produção são alimentadas pelos secrets do GitHub no deploy.
 *
 * <p>Premissas e efeitos colaterais:
 * <ul>
 *   <li>Só age se não houver <b>nenhum</b> super administrador ativo e não excluído. Depois do primeiro boot as
 *   variáveis passam a ser ignoradas: trocar o secret não altera a senha de quem já existe.</li>
 *   <li>A senha passa pela {@link PasswordPolicy} e o usuário nasce com troca de senha obrigatória, porque o valor
 *   ficou guardado fora da aplicação (GitHub e ambiente do container).</li>
 *   <li>Nunca derruba a aplicação: falta de configuração, senha fraca ou nome de usuário já ocupado geram apenas log
 *   de erro. Parar o boot deixaria o nginx em 502 e o deploy em loop, sem ganho de segurança.</li>
 *   <li>Roda numa instância só (a aplicação não é replicada); a restrição única de {@code username} cobre uma
 *   eventual corrida.</li>
 * </ul>
 */
@Component
public class AdminBootstrap {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository userRepository;
    private final AccessProfileRepository profileRepository;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;
    private final String name;

    public AdminBootstrap(UserRepository userRepository,
                          AccessProfileRepository profileRepository,
                          PasswordEncoder passwordEncoder,
                          @Value("${neokioski.bootstrap.admin.username:}") String username,
                          @Value("${neokioski.bootstrap.admin.password:}") String password,
                          @Value("${neokioski.bootstrap.admin.name:Administrador}") String name) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.passwordEncoder = passwordEncoder;
        this.username = username == null ? "" : username.trim();
        // A senha não é aparada: espaços podem ser intencionais e a política decide se ela é aceitável.
        this.password = password == null ? "" : password;
        this.name = name == null || name.isBlank() ? "Administrador" : name.trim();
    }

    /**
     * Verifica, no fim do boot, se é preciso criar o super administrador inicial.
     *
     * @return {@code true} se um usuário foi criado (usado nos testes; o evento ignora o retorno).
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public boolean createInitialAdminIfMissing() {
        if (userRepository.countActiveSuperAdmins() > 0) {
            if (!username.isEmpty() || !password.isEmpty()) {
                log.info("Super administrador já existe; variáveis NEOKIOSKI_BOOTSTRAP_ADMIN_* ignoradas (podem ser removidas).");
            }
            return false;
        }
        if (username.isEmpty() || password.isEmpty()) {
            log.warn("Nenhum super administrador ativo no banco. Defina NEOKIOSKI_BOOTSTRAP_ADMIN_USERNAME e "
                    + "NEOKIOSKI_BOOTSTRAP_ADMIN_PASSWORD e reinicie a aplicação para criar o primeiro acesso.");
            return false;
        }
        String policyError = PasswordPolicy.error(password, username);
        if (policyError != null) {
            log.error("Super administrador inicial NÃO criado: a senha de NEOKIOSKI_BOOTSTRAP_ADMIN_PASSWORD não atende "
                    + "à política. {}", policyError);
            return false;
        }
        Optional<AccessProfile> systemProfile = profileRepository.findFirstBySystemProfileTrueOrderByIdAsc();
        if (systemProfile.isEmpty()) {
            log.error("Super administrador inicial NÃO criado: não existe perfil de sistema (esperado da migration V37).");
            return false;
        }
        if (userRepository.findByUsername(username).isPresent()) {
            // Reativar ou promover uma conta existente mudaria permissões de alguém sem rastro: fica para ação manual.
            log.error("Super administrador inicial NÃO criado: o usuário '{}' já existe (inativo, excluído ou sem perfil "
                    + "de sistema). Use outro nome em NEOKIOSKI_BOOTSTRAP_ADMIN_USERNAME.", username);
            return false;
        }

        User admin = new User();
        admin.setName(name);
        admin.setUsername(username);
        admin.setPassword(passwordEncoder.encode(password));
        admin.setProfile(systemProfile.get());
        admin.setActive(true);
        admin.setMustChangePassword(true);
        userRepository.save(admin);
        log.warn("Super administrador inicial '{}' criado a partir das variáveis de ambiente; a troca de senha será "
                + "exigida no primeiro login.", username);
        return true;
    }
}
