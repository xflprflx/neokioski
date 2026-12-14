package com.xflprflx.neokioski.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Cookie de sessão no perfil de produção")
class ProdSessionCookieConfigTest {

    @Test
    @DisplayName("application-prod.yml exige cookie Secure, HttpOnly e SameSite=Lax")
    void productionSessionCookieIsHardened() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-prod.yml"));
        Properties props = yaml.getObject();

        assertEquals("true", props.getProperty("server.servlet.session.cookie.secure"));
        assertEquals("true", props.getProperty("server.servlet.session.cookie.http-only"));
        assertEquals("lax", props.getProperty("server.servlet.session.cookie.same-site"));
    }
}
