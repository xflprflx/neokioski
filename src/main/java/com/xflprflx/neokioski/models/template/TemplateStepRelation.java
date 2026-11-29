package com.xflprflx.neokioski.models.template;


import com.xflprflx.neokioski.models.access.AccessProfile;
import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.LinkedHashSet;

@Entity
@Table(name = "tb_template_step_relations")
@Cacheable
@org.hibernate.annotations.Cache(usage = org.hibernate.annotations.CacheConcurrencyStrategy.READ_WRITE)
@org.hibernate.annotations.BatchSize(size = 50)
/**
 * Entidade que mapeia o relacionamento de ordenação dos passos predefinidos dentro de um template de tarefa.
 */
public class TemplateStepRelation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "step_order", nullable = false)
    private int order;
    @Column(nullable = false)
    private boolean isFinalizer;

    /**
     * Indica se este passo pontua a conclusão da tarefa para fins de ranking de concluidores
     * no Dashboard. Esse conceito é independente do {@code isFinalizer}, que controla o
     * encerramento efetivo da tarefa. Quando nenhum passo de um template possui esse flag,
     * o DashboardService usa o {@code isFinalizer} como fallback.
     */
    @Column(nullable = false, name = "counts_as_completion")
    private boolean countsAsCompletion = false;
    @Column(nullable = false, name = "send_notification")
    private boolean sendNotification;
    @Column(nullable = false)
    private boolean shouldPulse;
    @Column(columnDefinition = "TEXT", name = "notification_message")
    private String notificationMessage;
    @Column(nullable = false)
    private boolean isGlobal = false;
    @Column(nullable = false)
    private boolean hasResponseField = false;
    @Column(nullable = false)
    private boolean isResponseRequired = false;

    @Column(nullable = true)
    private String responseFieldLabel = "Resposta / Comentário";

    @Column(nullable = false)
    private boolean responseIsCompact = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_input_type")
    private InputType responseInputType = InputType.TEXT;

    // #improve_n+1 - LAZY para evitar carregamento desnecessário no Dashboard. SUBSELECT garante eficiência quando acessado.
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "template_step_relation_id")
    @OrderBy("id ASC")
    @org.hibernate.annotations.Fetch(org.hibernate.annotations.FetchMode.SUBSELECT)
    @org.hibernate.annotations.Cache(usage = org.hibernate.annotations.CacheConcurrencyStrategy.READ_WRITE)
    @org.hibernate.annotations.BatchSize(size = 50)
    private Set<TaskFieldOption> responseOptions = new LinkedHashSet<>();

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "task_template_id")
    private TaskTemplate taskTemplate;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "task_step_definition_id")
    private TaskStepDefinition taskStepDefinition;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "tb_template_step_next_allowed",
            joinColumns = @JoinColumn(name = "template_step_relation_id"),
            inverseJoinColumns = @JoinColumn(name = "next_step_definition_id")
    )
    @org.hibernate.annotations.Fetch(org.hibernate.annotations.FetchMode.SUBSELECT)
    @org.hibernate.annotations.Cache(usage = org.hibernate.annotations.CacheConcurrencyStrategy.READ_WRITE)
    @org.hibernate.annotations.BatchSize(size = 50)
    private Set<TaskStepDefinition> allowedNextSteps = new LinkedHashSet<>();

    private String alertSound;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "responsible_profile_id")
    private AccessProfile responsibleProfile;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "tb_template_step_relation_alert_profiles", joinColumns = @JoinColumn(name = "relation_id"),
            inverseJoinColumns = @JoinColumn(name = "profile_id"))
    @org.hibernate.annotations.Fetch(org.hibernate.annotations.FetchMode.SUBSELECT)
    @org.hibernate.annotations.BatchSize(size = 50)
    private Set<AccessProfile> alertProfiles = new HashSet<>();

    public TemplateStepRelation() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public boolean isFinalizer() {
        return isFinalizer;
    }

    public void setFinalizer(boolean finalizer) {
        isFinalizer = finalizer;
    }

    public boolean isCountsAsCompletion() {
        return countsAsCompletion;
    }

    public void setCountsAsCompletion(boolean countsAsCompletion) {
        this.countsAsCompletion = countsAsCompletion;
    }

    public boolean isSendNotification() {
        return sendNotification;
    }

    public void setSendNotification(boolean sendNotification) {
        this.sendNotification = sendNotification;
    }

    public String getNotificationMessage() {
        return notificationMessage;
    }

    public void setNotificationMessage(String notificationMessage) {
        this.notificationMessage = notificationMessage;
    }

    public TaskTemplate getTaskTemplate() {
        return taskTemplate;
    }

    public void setTaskTemplate(TaskTemplate taskTemplate) {
        this.taskTemplate = taskTemplate;
    }

    public TaskStepDefinition getTaskStepDefinition() {
        return taskStepDefinition;
    }

    public void setTaskStepDefinition(TaskStepDefinition taskStepDefinition) {
        this.taskStepDefinition = taskStepDefinition;
    }

    public Set<TaskStepDefinition> getAllowedNextSteps() {
        return allowedNextSteps;
    }

    public void setAllowedNextSteps(Set<TaskStepDefinition> allowedNextSteps) {
        this.allowedNextSteps = allowedNextSteps;
    }


    public boolean isShouldPulse() {
        return shouldPulse;
    }

    public void setShouldPulse(boolean shouldPulse) {
        this.shouldPulse = shouldPulse;
    }

    public boolean isGlobal() {
        return isGlobal;
    }

    public void setGlobal(boolean global) {
        isGlobal = global;
    }

    public boolean isHasResponseField() {
        return hasResponseField;
    }

    public void setHasResponseField(boolean hasResponseField) {
        this.hasResponseField = hasResponseField;
    }

    public boolean isResponseRequired() {
        return isResponseRequired;
    }

    public void setResponseRequired(boolean responseRequired) {
        isResponseRequired = responseRequired;
    }

    public String getResponseFieldLabel() {
        return responseFieldLabel;
    }

    public void setResponseFieldLabel(String responseFieldLabel) {
        this.responseFieldLabel = responseFieldLabel;
    }

    public boolean isResponseIsCompact() {
        return responseIsCompact;
    }

    public void setResponseIsCompact(boolean responseIsCompact) {
        this.responseIsCompact = responseIsCompact;
    }

    public InputType getResponseInputType() {
        return responseInputType;
    }

    public void setResponseInputType(InputType responseInputType) {
        this.responseInputType = responseInputType;
    }

    public Set<TaskFieldOption> getResponseOptions() {
        return responseOptions;
    }

    public void setResponseOptions(Set<TaskFieldOption> responseOptions) {
        this.responseOptions = responseOptions;
    }

    public String getAlertSound() {
        return alertSound;
    }

    public void setAlertSound(String alertSound) {
        this.alertSound = alertSound;
    }

    public AccessProfile getResponsibleProfile() {
        return responsibleProfile;
    }

    public void setResponsibleProfile(AccessProfile responsibleProfile) {
        this.responsibleProfile = responsibleProfile;
    }

    public Set<AccessProfile> getAlertProfiles() {
        return alertProfiles;
    }

    public void setAlertProfiles(Set<AccessProfile> alertProfiles) {
        this.alertProfiles = alertProfiles;
    }

    /**
     * Adiciona uma opção de resposta permitida para o passo deste template.
     *
     * @param option A opção de campo a ser adicionada.
     */
    public void addResponseOption(TaskFieldOption option) {
        /*
         * Insere a opção na lista de opções de resposta configuradas.
         */
        this.responseOptions.add(option);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TemplateStepRelation that)) return false;
        return id != null && id.equals(that.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

}
