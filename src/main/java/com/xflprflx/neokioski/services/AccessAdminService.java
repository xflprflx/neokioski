package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessAudit;
import com.xflprflx.neokioski.models.access.AccessGrant;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.repositories.AccessAuditRepository;
import com.xflprflx.neokioski.repositories.AccessGrantRepository;
import com.xflprflx.neokioski.repositories.AccessProfileRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Casos de uso de administração do controle de acesso: perfis, concessões temporárias e auditoria.
 * Todas as operações de escrita exigem {@code ACCESS_CONTROL:WRITE} e aplicam as regras anti-escalada:
 * <ul>
 *   <li>o perfil de sistema (super administrador) é imutável e indelével;</li>
 *   <li>só é possível acrescentar/conceder o que o próprio ator possui de forma permanente (perfil);</li>
 *   <li>ninguém concede a si mesmo, e concessões temporárias não podem ser re-delegadas;</li>
 *   <li>concessões exigem motivo, prazo no futuro e limitado a {@code neokioski.access.max-grant-days}.</li>
 * </ul>
 */
@Service
@Transactional
public class AccessAdminService {

    public static final int MIN_REASON_LENGTH = 5;

    private final AccessProfileRepository profileRepository;
    private final AccessGrantRepository grantRepository;
    private final AccessAuditRepository auditRepository;
    private final AccessService accessService;
    private final Clock clock;
    private final int maxGrantDays;

    @org.springframework.beans.factory.annotation.Autowired
    public AccessAdminService(AccessProfileRepository profileRepository,
                              AccessGrantRepository grantRepository,
                              AccessAuditRepository auditRepository,
                              AccessService accessService,
                              @Value("${neokioski.access.max-grant-days:90}") int maxGrantDays) {
        this(profileRepository, grantRepository, auditRepository, accessService, maxGrantDays, Clock.systemUTC());
    }

    AccessAdminService(AccessProfileRepository profileRepository,
                       AccessGrantRepository grantRepository,
                       AccessAuditRepository auditRepository,
                       AccessService accessService,
                       int maxGrantDays,
                       Clock clock) {
        this.profileRepository = profileRepository;
        this.grantRepository = grantRepository;
        this.auditRepository = auditRepository;
        this.accessService = accessService;
        this.maxGrantDays = maxGrantDays;
        this.clock = clock;
    }

    public int getMaxGrantDays() {
        return maxGrantDays;
    }

    // ------------------------------------------------------------------ leitura

