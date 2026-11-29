package com.xflprflx.neokioski.models.access;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

/**
 * Perfil de acesso: conjunto nomeado de permissões (recurso + nível). O perfil marcado como
 * {@code systemProfile} é o super administrador: possui todas as permissões (inclusive as de recursos
 * futuros) e não pode ser editado nem excluído.
 */
@Entity
@Table(name = "tb_access_profiles")
public class AccessProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(length = 255)
    private String description;

    @Column(name = "system_profile", nullable = false)
    private boolean systemProfile;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tb_access_profile_permissions", joinColumns = @JoinColumn(name = "profile_id"))
    private Set<Permission> permissions = new HashSet<>();

    public AccessProfile() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isSystemProfile() {
        return systemProfile;
    }

    public void setSystemProfile(boolean systemProfile) {
        this.systemProfile = systemProfile;
    }

    public Set<Permission> getPermissions() {
        return permissions;
    }

    public void setPermissions(Set<Permission> permissions) {
        this.permissions = permissions != null ? new HashSet<>(permissions) : new HashSet<>();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AccessProfile other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}
