package com.xflprflx.neokioski.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Cabeçalhos de segurança e rotas públicas. Mesmo esquema de banco dos demais ITs: Testcontainers, ou um
 * Postgres vazio via {@code IT_DATASOURCE_URL}/{@code IT_DATASOURCE_USERNAME}/{@code IT_DATASOURCE_PASSWORD}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@DisplayName("Integration IT: cabeçalhos de segurança e rotas públicas")
class SecurityHeadersIT {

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

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Respostas HTTPS saem com todos os cabeçalhos de segurança, uma vez cada, e HSTS sem includeSubDomains")
    void secureResponsesCarrySecurityHeaders() throws Exception {
        // Caminho respondido pela própria cadeia de segurança (redireciona ao login); páginas servidas pelo Vaadin
        // não são alcançáveis via MockMvc (encaminham para um servlet que ele não tem) e foram validadas com curl real.
        MvcResult result = mockMvc.perform(get("/qualquer-caminho-protegido").secure(true)).andReturn();

        assertEquals("SAMEORIGIN", single(result, "X-Frame-Options"));
        assertEquals("nosniff", single(result, "X-Content-Type-Options"));
        assertEquals("strict-origin-when-cross-origin", single(result, "Referrer-Policy"));
        assertEquals("camera=(), microphone=(), geolocation=(), payment=()", single(result, "Permissions-Policy"));
        String csp = single(result, "Content-Security-Policy");
        assertTrue(csp.contains("frame-ancestors 'self'"), csp);
        assertTrue(csp.contains("object-src 'none'"), csp);
        assertTrue(csp.contains("base-uri 'self'"), csp);
        assertTrue(csp.contains("form-action 'self'"), csp);
        assertFalse(csp.contains("script-src"), "o Vaadin precisa de inline/eval: não restringimos script-src");
        assertEquals("max-age=31536000", single(result, "Strict-Transport-Security"));
    }

    @Test
    @DisplayName("HSTS só é enviado em HTTPS (nunca em HTTP puro)")
    void hstsOnlyOverHttps() throws Exception {
        MvcResult insecure = mockMvc.perform(get("/qualquer-caminho-protegido")).andReturn();
        assertNull(insecure.getResponse().getHeader("Strict-Transport-Security"));
        assertEquals("nosniff", single(insecure, "X-Content-Type-Options"), "os demais cabeçalhos valem em HTTP também");
    }

    @Test
    @DisplayName("Console H2 não existe como rota pública: sem login, não responde 200 nem 404")
    void h2ConsoleIsNotPublic() throws Exception {
        MvcResult result = mockMvc.perform(get("/h2-console/")).andReturn();
        int status = result.getResponse().getStatus();
        assertTrue(status == 302 || status == 401 || status == 403,
                "esperava redirecionamento/bloqueio de autenticação, veio " + status);
    }

    private static String single(MvcResult result, String header) {
        var values = result.getResponse().getHeaders(header);
        assertEquals(1, values.size(), header + " deve aparecer exatamente 1x, veio " + values);
        return values.get(0);
    }
}
