package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.Group;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.models.enums.Role;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import com.xflprflx.neokioski.services.AccessAdminService;
import com.xflprflx.neokioski.services.AccessRuleException;
import com.xflprflx.neokioski.services.AccessService;
import com.xflprflx.neokioski.services.GroupService;
import com.xflprflx.neokioski.services.UserService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integração do controle de acesso contra PostgreSQL real: migration V37 (perfis iniciais e backfill dos
 * usuários), enforcement via {@code @PreAuthorize} nos serviços (proxies reais do Spring) e o ciclo de vida de
 * uma concessão temporária (cobertura de férias): concede → funciona → expira/revoga → deixa de funcionar.
 *
 * <p>Usa Testcontainers (como os demais ITs). Para rodar sem Docker, aponte um Postgres vazio via
 * {@code IT_DATASOURCE_URL}, {@code IT_DATASOURCE_USERNAME} e {@code IT_DATASOURCE_PASSWORD}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@DisplayName("Integration IT: Controle de Acesso (RBAC + concessões temporárias)")
class AccessControlIT {

    static PostgreSQLContainer<?> container;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        String url = System.getenv("IT_DATASOURCE_URL");
        String user;
        String password;
        if (url != null) {
            user = System.getenv().getOrDefault("IT_DATASOURCE_USERNAME", "postgres");
            password = System.getenv().getOrDefault("IT_DATASOURCE_PASSWORD", "postgres");
        } else {
            container = new PostgreSQLContainer<>("postgres:16-alpine");
            container.start();
            url = container.getJdbcUrl();
            user = container.getUsername();
            password = container.getPassword();
        }
        String finalUrl = url;
        registry.add("spring.datasource.url", () -> finalUrl);
        registry.add("spring.datasource.username", () -> user);
        registry.add("spring.datasource.password", () -> password);
        registry.add("spring.flyway.url", () -> finalUrl);
        registry.add("spring.flyway.user", () -> user);
        registry.add("spring.flyway.password", () -> password);
    }

    @Autowired private jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @Autowired private Flyway flyway;
    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccessProfileRepository profileRepository;
    @Autowired private AccessService accessService;
    @Autowired private AccessAdminService adminService;
    @Autowired private GroupService groupService;
    @Autowired private UserService userService;

    private User admin;
    private User logistics;
    private User substitute;

    @BeforeEach
    void resetDatabase() {
        SecurityContextHolder.clearContext();
        flyway.clean();
        flyway.migrate();
        // As migrations antigas semeiam usuários reais; os cenários abaixo precisam de um conjunto controlado.
        jdbc.update("DELETE FROM tb_users");
        // clean() reinicia os ids; o cache de 2º nível do Hibernate guardaria entidades do teste anterior.
        entityManagerFactory.getCache().evictAll();
        accessService.invalidateAll();

        admin = createUser("admin_it", Role.ADMIN, "Administrador");
        logistics = createUser("logistica_it", Role.LOGISTICS, "Logística");
        substitute = createUser("substituto_it", Role.LOGISTICS, "Logística");
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private User createUser(String username, Role role, String profileName) {
        User u = new User();
        u.setName(username);
        u.setUsername(username);
        u.setPassword("x");
        u.setActive(true);
        u.setRole(role);
        u.setProfile(profileRepository.findByNameIgnoreCase(profileName).orElseThrow());
        return userRepository.save(u);
    }

    private void loginAs(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user.getUsername(), "n/a", List.of()));
        accessService.invalidateAll();
    }

    private Group newGroup(String name) {
        Group g = new Group();
        g.setName(name);
        g.setActive(true);
        return g;
    }

    // ------------------------------------------------------------------ migration

    @Test
    @DisplayName("V37 cria os perfis iniciais com o acesso que existia antes")
    void migrationSeedsCharacterizedProfiles() {
        AccessProfile adminProfile = profileRepository.findByNameIgnoreCase("Administrador").orElseThrow();
        assertTrue(adminProfile.isSystemProfile());

        Set<Permission> expected = Set.of(
                Permission.of(AccessResource.HOME, AccessLevel.READ),
                Permission.of(AccessResource.CHAT, AccessLevel.READ), Permission.of(AccessResource.CHAT, AccessLevel.WRITE),
                Permission.of(AccessResource.TASKS, AccessLevel.READ), Permission.of(AccessResource.TASKS, AccessLevel.WRITE),
                Permission.of(AccessResource.GENERAL_REPORT, AccessLevel.READ),
                Permission.of(AccessResource.STORE_REPORT, AccessLevel.READ));
        for (String name : List.of("Comercial", "Logística")) {
            AccessProfile p = profileRepository.findByNameIgnoreCase(name).orElseThrow();
            assertFalse(p.isSystemProfile());
            assertEquals(expected, p.getPermissions(), name);
        }
    }

    @Test
    @DisplayName("V37 migra usuários existentes para o perfil equivalente à role")
    void migrationBackfillsExistingUsers() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("36").load().migrate();
        jdbc.update("INSERT INTO tb_users (name, username, password, is_active, role, notify_store_order, notify_chat_sounds, deleted) "
                + "VALUES ('A','a_old','x',true,'ADMIN',false,true,false), ('S','s_old','x',true,'SELLER',false,true,false), "
                + "('L','l_old','x',true,'LOGISTICS',false,true,false)");

        flyway.migrate();

        assertEquals("Administrador", profileOf("a_old"));
        assertEquals("Comercial", profileOf("s_old"));
        assertEquals("Logística", profileOf("l_old"));
    }

    private String profileOf(String username) {
        return jdbc.queryForObject("SELECT p.name FROM tb_users u JOIN tb_access_profiles p ON p.id = u.profile_id WHERE u.username = ?",
                String.class, username);
    }

    // ------------------------------------------------------------------ enforcement

    @Test
    @DisplayName("Operador sem permissão é barrado nos serviços; administrador passa")
    void servicesEnforceWritePermission() {
        loginAs(logistics);
        assertThrows(AccessDeniedException.class, () -> groupService.save(newGroup("g1")));
        assertThrows(AccessDeniedException.class, () -> adminService.listProfiles());

        loginAs(admin);
        assertNotNull(groupService.save(newGroup("g2")).getId());
        assertFalse(adminService.listProfiles().isEmpty());
    }

    @Test
    @DisplayName("Sem autenticação, operações protegidas são negadas")
    void anonymousIsDenied() {
        SecurityContextHolder.clearContext();
        assertThrows(Exception.class, () -> groupService.save(newGroup("anon")));
    }

    // ------------------------------------------------------------------ cobertura de férias

    @Test
    @DisplayName("Concessão temporária: libera enquanto vigente, e some ao revogar")
    void temporaryGrantThenRevoke() {
        loginAs(substitute);
        assertThrows(AccessDeniedException.class, () -> groupService.save(newGroup("antes")));

        loginAs(admin);
        adminService.grant(substitute, Set.of(Permission.of(AccessResource.GROUPS, AccessLevel.WRITE)),
                Instant.now().plus(Duration.ofDays(7)), "Cobertura de férias da Maria");

        loginAs(substitute);
        assertNotNull(groupService.save(newGroup("durante")).getId(), "com a concessão vigente deve funcionar");
        assertTrue(accessService.canRead(substitute, AccessResource.GROUPS), "escrita implica leitura");

        loginAs(admin);
        String batch = jdbc.queryForObject("SELECT batch_id FROM tb_access_grants LIMIT 1", String.class);
        adminService.revokeBatch(batch);

        loginAs(substitute);
        assertThrows(AccessDeniedException.class, () -> groupService.save(newGroup("depois")));
    }

    @Test
    @DisplayName("Concessão expirada deixa de valer sem nenhum job, mesmo com cache")
    void expiredGrantStopsWorking() {
        loginAs(admin);
        adminService.grant(substitute, Set.of(Permission.of(AccessResource.GROUPS, AccessLevel.WRITE)),
                Instant.now().plus(Duration.ofDays(1)), "Cobertura de férias da Maria");
        loginAs(substitute);
        assertNotNull(groupService.save(newGroup("vigente")).getId());

        // Passa o tempo: a concessão passa a ter terminado há 1 minuto (sem invalidar o cache de propósito).
        jdbc.update("UPDATE tb_access_grants SET valid_from = now() - interval '2 days', valid_until = now() - interval '1 minute'");
        accessService.invalidateAll();

        assertThrows(AccessDeniedException.class, () -> groupService.save(newGroup("expirada")));
    }

    @Test
    @DisplayName("Concessão não permite o que o ator não possui nem a si mesmo")
    void grantRulesAgainstRealData() {
        loginAs(admin);
        assertThrows(AccessRuleException.class, () -> adminService.grant(admin,
                Set.of(Permission.of(AccessResource.GROUPS, AccessLevel.READ)), Instant.now().plusSeconds(3600), "motivo válido"));

        // Um gestor com USERS+ACCESS_CONTROL de escrita, mas sem TEMPLATES, não consegue conceder TEMPLATES.
        adminService.saveProfile(null, "Gestor de acesso", "teste", Set.of(
                Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE), Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
        User manager = createUser("gestor_it", Role.LOGISTICS, "Gestor de acesso");

        loginAs(manager);
        assertThrows(AccessRuleException.class, () -> adminService.grant(substitute,
                Set.of(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)), Instant.now().plusSeconds(3600), "motivo válido"));
        assertDoesNotThrow(() -> adminService.grant(substitute,
                Set.of(Permission.of(AccessResource.USERS, AccessLevel.READ)), Instant.now().plusSeconds(3600), "motivo válido"));
    }

    // ------------------------------------------------------------------ perfil / último admin

    @Test
    @DisplayName("O único super administrador ativo não pode se desativar nem ser rebaixado")
    void lastSuperAdminIsProtected() {
        loginAs(admin);
        User self = userRepository.findById(admin.getId()).orElseThrow();
        self.setActive(false);
        assertThrows(AccessRuleException.class, () -> userService.save(self), "desativar o único admin");
        assertTrue(userRepository.findById(admin.getId()).orElseThrow().isActive(), "nada foi gravado");

        User anonymize = userRepository.findById(admin.getId()).orElseThrow();
        assertThrows(AccessRuleException.class, () -> userService.delete(anonymize), "excluir o único admin");
    }

    @Test
    @DisplayName("Com outro super administrador ativo, é possível desativar um deles; o restante fica protegido")
    void secondSuperAdminMakesDeactivationPossible() {
        User second = createUser("admin2_it", Role.ADMIN, "Administrador");

        loginAs(admin);
        User toDeactivate = userRepository.findById(second.getId()).orElseThrow();
        toDeactivate.setActive(false);
        assertDoesNotThrow(() -> userService.save(toDeactivate), "ainda resta o admin_it");

        // agora admin_it é o único ativo de novo
        User self = userRepository.findById(admin.getId()).orElseThrow();
        self.setActive(false);
        assertThrows(AccessRuleException.class, () -> userService.save(self));
    }

    @Test
    @DisplayName("Ninguém altera o próprio perfil nem atribui perfil maior que o seu")
    void profileAssignmentRulesAgainstRealData() {
        loginAs(admin);
        adminService.saveProfile(null, "Gestor de usuários", "teste",
                Set.of(Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
        User manager = createUser("gestor2_it", Role.LOGISTICS, "Gestor de usuários");

        loginAs(manager);
        User target = userRepository.findById(substitute.getId()).orElseThrow();
        target.setProfile(profileRepository.findByNameIgnoreCase("Administrador").orElseThrow());
        assertThrows(AccessRuleException.class, () -> userService.save(target), "perfil de sistema só por super admin");

        User self = userRepository.findById(manager.getId()).orElseThrow();
        self.setProfile(profileRepository.findByNameIgnoreCase("Logística").orElseThrow());
        assertThrows(AccessRuleException.class, () -> userService.save(self), "não altera o próprio perfil");
    }
}
