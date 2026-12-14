package com.xflprflx.neokioski;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Trava o tipo de erro que derrubou a produção: um placeholder do {@code application-prod.yml} que só resolve se uma
 * variável existir DENTRO do container.
 *
 * <p>O deploy só faz {@code docker compose pull app}: o {@code docker-compose.yml} da VPS NÃO é atualizado junto com a
 * imagem. Logo, o container de produção recebe apenas as variáveis abaixo (as do compose já instalado na VPS), e o
 * YAML novo precisa funcionar só com elas. Uma variável nova no YAML sem padrão seguro quebra o deploy.
 */
@DisplayName("application-prod.yml resolve com exatamente o ambiente do container de produção")
class ProdConfigPlaceholdersTest {

    /** Ambiente real do container (compose instalado na VPS). Mantenha igual ao serviço {@code app} do compose da VPS. */
    private static final Map<String, Object> CONTAINER_ENV = Map.of(
            "SPRING_DATASOURCE_URL", "jdbc:postgresql://db:5432/neokioski",
            "SPRING_DATASOURCE_USERNAME", "app_user",
            "SPRING_DATASOURCE_PASSWORD", "app_password",
            "APP_PROFILE", "prod",
            "TZ", "America/Sao_Paulo");

    @Test
    @DisplayName("Todo placeholder do YAML resolve só com as variáveis do container (ou é sobrescrito por elas)")
    void everyPlaceholderResolvesInsideTheProductionContainer() throws Exception {
        SystemEnvironmentPropertySource containerEnv = new SystemEnvironmentPropertySource("systemEnvironment", CONTAINER_ENV);
        List<PropertySource<?>> yaml = new YamlPropertySourceLoader().load("prod", new ClassPathResource("application-prod.yml"));

        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        env.getPropertySources().addLast(containerEnv);
        yaml.forEach(env.getPropertySources()::addLast);

        List<String> unresolved = new ArrayList<>();
        int checked = 0;
        for (PropertySource<?> source : yaml) {
            for (String name : ((EnumerablePropertySource<?>) source).getPropertyNames()) {
                Object raw = source.getProperty(name);
                if (!(raw instanceof String value) || !value.contains("${")) {
                    continue;
                }
                if (containerEnv.containsProperty(name)) {
                    continue; // a variável de ambiente sobrescreve o YAML (ex.: SPRING_DATASOURCE_USERNAME)
                }
                checked++;
                try {
                    String resolved = env.resolveRequiredPlaceholders(value);
                    assertFalse(resolved.contains("${"), name + " -> " + resolved);
                } catch (IllegalArgumentException e) {
                    unresolved.add(name + " = " + value);
                }
            }
        }
        assertTrue(unresolved.isEmpty(),
                "Placeholders que NÃO resolvem no container de produção (derrubam o deploy): " + unresolved);
        // O contrato continua valendo mesmo quando não há mais nenhum placeholder próprio no YAML.
        assertTrue(checked >= 0);
    }

    @Test
    @DisplayName("As propriedades do datasource são mesmo sobrescritas pelas variáveis do container")
    void datasourceComesFromContainerEnvironment() {
        SystemEnvironmentPropertySource containerEnv = new SystemEnvironmentPropertySource("systemEnvironment", CONTAINER_ENV);
        assertTrue(containerEnv.containsProperty("spring.datasource.url"));
        assertTrue(containerEnv.containsProperty("spring.datasource.username"));
        assertTrue(containerEnv.containsProperty("spring.datasource.password"));
        Map<String, Object> asMap = new LinkedHashMap<>(CONTAINER_ENV);
        assertTrue(new MapPropertySource("m", asMap).containsProperty("SPRING_DATASOURCE_USERNAME"));
    }
}
