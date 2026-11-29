package com.xflprflx.neokioski.support;

import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;

import java.util.Set;

/**
 * Perfis de acesso prontos para testes unitários (não persistidos), equivalentes aos perfis iniciais.
 */
public final class TestProfiles {

    private TestProfiles() {
    }

    public static AccessProfile admin() {
        return profile(1L, "Administrador", true, Set.of());
    }

    public static AccessProfile seller() {
        return profile(2L, "Comercial", false, Set.of(
                Permission.of(AccessResource.CHAT, AccessLevel.READ), Permission.of(AccessResource.CHAT, AccessLevel.WRITE)));
    }

    public static AccessProfile logistics() {
        return profile(3L, "Logística", false, Set.of(Permission.of(AccessResource.CHAT, AccessLevel.READ)));
    }

    public static AccessProfile profile(Long id, String name, boolean system, Set<Permission> permissions) {
        AccessProfile p = new AccessProfile();
        p.setId(id);
        p.setName(name);
        p.setSystemProfile(system);
        p.setPermissions(permissions);
        return p;
    }
}
