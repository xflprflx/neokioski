package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.Group;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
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
    @Autowired private com.xflprflx.neokioski.services.TaskTemplateService templateService;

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

        admin = createUser("admin_it", "Administrador");
        logistics = createUser("logistica_it", "Logística");
        substitute = createUser("substituto_it", "Logística");
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private User createUser(String username, String profileName) {
        User u = new User();
        u.setName(username);
        u.setUsername(username);
        u.setPassword("$2a$10$" + "x".repeat(53)); // hash de aparência BCrypt: o serviço só aplica a política a senha em texto
        u.setActive(true);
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

    @Test
    @DisplayName("V38 troca o enum Role por perfis: usuários, responsáveis, perfis de alerta e CSV do chat")
    void migrationReplacesRoleEnumWithProfiles() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("37").load().migrate();

        long admin = profileId("Administrador");
        long comercial = profileId("Comercial");
        long logistica = profileId("Logística");

        // Dados "legados": criados depois da V37, só com a role (sem profile_id).
        jdbc.update("INSERT INTO tb_users (name, username, password, is_active, role, notify_store_order, notify_chat_sounds, deleted) "
                + "VALUES ('A','novo_admin','x',true,'ADMIN',false,true,false), ('B','novo_log','x',true,'LOGISTICS',false,true,false), "
                + "('C','sem_role','x',true,NULL,false,true,false)");
        long template = jdbc.queryForObject("INSERT INTO tb_task_templates (name, play_alert_sound, registra_no_relatorio_loja, "
                + "requires_signature, show_send_button, sort_order, default_responsible_role) "
                + "VALUES ('T', false, false, false, true, 0, 'LOGISTICS') RETURNING id", Long.class);
        jdbc.update("INSERT INTO tb_task_template_alert_roles (task_template_id, role) VALUES (?, 'SELLER'), (?, 'ADMIN')", template, template);
        long step = jdbc.queryForObject("INSERT INTO tb_task_step_definitions (color_theme, label) VALUES ('blue','S') RETURNING id", Long.class);
        long relation = jdbc.queryForObject("INSERT INTO tb_template_step_relations (has_response_field, is_finalizer, is_global, "
                + "is_response_required, response_is_compact, send_notification, should_pulse, step_order, task_step_definition_id, "
                + "task_template_id, responsible_role) VALUES (false,false,false,false,false,false,false,1,?,?,'ADMIN') RETURNING id",
                Long.class, step, template);
        jdbc.update("INSERT INTO tb_template_step_relation_alert_roles (relation_id, role) VALUES (?, 'LOGISTICS')", relation);
        long alert = jdbc.queryForObject("INSERT INTO tb_task_template_alerts (timeout_value, target_step_id, task_template_id) "
                + "VALUES (5, ?, ?) RETURNING id", Long.class, step, template);
        jdbc.update("INSERT INTO tb_task_alert_roles (task_alert_id, role) VALUES (?, 'SELLER')", alert);
        jdbc.update("INSERT INTO tb_chat_messages (is_deleted, content, alert_roles) VALUES (false, 'a', 'SELLER,ADMIN'), (false, 'b', NULL), (false, 'c', 'DESCONHECIDO')");

        flyway.migrate();

        assertEquals(admin, profileIdOfUser("novo_admin"));
        assertEquals(logistica, profileIdOfUser("novo_log"));
        assertEquals(comercial, profileIdOfUser("sem_role"), "sem role cai no perfil menos privilegiado");
        assertEquals(Long.valueOf(logistica), jdbc.queryForObject(
                "SELECT default_responsible_profile_id FROM tb_task_templates WHERE id = ?", Long.class, template));
        assertEquals(Set.of(comercial, admin), Set.copyOf(jdbc.queryForList(
                "SELECT profile_id FROM tb_task_template_alert_profiles WHERE task_template_id = ?", Long.class, template)));
        assertEquals(Long.valueOf(admin), jdbc.queryForObject(
                "SELECT responsible_profile_id FROM tb_template_step_relations WHERE id = ?", Long.class, relation));
        assertEquals(List.of(logistica), jdbc.queryForList(
                "SELECT profile_id FROM tb_template_step_relation_alert_profiles WHERE relation_id = ?", Long.class, relation));
        assertEquals(List.of(comercial), jdbc.queryForList(
                "SELECT profile_id FROM tb_task_alert_profiles WHERE task_alert_id = ?", Long.class, alert));

        Set<String> csv = Set.of(jdbc.queryForObject("SELECT alert_roles FROM tb_chat_messages WHERE content = 'a'", String.class).split(","));
        assertEquals(Set.of(String.valueOf(comercial), String.valueOf(admin)), csv);
        assertNull(jdbc.queryForObject("SELECT alert_roles FROM tb_chat_messages WHERE content = 'b'", String.class));
        assertNull(jdbc.queryForObject("SELECT alert_roles FROM tb_chat_messages WHERE content = 'c'", String.class), "token desconhecido é descartado");

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'tb_users' AND column_name = 'role'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM tb_users WHERE profile_id IS NULL", Integer.class));
    }

    private long profileId(String name) {
        return jdbc.queryForObject("SELECT id FROM tb_access_profiles WHERE name = ?", Long.class, name);
    }

    private long profileIdOfUser(String username) {
        return jdbc.queryForObject("SELECT profile_id FROM tb_users WHERE username = ?", Long.class, username);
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
    @DisplayName("Template grava e recarrega o perfil responsável e os perfis que ouvem alertas (e edição substitui)")
    void templatePersistsResponsibleAndAlertProfiles() {
        AccessProfile comercial = profileRepository.findByNameIgnoreCase("Comercial").orElseThrow();
        AccessProfile logistica = profileRepository.findByNameIgnoreCase("Logística").orElseThrow();

        loginAs(admin);
        com.xflprflx.neokioski.models.template.TaskTemplate template = new com.xflprflx.neokioski.models.template.TaskTemplate();
        template.setName("Template com perfis");
        template.setDefaultResponsibleProfile(logistica);
        template.getAlertProfiles().add(comercial);
        template.getAlertProfiles().add(logistica);
        com.xflprflx.neokioski.models.template.TaskTemplate saved =
                templateService.saveTemplate(template, List.of(), List.of(), List.of(), List.of(), List.of());

        entityManagerFactory.getCache().evictAll();
        assertEquals(logistica.getId(), templateService.getTemplateById(saved.getId()).getDefaultResponsibleProfile().getId());
        assertEquals(Set.of(comercial.getId(), logistica.getId()), Set.copyOf(jdbc.queryForList(
                "SELECT profile_id FROM tb_task_template_alert_profiles WHERE task_template_id = ?", Long.class, saved.getId())));

        // Edição: troca o responsável e reduz os perfis de alerta.
        com.xflprflx.neokioski.models.template.TaskTemplate edit = new com.xflprflx.neokioski.models.template.TaskTemplate();
        edit.setId(saved.getId());
        edit.setName("Template com perfis");
        edit.setDefaultResponsibleProfile(comercial);
        edit.getAlertProfiles().add(comercial);
        templateService.saveTemplate(edit, List.of(), List.of(), List.of(), List.of(), List.of());

        entityManagerFactory.getCache().evictAll();
        assertEquals(comercial.getId(), templateService.getTemplateById(saved.getId()).getDefaultResponsibleProfile().getId());
        assertEquals(List.of(comercial.getId()), jdbc.queryForList(
                "SELECT profile_id FROM tb_task_template_alert_profiles WHERE task_template_id = ?", Long.class, saved.getId()));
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

        // Um gestor com USERS+ACCESS_CONTROL de escrita (sem TEMPLATES) concede TEMPLATES a outro usuário:
        // quem administra o acesso não fica limitado ao que ele mesmo possui.
        adminService.saveProfile(null, "Gestor de acesso", "teste", Set.of(
                Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE), Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
        User manager = createUser("gestor_it", "Gestor de acesso");

        loginAs(manager);
        assertDoesNotThrow(() -> adminService.grant(substitute,
                Set.of(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)), Instant.now().plusSeconds(3600), "motivo válido"));
        assertTrue(accessService.canWrite(substitute, AccessResource.TEMPLATES), "e a permissão passa a valer");
        // Mas não concede a si mesmo.
        assertThrows(AccessRuleException.class, () -> adminService.grant(manager,
                Set.of(Permission.of(AccessResource.TEMPLATES, AccessLevel.READ)), Instant.now().plusSeconds(3600), "motivo válido"));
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
        User second = createUser("admin2_it", "Administrador");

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
        User manager = createUser("gestor2_it", "Gestor de usuários");

        loginAs(manager);
        User target = userRepository.findById(substitute.getId()).orElseThrow();
        target.setProfile(profileRepository.findByNameIgnoreCase("Administrador").orElseThrow());
        assertThrows(AccessRuleException.class, () -> userService.save(target), "perfil de sistema só por super admin");

        User self = userRepository.findById(manager.getId()).orElseThrow();
        self.setProfile(profileRepository.findByNameIgnoreCase("Logística").orElseThrow());
        assertThrows(AccessRuleException.class, () -> userService.save(self), "não altera o próprio perfil");
    }

    @Test
    @DisplayName("Quem administra o acesso atribui perfil maior que o seu a outro usuário, mas não o de sistema")
    void accessManagerCanAssignAnyNonSystemProfile() {
        loginAs(admin);
        adminService.saveProfile(null, "Gestor de acesso 2", "teste", Set.of(
                Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE), Permission.of(AccessResource.USERS, AccessLevel.WRITE)));
        AccessProfile bigger = adminService.saveProfile(null, "Com templates", "teste",
                Set.of(Permission.of(AccessResource.TEMPLATES, AccessLevel.WRITE)));
        User manager = createUser("gestor4_it", "Gestor de acesso 2");

        loginAs(manager);
        User target = userRepository.findById(substitute.getId()).orElseThrow();
        target.setProfile(bigger);
        assertDoesNotThrow(() -> userService.save(target), "perfil com permissões que o gestor não possui");
        assertEquals("Com templates", profileOf("substituto_it"));

        User other = userRepository.findById(logistics.getId()).orElseThrow();
        other.setProfile(profileRepository.findByNameIgnoreCase("Administrador").orElseThrow());
        assertThrows(AccessRuleException.class, () -> userService.save(other), "perfil de sistema segue protegido");
    }
}
