package com.xflprflx.neokioski.security;

import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declara o recurso e o nível de acesso exigidos para abrir uma view. Verificado a cada navegação
 * por {@link AccessRouteGuard}. Deve ser usada junto de {@code @PermitAll} (exige apenas login no Vaadin).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RequiresAccess {
    AccessResource value();

    AccessLevel level() default AccessLevel.READ;
}