    @PreAuthorize("@accessService.canRead('ACCESS_CONTROL')")
    @Transactional(readOnly = true)
    public List<AccessProfile> listProfiles() {
        return profileRepository.findAll().stream()
                .sorted(Comparator.comparing(AccessProfile::isSystemProfile).reversed()
                        .thenComparing(AccessProfile::getName, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toList());
    }

    @PreAuthorize("@accessService.canRead('ACCESS_CONTROL')")
    @Transactional(readOnly = true)
    public long countUsers(AccessProfile profile) {
        return profile.getId() == null ? 0 : profileRepository.countUsersByProfile(profile.getId());
    }

    @PreAuthorize("@accessService.canRead('ACCESS_CONTROL')")
    @Transactional(readOnly = true)
    public List<AccessGrant> grantHistory(User user) {
        return grantRepository.findHistoryByUser(user.getId());
    }

    @PreAuthorize("@accessService.canRead('ACCESS_CONTROL')")
    @Transactional(readOnly = true)
    public List<AccessAudit> recentAudit(int limit) {
        return auditRepository.findRecent(PageRequest.of(0, Math.max(1, limit)));
    }

    /** Permissões que o ator logado pode distribuir (as permanentes do seu perfil; tudo para o super admin). */
    @Transactional(readOnly = true)
    public Set<Permission> delegablePermissions() {
        return accessService.currentUser().map(accessService::profilePermissions).orElse(Set.of());
    }

    // ------------------------------------------------------------------ perfis

    /**
     * Cria ou atualiza um perfil com o conjunto de permissões informado.
     */
    @PreAuthorize("@accessService.canWrite('ACCESS_CONTROL')")
    public AccessProfile saveProfile(Long profileId, String name, String description, Set<Permission> requested) {
        User actor = requireActor();
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty()) {
            throw new AccessRuleException("Informe o nome do perfil.");
        }

        AccessProfile profile;
        Set<Permission> before;
        if (profileId == null) {
            profile = new AccessProfile();
            before = Set.of();
        } else {
            profile = profileRepository.findById(profileId)
                    .orElseThrow(() -> new AccessRuleException("Perfil não encontrado."));
            if (profile.isSystemProfile()) {
                throw new AccessRuleException("O perfil de sistema é protegido e não pode ser alterado.");
            }
            before = new HashSet<>(profile.getPermissions());
        }

        profileRepository.findByNameIgnoreCase(cleanName).ifPresent(other -> {
            if (!other.getId().equals(profile.getId())) {
                throw new AccessRuleException("Já existe um perfil com o nome \"" + cleanName + "\".");
            }
        });

        Set<Permission> after = AccessService.withImpliedRead(requested == null ? Set.of() : requested);
        validateKnownPermissions(after);

        Set<Permission> delegable = accessService.profilePermissions(actor);
        Set<Permission> added = new HashSet<>(after);
        added.removeAll(before);
        if (!delegable.containsAll(added)) {
            throw new AccessRuleException("Você só pode acrescentar a um perfil permissões que você mesmo possui: "
                    + describe(difference(added, delegable)) + ".");
        }

        // Anti-lockout: quem edita não pode retirar a própria capacidade de administrar o acesso.
        if (actor.getProfile() != null && profile.getId() != null && profile.getId().equals(actor.getProfile().getId())
                && !accessService.isSuperAdmin(actor)
                && before.contains(Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE))
                && !after.contains(Permission.of(AccessResource.ACCESS_CONTROL, AccessLevel.WRITE))) {
            throw new AccessRuleException("Você não pode remover do seu próprio perfil a permissão de administrar o controle de acesso.");
        }

        profile.setName(cleanName);
        profile.setDescription(description == null || description.isBlank() ? null : description.trim());
        profile.setPermissions(after);
        AccessProfile saved = profileRepository.save(profile);

