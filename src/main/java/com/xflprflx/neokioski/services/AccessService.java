package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessGrant;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.models.enums.Role;
import com.xflprflx.neokioski.repositories.AccessGrantRepository;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import com.xflprflx.neokioski.repositories.UserRepository;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ponto único de decisão do controle de acesso.
 *
 * <p>Permissão efetiva = permissões do perfil do usuário ∪ concessões temporárias vigentes.
 * {@code WRITE} implica {@code READ}. O perfil de sistema (super administrador) tem tudo.
 * A vigência das concessões é avaliada no momento da decisão (nunca por job), e o resultado fica em
 * cache curto que expira, no máximo, no instante em que a próxima concessão vence.
 */
@Service
public class AccessService {

    static final long CACHE_TTL_MILLIS = 15_000;

    private final AccessProfileRepository profileRepository;
    private final AccessGrantRepository grantRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final ConcurrentHashMap<Long, Snapshot> cache = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public AccessService(AccessProfileRepository profileRepository,
                         AccessGrantRepository grantRepository,
                         UserRepository userRepository) {
        this(profileRepository, grantRepository, userRepository, Clock.systemUTC());
    }

    AccessService(AccessProfileRepository profileRepository,
                  AccessGrantRepository grantRepository,
                  UserRepository userRepository,
                  Clock clock) {
        this.profileRepository = profileRepository;
        this.grantRepository = grantRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    /** Resultado calculado das permissões de um usuário num instante. */
    public record Snapshot(boolean superAdmin, Set<Permission> profilePermissions,
                           Set<Permission> grantedPermissions, Instant expiresAt) {

        public Set<Permission> effective() {
            Set<Permission> all = new HashSet<>(profilePermissions);
            all.addAll(grantedPermissions);
            return all;
        }
    }

    // ------------------------------------------------------------------ decisões

    public boolean can(User user, AccessResource resource, AccessLevel level) {
        if (user == null || resource == null || level == null) return false;
        Snapshot snapshot = snapshot(user);
        if (snapshot.superAdmin()) return true;
        return holds(snapshot.effective(), resource, level);
    }

    public boolean canRead(User user, AccessResource resource) {
        return can(user, resource, AccessLevel.READ);
    }

    public boolean canWrite(User user, AccessResource resource) {
        return can(user, resource, AccessLevel.WRITE);
    }

    /** Decisão para o usuário autenticado na requisição atual (falso se não houver). */
    public boolean canCurrent(AccessResource resource, AccessLevel level) {
        return currentUser().map(u -> can(u, resource, level)).orElse(false);
    }

    // Usados em expressões SpEL de @PreAuthorize (nomes de enum inválidos falham fechado).
    public boolean canRead(String resource) {
        return canCurrent(AccessResource.valueOf(resource), AccessLevel.READ);
    }

    public boolean canWrite(String resource) {
        return canCurrent(AccessResource.valueOf(resource), AccessLevel.WRITE);
    }

    /** Permissões efetivas (perfil + concessões vigentes) do usuário. Super admin recebe todas. */
    public Set<Permission> effectivePermissions(User user) {
        Snapshot snapshot = snapshot(user);
        return snapshot.superAdmin() ? allPermissions() : withImpliedRead(snapshot.effective());
    }

    /** Somente as permissões permanentes do perfil (base do que o usuário pode delegar). */
    public Set<Permission> profilePermissions(User user) {
        Snapshot snapshot = snapshot(user);
        return snapshot.superAdmin() ? allPermissions() : withImpliedRead(snapshot.profilePermissions());
    }

    public boolean isSuperAdmin(User user) {
        return user != null && snapshot(user).superAdmin();
    }

    /** Todas as permissões configuráveis do catálogo. */
    public static Set<Permission> allPermissions() {
        Set<Permission> all = new HashSet<>();
        for (AccessResource resource : AccessResource.values()) {
            all.add(Permission.of(resource, AccessLevel.READ));
            if (resource.supportsWrite()) {
                all.add(Permission.of(resource, AccessLevel.WRITE));
            }
        }
        return all;
    }

    // ------------------------------------------------------------------ atribuição de perfis

    /**
     * Um ator só atribui perfis cujas permissões ele próprio possui de forma permanente; o perfil de sistema
     * (super administrador) só pode ser atribuído por outro super administrador.
     */
    public boolean canAssignProfile(User actor, AccessProfile target) {
        if (actor == null || target == null) return false;
        if (isSuperAdmin(actor)) return true;
        AccessProfile fresh = target.getId() == null ? target
                : profileRepository.findById(target.getId()).orElse(target);
        if (fresh.isSystemProfile()) return false;
        return profilePermissions(actor).containsAll(withImpliedRead(fresh.getPermissions()));
    }

    /** Perfis que o ator pode atribuir a usuários, em ordem alfabética. */
    public java.util.List<AccessProfile> assignableProfiles(User actor) {
        return profileRepository.findAll().stream()
                .filter(profile -> canAssignProfile(actor, profile))
                .sorted(java.util.Comparator.comparing(AccessProfile::getName, String.CASE_INSENSITIVE_ORDER))
                .collect(java.util.stream.Collectors.toList());
    }

    // ------------------------------------------------------------------ usuário atual

    public Optional<User> currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return userRepository.findByUsername(auth.getName()).filter(u -> !u.isDeleted() && u.isActive());
    }

