package com.xflprflx.neokioski.models.access;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Registro imutável de uma alteração no controle de acesso (quem fez, o quê, em quem e quando).
 */
@Entity
@Table(name = "tb_access_audit")
public class AccessAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "actor_username", length = 100)
    private String actorUsername;

    @Column(nullable = false, length = 50)
    private String action;

    @Column(length = 255)
    private String target;

    @Column(columnDefinition = "text")
    private String details;

    public AccessAudit() {
    }

    public AccessAudit(Long actorId, String actorUsername, String action, String target, String details) {
        this.occurredAt = Instant.now();
        this.actorId = actorId;
        this.actorUsername = actorUsername;
        this.action = action;
        this.target = target;
        this.details = details;
    }

    public Long getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Long getActorId() {
        return actorId;
    }

    public String getActorUsername() {
        return actorUsername;
    }

    public String getAction() {
        return action;
    }

    public String getTarget() {
        return target;
    }

    public String getDetails() {
        return details;
    }
}
