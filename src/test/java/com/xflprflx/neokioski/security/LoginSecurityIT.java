package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Login de verdade (formulário POST /login) contra PostgreSQL: bloqueio por usuário e por IP, reinício do contador e
 * encerramento de sessões. Mesmo esquema de banco dos demais ITs (Testcontainers ou {@code IT_DATASOURCE_URL}).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@DisplayName("Integration IT: login — força bruta, bloqueio e sessões")
class LoginSecurityIT {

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

    private static final String GOOD = "Senha-Correta#2026";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private AccessProfileRepository profileRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private SessionRegistry sessionRegistry;
    @Autowired private UserSessionService userSessionService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String newUser() {
        String username = "login_" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setName(username);
        u.setUsername(username);
        u.setPassword(passwordEncoder.encode(GOOD));
        u.setActive(true);
        u.setProfile(profileRepository.findByNameIgnoreCase("Comercial").orElseThrow());
        userRepository.save(u);
        return username;
    }

    private static RequestPostProcessor fromIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private MvcResult login(String username, String password, String ip) throws Exception {
        return mockMvc.perform(post("/login").param("username", username).param("password", password)
                .with(csrf()).with(fromIp(ip))).andReturn();
    }

    private static boolean failed(MvcResult result) {
        String redirect = result.getResponse().getRedirectedUrl();
        return redirect != null && redirect.contains("error");
    }

    @Test
    @DisplayName("Credenciais corretas entram")
    void validLoginSucceeds() throws Exception {
        MvcResult result = login(newUser(), GOOD, "198.51.100.10");
        assertFalse(failed(result), "esperava sucesso, redirecionou para " + result.getResponse().getRedirectedUrl());
        assertEquals(302, result.getResponse().getStatus());
    }

    @Test
    @DisplayName("Após 5 senhas erradas a conta fica bloqueada: nem a senha CORRETA entra")
    void accountLocksAfterRepeatedFailures() throws Exception {
        String user = newUser();
        for (int i = 0; i < 5; i++) {
            assertTrue(failed(login(user, "errada-" + i, "198.51.100.20")), "tentativa " + i);
        }
        assertTrue(failed(login(user, GOOD, "198.51.100.21")), "conta bloqueada, mesmo de outro IP");

        // outro usuário não é afetado
        assertFalse(failed(login(newUser(), GOOD, "198.51.100.22")));
    }

    @Test
    @DisplayName("Login bem-sucedido zera o contador de falhas")
    void successResetsCounter() throws Exception {
        String user = newUser();
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 4; i++) {
                assertTrue(failed(login(user, "errada", "198.51.100.30")));
            }
            assertFalse(failed(login(user, GOOD, "198.51.100.30")), "rodada " + round + ": 4 falhas não bloqueiam");
        }
    }

    @Test
    @DisplayName("Mesma resposta para usuário inexistente (não revela se a conta existe)")
    void unknownUserLooksLikeWrongPassword() throws Exception {
        MvcResult unknown = login("nao_existe_" + UUID.randomUUID(), "qualquer", "198.51.100.40");
        MvcResult wrong = login(newUser(), "errada", "198.51.100.41");
        assertEquals(wrong.getResponse().getRedirectedUrl(), unknown.getResponse().getRedirectedUrl());
    }

    @Test
    @DisplayName("IP com 20 falhas é bloqueado, mesmo com credenciais corretas de qualquer usuário")
    void ipLocksAfterManyFailures() throws Exception {
        String ip = "203.0.113." + (50 + (int) (Math.random() * 100));
        for (int i = 0; i < 20; i++) {
            assertTrue(failed(login("spray_" + UUID.randomUUID(), "x", ip)));
        }
        assertTrue(failed(login(newUser(), GOOD, ip)), "IP bloqueado: o formulário nem é processado");
        assertFalse(failed(login(newUser(), GOOD, "198.51.100.99")), "outro IP segue normal");
    }

    @Test
    @DisplayName("Sessão aberta é registrada e, ao encerrar as sessões do usuário, volta ao login")
    void expiringSessionsForcesRelogin() throws Exception {
        String user = newUser();
        MvcResult result = login(user, GOOD, "198.51.100.60");
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session, "o login deve criar sessão");
        assertTrue(sessionRegistry.getAllPrincipals().stream()
                .anyMatch(p -> p instanceof org.springframework.security.core.userdetails.UserDetails d && d.getUsername().equals(user)),
                "a sessão deve estar no registro");

        assertEquals(1, userSessionService.expireSessions(user));

        MvcResult after = mockMvc.perform(get("/qualquer-caminho").session(session)).andReturn();
        assertEquals(302, after.getResponse().getStatus());
        assertTrue(after.getResponse().getRedirectedUrl().contains("/login"), after.getResponse().getRedirectedUrl());
    }
}
