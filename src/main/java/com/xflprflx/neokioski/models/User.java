package com.xflprflx.neokioski.models;

import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.enums.Role;
import jakarta.persistence.*;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Entidade que representa um usuário do sistema, com credenciais e papéis de acesso.
 */
@Entity
@Table(name = "tb_users")
@Cache(usage = org.hibernate.annotations.CacheConcurrencyStrategy.READ_WRITE)
@BatchSize(size = 100)
@SQLDelete(sql = "UPDATE tb_users SET deleted = true WHERE id = ?")
@FilterDef(name = "deletedUserFilter", parameters = @ParamDef(name = "isDeleted", type = Boolean.class))
@Filter(name = "deletedUserFilter", condition = "deleted = :isDeleted")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;
    @Column(nullable = false, unique = true)
    private String username;
    @Column(nullable = false)
    private String password;
    private boolean isActive;
    @Enumerated(EnumType.STRING)
    private Role role;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "profile_id")
    private AccessProfile profile;

    private boolean notifyStoreOrder;
    private boolean notifyChatSounds = true;
    private LocalDateTime lastSeen;
    private boolean deleted = false;

    @ManyToMany(mappedBy = "users")
    private Set<Group> groups = new HashSet<>();

    public User() {
    }

    public boolean isNotifyStoreOrder() {
        return notifyStoreOrder;
    }

    public void setNotifyStoreOrder(boolean notifyStoreOrder) {
        this.notifyStoreOrder = notifyStoreOrder;
    }

    public boolean isNotifyChatSounds() {
        return notifyChatSounds;
    }

    public void setNotifyChatSounds(boolean notifyChatSounds) {
        this.notifyChatSounds = notifyChatSounds;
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

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public boolean isActive() {
        return isActive;
    }

    public void setActive(boolean active) {
        isActive = active;
    }

    public AccessProfile getProfile() {
        return profile;
    }

    public void setProfile(AccessProfile profile) {
        this.profile = profile;
    }

    /**
     * Super administrador: possui o perfil de sistema (todas as permissões). Enquanto o usuário não
     * tiver perfil associado (dados legados), cai para a função operacional ADMIN.
     */
    public boolean isSuperAdmin() {
        if (profile != null) {
            return profile.isSystemProfile();
        }
        return role == Role.ADMIN;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public Set<Group> getGroups() {
        return groups;
    }

    public void setGroups(Set<Group> groups) {
        this.groups = groups;
    }
    
    public LocalDateTime getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(LocalDateTime lastSeen) {
        this.lastSeen = lastSeen;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof User)) return false;
        User user = (User) o;
        return id != null && id.equals(user.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
