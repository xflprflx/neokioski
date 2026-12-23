package com.xflprflx.neokioski.ui.views;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.datetimepicker.DateTimePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.Tabs;
import com.vaadin.flow.component.textfield.NumberField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessAudit;
import com.xflprflx.neokioski.models.access.AccessGrant;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.security.RequiresAccess;
import com.xflprflx.neokioski.security.SecurityService;
import com.xflprflx.neokioski.services.AccessAdminService;
import com.xflprflx.neokioski.services.AccessRuleException;
import com.xflprflx.neokioski.services.AccessService;
import com.xflprflx.neokioski.services.SessionPolicyService;
import com.xflprflx.neokioski.services.UserService;
import com.xflprflx.neokioski.ui.components.PermissionMatrix;
import jakarta.annotation.security.PermitAll;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tela de controle de acesso. Três abas:
 * <ol>
 *   <li><b>Perfis</b>: matriz Leitura/Escrita por recurso para cada perfil de acesso;</li>
 *   <li><b>Exceções por usuário</b>: a mesma matriz, mas para conceder permissões temporárias (com prazo
 *       de expiração e motivo) a um usuário — o caso clássico de cobertura de férias;</li>
 *   <li><b>Auditoria</b>: histórico das alterações.</li>
 * </ol>
 */
