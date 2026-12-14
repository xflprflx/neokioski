package com.xflprflx.neokioski.security;

import com.vaadin.flow.spring.security.VaadinSecurityConfigurer;
import com.xflprflx.neokioski.repositories.UserRepository;
import com.xflprflx.neokioski.ui.views.LoginView;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Configuração de segurança global da aplicação.
 * Utiliza o Spring Security em conjunto com a integração para Vaadin.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    // Política única, usada tanto pelo DSL de cabeçalhos quanto pelo filtro eager abaixo (evita divergência).
    static final String CSP = "frame-ancestors 'self'; base-uri 'self'; object-src 'none'; form-action 'self'";
    static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=()";
    static final long HSTS_MAX_AGE_SECONDS = 31_536_000L;

    /**
     * Grava os cabeçalhos de segurança no <b>início</b> da requisição.
     *
     * <p>O gravador padrão do Spring Security escreve os cabeçalhos quando a resposta é "commitada" e, nas respostas
     * 200 servidas pelo Vaadin/recursos estáticos (inclusive a página de login), isso não acontece. Gravando antes,
     * todas as respostas saem protegidas. O gravador do Spring continua ativo e não duplica: ele só escreve um
     * cabeçalho que ainda não exista.
     */
    static class EagerSecurityHeadersFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            response.setHeader("X-Frame-Options", "SAMEORIGIN");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Content-Security-Policy", CSP);
            response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
            response.setHeader("Permissions-Policy", PERMISSIONS_POLICY);
            if (request.isSecure()) { // HSTS só vale em HTTPS (atrás do nginx, via X-Forwarded-Proto)
                response.setHeader("Strict-Transport-Security", "max-age=" + HSTS_MAX_AGE_SECONDS);
            }
            chain.doFilter(request, response);
        }
    }

    /**
     * Configura a cadeia de filtros de segurança (Security Filter Chain) e
     * integra com o Vaadin.
     *
     * @param http O construtor de segurança HTTP do Spring.
     * @return A cadeia construída contendo as permissões e restrições.
     * @throws Exception Em caso de erro na configuração das rotas de segurança.
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SessionRegistry sessionRegistry,
                                           LoginAttemptService loginAttempts) throws Exception {
        /*
         * Acesso público somente aos arquivos estáticos de áudio (/sounds/**). Todo o resto exige autenticação.
         * (Não há console H2 em runtime: o H2 é dependência apenas de teste, então não existe rota liberada para ele.)
         */
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/sounds/**").permitAll());

        /*
         * Cabeçalhos de segurança. Todos são seguros para o Vaadin (não restringem script-src, que o framework
         * precisa de inline/eval):
         *  - X-Frame-Options SAMEORIGIN + CSP frame-ancestors: impede a página de ser embutida por outros sites;
         *  - CSP base-uri/object-src/form-action: bloqueia <base> injetado, plugins e envio de formulário a terceiros;
         *  - HSTS: o Spring só o envia em requisições seguras (atrás do nginx, via X-Forwarded-Proto);
         *  - nosniff, Referrer-Policy e Permissions-Policy: reduzem vazamento e recursos de navegador desnecessários.
         */
        http.headers(headers -> headers
                .frameOptions(frame -> frame.sameOrigin())
                .contentTypeOptions(Customizer.withDefaults())
                .httpStrictTransportSecurity(hsts -> hsts.maxAgeInSeconds(HSTS_MAX_AGE_SECONDS).includeSubDomains(false))
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .permissionsPolicyHeader(permissions -> permissions.policy(PERMISSIONS_POLICY))
                .contentSecurityPolicy(csp -> csp.policyDirectives(CSP)));
        http.addFilterBefore(new EagerSecurityHeadersFilter(), HeaderWriterFilter.class);

        /*
         * Força bruta: IPs com muitas falhas não conseguem nem enviar o formulário de login.
         */
        http.addFilterBefore(new LoginThrottleFilter(loginAttempts), UsernamePasswordAuthenticationFilter.class);

        /*
         * Registro de sessões (sem limite por usuário): permite encerrar as sessões de quem foi desativado,
         * excluído ou teve a senha redefinida (UserSessionService). Sessão expirada volta ao login.
         */
        http.sessionManagement(session -> session.sessionConcurrency(concurrency -> concurrency
                .maximumSessions(-1)
                .sessionRegistry(sessionRegistry)
                .expiredUrl("/login")));

        /*
         * Mágica do Vaadin: Integra o Vaadin ao Spring Security avisando qual
         * será a página de visualização oficial para a realização de login (LoginView.class).
         * Essa configuração configura implicitamente o restante do tráfego para exigir autenticação.
         */
        http.with(VaadinSecurityConfigurer.vaadin(), vaadin -> vaadin
                .loginView(LoginView.class));

        /*
         * Constrói e finaliza a configuração da cadeia de segurança (SecurityFilterChain).
         */
        return http.build();
    }

    /**
     * Serviço responsável por buscar os usuários armazenados no banco de dados
     * durante o processo de tentativa de login (autenticação).
     *
     * @param userRepository Repositório de dados onde os usuários estão armazenados.
     * @return A implementação funcional de {@link UserDetailsService} contendo a lógica de busca.
     */
    @Bean
    public UserDetailsService userDetailsService(UserRepository userRepository, LoginAttemptService loginAttempts) {
        /*
         * Retorna uma função lambda que pesquisa o usuário pelo nome de login.
         * Mapeia a entidade do domínio para o objeto de User do Spring Security.
         * Define a role e o status (desabilitado se isActive for falso ou se estiver deletado).
         * Caso contrário, lança UsernameNotFoundException sinalizando falha.
         */
        return username -> userRepository.findByUsername(username)
                .filter(u -> !u.isDeleted()) // <--- Adicionado: Ignora o usuário se estiver marcado como deletado
                .map(u -> User.builder()
                        .username(u.getUsername())
                        .password(u.getPassword())
                        .authorities("ROLE_USER") // o acesso real vem do perfil (AccessService); aqui basta estar autenticado
                        .disabled(!u.isActive())
                        .accountLocked(loginAttempts.isUsernameLocked(u.getUsername()))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Usuário não encontrado ou desativado."));
    }

    /** Registro das sessões autenticadas (base do {@link UserSessionService}). */
    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /** Publica o fim das sessões HTTP para o registro não acumular sessões já encerradas. */
    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    /**
     * Define a utilização do algoritmo BCrypt como o codificador (encoder) oficial
     * para o hash de senhas no sistema.
     *
     * @return Uma instância de {@link PasswordEncoder} configurada como {@link BCryptPasswordEncoder}.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        /*
         * Cria e retorna o encoder responsável pela criptografia segura.
         */
        return new BCryptPasswordEncoder();
    }
}