    // ------------------------------------------------------------------ cache

    public void invalidateAll() {
        cache.clear();
    }

    public void invalidate(Long userId) {
        if (userId != null) cache.remove(userId);
    }

    Snapshot snapshot(User user) {
        Instant now = clock.instant();
        Long id = user.getId();
        if (id == null) {
            return compute(user, now);
        }
        Snapshot cached = cache.get(id);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached;
        }
        Snapshot fresh = compute(user, now);
        cache.put(id, fresh);
        return fresh;
    }

    private Snapshot compute(User user, Instant now) {
        Instant expiresAt = now.plusMillis(CACHE_TTL_MILLIS);
        AccessProfile profile = resolveProfile(user);
        boolean superAdmin = profile != null ? profile.isSystemProfile() : user.getRole() == Role.ADMIN;
        Set<Permission> profilePermissions = profile != null ? new HashSet<>(profile.getPermissions()) : new HashSet<>();

        Set<Permission> granted = new HashSet<>();
        if (user.getId() != null) {
            for (AccessGrant grant : grantRepository.findActiveByUser(user.getId(), now)) {
                granted.add(Permission.of(grant.getResource(), grant.getLevel()));
                if (grant.getValidUntil().isBefore(expiresAt)) {
                    expiresAt = grant.getValidUntil();
                }
            }
        }
        return new Snapshot(superAdmin, profilePermissions, granted, expiresAt);
    }

    /** Recarrega o perfil do banco (sempre fresco) ou, para dados legados, deduz pela função operacional. */
    private AccessProfile resolveProfile(User user) {
        if (user.getProfile() != null && user.getProfile().getId() != null) {
            return profileRepository.findById(user.getProfile().getId()).orElse(user.getProfile());
        }
        if (user.getProfile() != null) {
            return user.getProfile();
        }
        if (user.getRole() == null) {
            return null;
        }
        String name = switch (user.getRole()) {
            case ADMIN -> "Administrador";
            case SELLER -> "Comercial";
            case LOGISTICS -> "Logística";
        };
        return profileRepository.findByNameIgnoreCase(name).orElse(null);
    }

    private static boolean holds(Set<Permission> permissions, AccessResource resource, AccessLevel level) {
        if (permissions.contains(Permission.of(resource, level))) return true;
        // Escrita implica leitura.
        return level == AccessLevel.READ && permissions.contains(Permission.of(resource, AccessLevel.WRITE));
    }

    /** Normaliza um conjunto: escrita sempre acompanha leitura. */
    public static Set<Permission> withImpliedRead(Set<Permission> permissions) {
        Set<Permission> normalized = new HashSet<>(permissions);
        for (Permission p : permissions) {
            if (p.getLevel() == AccessLevel.WRITE) {
                normalized.add(Permission.of(p.getResource(), AccessLevel.READ));
            }
        }
        return normalized;
    }
}