@PermitAll
@RequiresAccess(AccessResource.ACCESS_CONTROL)
@Route(value = "controle-acesso", layout = MainLayout.class)
@PageTitle("Controle de Acesso | NeoKioski")
public class AccessControlView extends VerticalLayout implements BeforeEnterObserver {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.systemDefault());

    private final AccessAdminService adminService;
    private final SessionPolicyService sessionPolicyService;
    private final AccessService accessService;
    private final UserService userService;
    private final boolean canWrite;

    private final Tab profilesTab = new Tab("Perfis");
    private final Tab usersTab = new Tab("Exceções por usuário");
    private final Tab sessionTab = new Tab("Sessão");
    private final Tab auditTab = new Tab("Auditoria");
    private final Tabs tabs = new Tabs(profilesTab, usersTab, sessionTab, auditTab);
    private final VerticalLayout content = new VerticalLayout();

    // Aba de perfis
    private final Grid<AccessProfile> profileGrid = new Grid<>();
    private final TextField profileName = new TextField("Nome do perfil");
    private final TextField profileDescription = new TextField("Descrição");
    private final PermissionMatrix profileMatrix = new PermissionMatrix();
    private final Button saveProfile = new Button("Salvar perfil");
    private final Button deleteProfile = new Button("Excluir perfil");
    private final VerticalLayout profileEditor = new VerticalLayout();
    private AccessProfile selectedProfile;

    // Aba de usuários
    private final ComboBox<User> userCombo = new ComboBox<>("Usuário");
    private final PermissionMatrix grantMatrix = new PermissionMatrix();
    private final DateTimePicker validUntil = new DateTimePicker("Válido até");
    private final TextArea reason = new TextArea("Motivo (ex.: cobertura de férias de Fulano)");
    private final Button grantButton = new Button("Conceder permissões");
    private final Grid<GrantRow> grantGrid = new Grid<>();
    private final VerticalLayout userPanel = new VerticalLayout();
    private final Span userInfo = new Span();
    private User selectedUser;

    public AccessControlView(AccessAdminService adminService, AccessService accessService,
                             UserService userService, SecurityService securityService,
                             SessionPolicyService sessionPolicyService) {
        this.adminService = adminService;
        this.sessionPolicyService = sessionPolicyService;
        this.accessService = accessService;
        this.userService = userService;
        this.canWrite = securityService.getAuthenticatedInternalUser()
                .map(u -> accessService.canWrite(u, AccessResource.ACCESS_CONTROL)).orElse(false);

        setSizeFull();
        content.setPadding(false);
        content.setSizeFull();
        add(new H3("Controle de Acesso"), tabs, content);

        buildProfilesTab();
        buildUsersTab();

        tabs.addSelectedChangeListener(e -> showTab());
        showTab();
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        event.getLocation().getQueryParameters().getParameters().getOrDefault("usuario", List.of()).stream()
                .findFirst().ifPresent(id -> {
                    try {
                        userService.findById(Long.valueOf(id)).ifPresent(user -> {
                            tabs.setSelectedTab(usersTab);
                            userCombo.setValue(user);
                        });
                    } catch (NumberFormatException ignored) {
                        // parâmetro inválido: ignora
                    }
                });
    }

    private void showTab() {
        content.removeAll();
        if (tabs.getSelectedTab() == profilesTab) {
            refreshProfiles();
            content.add(buildProfilesLayout());
        } else if (tabs.getSelectedTab() == usersTab) {
            content.add(buildUsersLayout());
        } else if (tabs.getSelectedTab() == sessionTab) {
            content.add(buildSessionLayout());
        } else {
            content.add(buildAuditLayout());
        }
    }

    // ================================================================== PERFIS

    private void buildProfilesTab() {
        profileGrid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        profileGrid.addColumn(AccessProfile::getName).setHeader("Perfil").setAutoWidth(true);
        profileGrid.addColumn(p -> p.isSystemProfile() ? "Sistema (acesso total)" : "").setHeader("Tipo");
        profileGrid.addColumn(p -> adminService.countUsers(p)).setHeader("Usuários").setFlexGrow(0);
        profileGrid.setWidth("34em");
        profileGrid.setHeight("100%");
        profileGrid.asSingleSelect().addValueChangeListener(e -> editProfile(e.getValue()));

        profileName.setWidthFull();
        profileName.setMaxLength(100);
        profileDescription.setWidthFull();
        profileDescription.setMaxLength(255);

        saveProfile.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        saveProfile.addClickListener(e -> onSaveProfile());
        deleteProfile.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
        deleteProfile.addClickListener(e -> onDeleteProfile());

        profileEditor.setPadding(false);
        profileEditor.add(profileName, profileDescription, profileMatrix, new HorizontalLayout(saveProfile, deleteProfile));
        profileEditor.setVisible(false);
    }

    private Component buildProfilesLayout() {
        Button newProfile = new Button("Novo perfil", e -> {
            profileGrid.asSingleSelect().clear();
            editProfile(new AccessProfile());
        });
        newProfile.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        newProfile.setVisible(canWrite);

        Paragraph help = new Paragraph("Marque o que cada perfil pode fazer em cada recurso. "
                + "Escrita inclui leitura. O perfil de sistema (Administrador) tem acesso total e é protegido.");
        help.getStyle().set("margin", "0").set("color", "var(--lumo-secondary-text-color)");

        VerticalLayout left = new VerticalLayout(newProfile, profileGrid);
        left.setPadding(false);
        left.setWidth("36em");
        left.setHeight("100%");
        HorizontalLayout row = new HorizontalLayout(left, profileEditor);
        row.setSizeFull();
        row.setFlexGrow(1, profileEditor);
        VerticalLayout layout = new VerticalLayout(help, row);
        layout.setPadding(false);
        layout.setSizeFull();
        layout.setFlexGrow(1, row);
        return layout;
    }

    private void refreshProfiles() {
        profileGrid.setItems(adminService.listProfiles());
    }

    private void editProfile(AccessProfile profile) {
        selectedProfile = profile;
        if (profile == null) {
            profileEditor.setVisible(false);
            return;
        }
        profileEditor.setVisible(true);
        boolean isSystem = profile.isSystemProfile();
        profileName.setValue(profile.getName() == null ? "" : profile.getName());
        profileDescription.setValue(profile.getDescription() == null ? "" : profile.getDescription());
        profileMatrix.setInherited(java.util.Set.of());
        profileMatrix.setValue(isSystem ? AccessService.allPermissions() : profile.getPermissions());
        profileMatrix.setAllowed(null); // quem administra o acesso pode marcar qualquer permissão
        boolean editable = canWrite && !isSystem;
        profileMatrix.setReadOnly(!editable);
        profileName.setReadOnly(!editable);
        profileDescription.setReadOnly(!editable);
        saveProfile.setVisible(editable);
        deleteProfile.setVisible(editable && profile.getId() != null);
    }

    private void onSaveProfile() {
        try {
            AccessProfile saved = adminService.saveProfile(
                    selectedProfile == null ? null : selectedProfile.getId(),
                    profileName.getValue(), profileDescription.getValue(), profileMatrix.getValue());
            notifyOk("Perfil \"" + saved.getName() + "\" salvo.");
            refreshProfiles();
            profileGrid.select(profileGrid.getListDataView().getItems()
                    .filter(p -> p.getId().equals(saved.getId())).findFirst().orElse(null));
        } catch (AccessRuleException | AccessDeniedException ex) {
            notifyError(ex.getMessage());
        }
    }

    private void onDeleteProfile() {
        if (selectedProfile == null || selectedProfile.getId() == null) return;
        ConfirmDialog dialog = new ConfirmDialog();
        dialog.setHeader("Excluir perfil");
        dialog.setText("Excluir o perfil \"" + selectedProfile.getName() + "\"? Esta ação não pode ser desfeita.");
        dialog.setCancelable(true);
        dialog.setConfirmText("Excluir");
        dialog.setConfirmButtonTheme("error primary");
        dialog.addConfirmListener(e -> {
            try {
                adminService.deleteProfile(selectedProfile.getId());
                notifyOk("Perfil excluído.");
                profileGrid.asSingleSelect().clear();
                editProfile(null);
                refreshProfiles();
            } catch (AccessRuleException | AccessDeniedException ex) {
                notifyError(ex.getMessage());
            }
        });
        dialog.open();
    }

    // ================================================================== USUÁRIOS

    private void buildUsersTab() {
        userCombo.setItemLabelGenerator(u -> u.getName() + " (@" + u.getUsername() + ")");
        userCombo.setWidth("26em");
        userCombo.setClearButtonVisible(true);
        userCombo.setItems(query -> {
            String filter = query.getFilter().orElse("").toLowerCase();
            return userService.findAll().stream()
                    .filter(User::isActive)
                    .filter(u -> filter.isEmpty() || u.getName().toLowerCase().contains(filter)
                            || u.getUsername().toLowerCase().contains(filter))
                    .sorted(Comparator.comparing(User::getName, String.CASE_INSENSITIVE_ORDER))
                    .skip(query.getOffset()).limit(query.getLimit());
        });
        userCombo.addValueChangeListener(e -> selectUser(e.getValue()));

        validUntil.setStep(java.time.Duration.ofMinutes(15));
        validUntil.setWidth("16em");
        reason.setWidthFull();
        reason.setMaxLength(500);
        reason.setMinHeight("5em");
        grantButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        grantButton.addClickListener(e -> onGrant());

        grantGrid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        grantGrid.addColumn(GrantRow::permissions).setHeader("Permissões").setFlexGrow(3);
        grantGrid.addColumn(r -> FORMAT.format(r.from())).setHeader("Início").setAutoWidth(true);
        grantGrid.addColumn(r -> FORMAT.format(r.until())).setHeader("Expira em").setAutoWidth(true);
        grantGrid.addColumn(GrantRow::reason).setHeader("Motivo").setFlexGrow(2);
        grantGrid.addColumn(GrantRow::grantedBy).setHeader("Concedido por").setAutoWidth(true);
        grantGrid.addColumn(GrantRow::status).setHeader("Situação").setAutoWidth(true);
        grantGrid.addComponentColumn(row -> {
            Button revoke = new Button("Revogar", e -> onRevoke(row));
            revoke.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            revoke.setVisible(canWrite && row.active());
            return revoke;
        }).setFlexGrow(0).setWidth("8em");
        grantGrid.setAllRowsVisible(true);

        userPanel.setPadding(false);
        userPanel.setVisible(false);
    }

    private Component buildUsersLayout() {
        Paragraph help = new Paragraph("Escolha um usuário e marque as permissões adicionais que ele terá por tempo "
                + "limitado (ex.: cobertura de férias). As permissões do perfil aparecem travadas. "
                + "Ao expirar, o acesso é removido automaticamente — não é preciso lembrar de revogar.");
        help.getStyle().set("margin", "0").set("color", "var(--lumo-secondary-text-color)");
        VerticalLayout layout = new VerticalLayout(help, userCombo, userPanel);
        layout.setPadding(false);
        return layout;
    }

    private void selectUser(User user) {
        selectedUser = user;
        userPanel.removeAll();
        if (user == null) {
            userPanel.setVisible(false);
            return;
        }
        userPanel.setVisible(true);
        boolean superAdmin = accessService.isSuperAdmin(user);
        String profileName = user.getProfile() != null ? user.getProfile().getName() : "(sem perfil)";
        userInfo.setText("Perfil de acesso: " + profileName
                + (superAdmin ? " — acesso total, não há o que conceder." : ""));
        userInfo.getStyle().set("font-weight", "600");
        userPanel.add(userInfo);

        boolean self = currentUser() != null && currentUser().getId().equals(user.getId());
        if (!superAdmin) {
            grantMatrix.setInherited(accessService.profilePermissions(user));
            grantMatrix.setValue(java.util.Set.of());
            grantMatrix.setAllowed(null);
            grantMatrix.setReadOnly(!canWrite || self);
            if (self && canWrite) {
                Span warn = new Span("Você não pode conceder permissões a si mesmo.");
                warn.getStyle().set("color", "var(--lumo-error-text-color)");
                userPanel.add(warn);
            }
            userPanel.add(grantMatrix);

            LocalDateTime defaultUntil = LocalDateTime.now().plusDays(Math.min(7, adminService.getMaxGrantDays()));
            validUntil.setValue(defaultUntil);
            validUntil.setHelperText("Máximo de " + adminService.getMaxGrantDays() + " dias");
            reason.clear();
            if (canWrite && !self) {
                userPanel.add(new HorizontalLayout(validUntil), reason, grantButton);
            }
        } else {
            userPanel.add(new Span());
        }
        userPanel.add(new H3("Histórico de concessões"), grantGrid);
        refreshGrants();
    }

    private void refreshGrants() {
        if (selectedUser == null) return;
        Instant now = Instant.now();
        Map<String, List<AccessGrant>> byBatch = new LinkedHashMap<>();
        for (AccessGrant g : adminService.grantHistory(selectedUser)) {
            byBatch.computeIfAbsent(g.getBatchId() != null ? g.getBatchId() : "g" + g.getId(), k -> new ArrayList<>()).add(g);
        }
        List<GrantRow> rows = new ArrayList<>();
        for (Map.Entry<String, List<AccessGrant>> entry : byBatch.entrySet()) {
            AccessGrant first = entry.getValue().get(0);
            String perms = entry.getValue().stream()
                    .sorted(Comparator.comparing((AccessGrant g) -> g.getResource().ordinal()).thenComparing(g -> g.getLevel().ordinal()))
                    .map(g -> g.getResource().getLabel() + " (" + g.getLevel().getLabel() + ")")
                    .collect(Collectors.joining(", "));
            boolean revoked = first.getRevokedAt() != null;
            boolean active = !revoked && first.isActiveAt(now);
            String status = revoked ? "Revogada" : active ? "Ativa" : now.isBefore(first.getValidFrom()) ? "Agendada" : "Expirada";
            rows.add(new GrantRow(entry.getKey(), perms, first.getValidFrom(), first.getValidUntil(), first.getReason(),
                    first.getGrantedBy() != null ? first.getGrantedBy().getName() : "—", status, active));
        }
        grantGrid.setItems(rows);
    }

    private void onGrant() {
        if (selectedUser == null) return;
        LocalDateTime until = validUntil.getValue();
        try {
            adminService.grant(selectedUser, grantMatrix.getValue(),
                    until == null ? null : until.atZone(ZoneId.systemDefault()).toInstant(), reason.getValue());
            notifyOk("Permissões concedidas a " + selectedUser.getName() + ".");
            selectUser(userService.findById(selectedUser.getId()).orElse(selectedUser));
        } catch (AccessRuleException | AccessDeniedException ex) {
            notifyError(ex.getMessage());
        }
    }

    private void onRevoke(GrantRow row) {
        try {
            adminService.revokeBatch(row.batchId());
            notifyOk("Concessão revogada.");
            refreshGrants();
        } catch (AccessRuleException | AccessDeniedException ex) {
            notifyError(ex.getMessage());
        }
    }

    // ================================================================== SESSÃO

    /**
     * Aba "Sessão": tempo sem uso real até a sessão do usuário ser encerrada (vale para todos). Editável só por quem tem
     * escrita em Controle de Acesso; o serviço também confere.
     */
    private Component buildSessionLayout() {
        int current = sessionPolicyService.getIdleTimeoutMinutes();
        NumberField hours = new NumberField("Encerrar a sessão após (horas sem uso)");
        hours.setMin(SessionPolicyService.MIN_IDLE_MINUTES / 60.0);
        hours.setMax(SessionPolicyService.MAX_IDLE_MINUTES / 60.0);
        hours.setStep(0.5);
        hours.setStepButtonsVisible(true);
        hours.setWidth("22em");
        hours.setValue(current / 60.0);
        hours.setHelperText("De 0,5 a 24 horas, em passos de meia hora. Vale para todos os usuários, inclusive quem já "
                + "está logado, em até 1 minuto.");
        hours.setReadOnly(!canWrite);

        Paragraph explain = new Paragraph("Conta como uso: abrir ou recarregar uma página, clicar, digitar, tocar na tela "
                + "ou usar a rodinha do mouse. Só deixar a tela aberta (mesmo recebendo mensagens e tarefas) não conta. "
                + "Quando o prazo vence, o usuário volta à tela de login; o que estava digitado e não foi enviado se perde. "
                + "Vale também com a tela apagada ou o navegador em segundo plano. Fechar o navegador exige novo login.");
        explain.getStyle().set("max-width", "48em").set("color", "var(--lumo-secondary-text-color)");

        Span lastChange = new Span();
        lastChange.getStyle().set("font-size", "var(--lumo-font-size-s)").set("color", "var(--lumo-secondary-text-color)");
        Runnable refreshLastChange = () -> sessionPolicyService.getIdleTimeoutSetting()
                .filter(s -> s.getUpdatedAt() != null)
                .ifPresentOrElse(
                        s -> lastChange.setText("Última alteração: @" + s.getUpdatedBy() + " em " + FORMAT.format(s.getUpdatedAt())),
                        () -> lastChange.setText("Valor inicial do sistema (" + SessionPolicyService.format(current) + ")."));
        refreshLastChange.run();

        Button save = new Button("Salvar", e -> {
            Double value = hours.getValue();
            if (value == null || hours.isInvalid()) {
                notifyError("Informe um tempo entre 0,5 e 24 horas.");
                return;
            }
            int minutes = (int) Math.round(value * 60);
            try {
                sessionPolicyService.updateIdleTimeoutMinutes(minutes);
                notifyOk("Sessões passam a ser encerradas após " + SessionPolicyService.format(minutes) + " sem uso.");
                refreshLastChange.run();
            } catch (AccessRuleException | AccessDeniedException ex) {
                notifyError(ex.getMessage());
            }
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        save.setVisible(canWrite);

        VerticalLayout layout = new VerticalLayout(explain, hours, save, lastChange);
        layout.setPadding(false);
        return layout;
    }

    // ================================================================== AUDITORIA

    private Component buildAuditLayout() {
        Grid<AccessAudit> grid = new Grid<>();
        grid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
        grid.addColumn(a -> FORMAT.format(a.getOccurredAt())).setHeader("Quando").setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(AccessAudit::getActorUsername).setHeader("Quem").setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(a -> actionLabel(a.getAction())).setHeader("Ação").setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(AccessAudit::getTarget).setHeader("Alvo").setAutoWidth(true);
        grid.addColumn(AccessAudit::getDetails).setHeader("Detalhes").setFlexGrow(3);
        grid.setItems(adminService.recentAudit(300));
        grid.setSizeFull();
        VerticalLayout layout = new VerticalLayout(grid);
        layout.setPadding(false);
        layout.setSizeFull();
        return layout;
    }

    private static String actionLabel(String action) {
        return switch (action) {
            case "PROFILE_CREATED" -> "Perfil criado";
            case "PROFILE_UPDATED" -> "Perfil alterado";
            case "PROFILE_DELETED" -> "Perfil excluído";
            case "GRANT_CREATED" -> "Permissão concedida";
            case "GRANT_REVOKED" -> "Permissão revogada";
            case "SESSION_POLICY_UPDATED" -> "Sessão alterada";
            default -> action;
        };
    }

    // ================================================================== util

    private User currentUser() {
        return accessService.currentUser().orElse(null);
    }

    private static void notifyOk(String message) {
        Notification.show(message, 3500, Notification.Position.BOTTOM_START)
                .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
    }

    private static void notifyError(String message) {
        Notification.show(message, 6000, Notification.Position.MIDDLE)
                .addThemeVariants(NotificationVariant.LUMO_ERROR);
    }

    private record GrantRow(String batchId, String permissions, Instant from, Instant until,
                            String reason, String grantedBy, String status, boolean active) {
    }
}
