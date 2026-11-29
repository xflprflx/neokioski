package com.xflprflx.neokioski.models.access;

import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.util.Objects;

/**
 * Par (recurso, nível) que representa uma permissão. Usado como valor embutido nos perfis.
 */
@Embeddable
public class Permission {

    @Enumerated(EnumType.STRING)
    @Column(name = "resource", nullable = false, length = 50)
    private AccessResource resource;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_level", nullable = false, length = 10)
    private AccessLevel level;

    protected Permission() {
    }

    public Permission(AccessResource resource, AccessLevel level) {
        this.resource = Objects.requireNonNull(resource);
        this.level = Objects.requireNonNull(level);
    }

    public static Permission of(AccessResource resource, AccessLevel level) {
        return new Permission(resource, level);
    }

    public AccessResource getResource() {
        return resource;
    }

    public AccessLevel getLevel() {
        return level;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Permission other)) return false;
        return resource == other.resource && level == other.level;
    }

    @Override
    public int hashCode() {
        return Objects.hash(resource, level);
    }

    @Override
    public String toString() {
        return resource + ":" + level;
    }
}