        audit(actor, profileId == null ? "PROFILE_CREATED" : "PROFILE_UPDATED", "Perfil " + cleanName,
                profileId == null ? "Permissões: " + describe(after)
                        : "Adicionadas: " + describe(added) + "; removidas: " + describe(difference(before, after)));
        accessService.invalidateAll();
        return saved;
    }

    @PreAuthorize("@accessService.canWrite('ACCESS_CONTROL')")
    public void deleteProfile(Long profileId) {
        User actor = requireActor();
        AccessProfile profile = profileRepository.findById(profileId)
                .orElseThrow(() -> new AccessRuleException("Perfil não encontrado."));
        if (profile.isSystemProfile()) {
            throw new AccessRuleException("O perfil de sistema é protegido e não pode ser excluído.");
        }
        long users = profileRepository.countUsersByProfile(profileId);
        if (users > 0) {
            throw new AccessRuleException("O perfil está em uso por " + users + " usuário(s). Mova-os para outro perfil antes de excluir.");
        }
        profileRepository.delete(profile);
        audit(actor, "PROFILE_DELETED", "Perfil " + profile.getName(), null);
        accessService.invalidateAll();
    }

    // ------------------------------------------------------------------ concessões temporárias

    /**
     * Concede, a um usuário, permissões adicionais válidas até {@code validUntil}.
     *
     * @return as concessões criadas (uma por permissão, agrupadas por lote)
     */
    @PreAuthorize("@accessService.canWrite('ACCESS_CONTROL')")
    public List<AccessGrant> grant(User target, Set<Permission> requested, Instant validUntil, String reason) {
        User actor = requireActor();
        Instant now = clock.instant();

        if (target == null || target.getId() == null) {
            throw new AccessRuleException("Selecione o usuário que receberá a permissão.");
        }
        if (target.getId().equals(actor.getId())) {
            throw new AccessRuleException("Você não pode conceder permissões a si mesmo.");
        }
        if (requested == null || requested.isEmpty()) {
            throw new AccessRuleException("Selecione ao menos uma permissão.");
        }
        if (reason == null || reason.trim().length() < MIN_REASON_LENGTH) {
            throw new AccessRuleException("Informe o motivo da concessão (mín. " + MIN_REASON_LENGTH + " caracteres).");
        }
        if (validUntil == null || !validUntil.isAfter(now)) {
            throw new AccessRuleException("A data de expiração deve estar no futuro.");
        }
        if (validUntil.isAfter(now.plus(Duration.ofDays(maxGrantDays)))) {
            throw new AccessRuleException("O prazo máximo de uma concessão é de " + maxGrantDays + " dias.");
        }

        Set<Permission> normalized = AccessService.withImpliedRead(requested);
        validateKnownPermissions(normalized);
        Set<Permission> delegable = accessService.profilePermissions(actor);
        if (!delegable.containsAll(normalized)) {
            throw new AccessRuleException("Você só pode conceder permissões que possui no seu perfil: "
                    + describe(difference(normalized, delegable)) + ".");
        }
        if (!accessService.isSuperAdmin(actor) && normalized.stream().anyMatch(p -> p.getResource() == AccessResource.ACCESS_CONTROL)) {
            throw new AccessRuleException("Somente um super administrador pode conceder acesso ao Controle de Acesso.");
        }

        String batchId = UUID.randomUUID().toString();
        List<AccessGrant> created = new ArrayList<>();
        for (Permission permission : normalized) {
            AccessGrant grant = new AccessGrant();
            grant.setUser(target);
            grant.setResource(permission.getResource());
            grant.setLevel(permission.getLevel());
            grant.setValidFrom(now);
            grant.setValidUntil(validUntil);
            grant.setReason(reason.trim());
            grant.setBatchId(batchId);
            grant.setGrantedBy(actor);
            grant.setCreatedAt(now);
            created.add(grantRepository.save(grant));
        }
        audit(actor, "GRANT_CREATED", "Usuário " + target.getUsername(),
                describe(normalized) + " até " + validUntil + " — motivo: " + reason.trim());
        accessService.invalidate(target.getId());
        return created;
    }

    /** Revoga imediatamente todas as concessões vigentes do lote. */
    @PreAuthorize("@accessService.canWrite('ACCESS_CONTROL')")
    public void revokeBatch(String batchId) {
        User actor = requireActor();
        Instant now = clock.instant();
        List<AccessGrant> grants = grantRepository.findByBatchId(batchId);
        if (grants.isEmpty()) {
            throw new AccessRuleException("Concessão não encontrada.");
        }
        Set<Permission> revoked = new HashSet<>();
        for (AccessGrant grant : grants) {
            if (grant.getRevokedAt() == null && grant.isActiveAt(now)) {
                grant.setRevokedAt(now);
                grant.setRevokedBy(actor);
                grantRepository.save(grant);
                revoked.add(Permission.of(grant.getResource(), grant.getLevel()));
            }
        }
        User target = grants.get(0).getUser();
        audit(actor, "GRANT_REVOKED", "Usuário " + target.getUsername(), describe(revoked));
        accessService.invalidate(target.getId());
    }

    // ------------------------------------------------------------------ auxiliares

    private User requireActor() {
        return accessService.currentUser()
                .orElseThrow(() -> new AccessRuleException("Sessão inválida. Entre novamente."));
    }

    private void validateKnownPermissions(Set<Permission> permissions) {
        Set<Permission> known = AccessService.allPermissions();
        if (!known.containsAll(permissions)) {
            throw new AccessRuleException("Permissão inexistente no catálogo: " + describe(difference(permissions, known)) + ".");
        }
    }

    private void audit(User actor, String action, String target, String details) {
        auditRepository.save(new AccessAudit(actor.getId(), actor.getUsername(), action, target, details));
    }

    private static Set<Permission> difference(Set<Permission> a, Set<Permission> b) {
        Set<Permission> result = new HashSet<>(a);
        result.removeAll(b);
        return result;
    }

    static String describe(Set<Permission> permissions) {
        if (permissions.isEmpty()) return "nenhuma";
        return permissions.stream()
                .sorted(Comparator.comparing((Permission p) -> p.getResource().ordinal()).thenComparing(p -> p.getLevel().ordinal()))
                .map(p -> p.getResource().getLabel() + " (" + p.getLevel().getLabel() + ")")
                .collect(Collectors.joining(", "));
    }
}
