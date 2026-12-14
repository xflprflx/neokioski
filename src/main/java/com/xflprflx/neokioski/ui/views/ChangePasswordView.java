package com.xflprflx.neokioski.ui.views;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.spring.security.AuthenticationContext;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.security.SecurityService;
import com.xflprflx.neokioski.services.UserService;
import com.xflprflx.neokioski.validation.PasswordPolicy;
import com.xflprflx.neokioski.validation.PasswordPolicyException;
import jakarta.annotation.security.PermitAll;

/**
 * Troca de senha obrigatória: enquanto {@code mustChangePassword} estiver ativo (senha definida por um administrador ou
 * conta semeada), o {@code AccessRouteGuard} leva o usuário para cá e ele não acessa mais nada até definir a sua senha.
 */
@PermitAll
@Route("trocar-senha")
@PageTitle("Trocar senha | NeoKioski")
public class ChangePasswordView extends VerticalLayout {

    private final UserService userService;
    private final SecurityService securityService;

    private final PasswordField newPassword = new PasswordField("Nova senha");
    private final PasswordField confirmPassword = new PasswordField("Confirmar nova senha");

    public ChangePasswordView(UserService userService, SecurityService securityService, AuthenticationContext authContext) {
        this.userService = userService;
        this.securityService = securityService;

        setSizeFull();
        setAlignItems(Alignment.CENTER);
        setJustifyContentMode(JustifyContentMode.CENTER);

        newPassword.setWidthFull();
        confirmPassword.setWidthFull();
        newPassword.setHelperText(PasswordPolicy.REQUIREMENTS);

        Button save = new Button("Salvar nova senha", e -> save());
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Button logout = new Button("Sair", e -> authContext.logout());
        logout.addThemeVariants(ButtonVariant.LUMO_TERTIARY);

        VerticalLayout card = new VerticalLayout(
                new H2("Defina uma nova senha"),
                new Paragraph("Sua senha foi definida por um administrador. Por segurança, escolha uma senha só sua "
                        + "para continuar."),
                newPassword, confirmPassword, new HorizontalLayout(save, logout));
        card.setWidth("28em");
        card.setMaxWidth("100%");
        add(card);
    }

    private void save() {
        User user = securityService.getAuthenticatedInternalUser().orElse(null);
        if (user == null) {
            return;
        }
        String password = newPassword.getValue();
        if (!password.equals(confirmPassword.getValue())) {
            error("As senhas não coincidem.");
            return;
        }
        if (userService.isPasswordValid(user, password)) {
            error("A nova senha deve ser diferente da atual.");
            return;
        }
        try {
            userService.changePassword(user.getId(), password);
        } catch (PasswordPolicyException ex) {
            error(ex.getMessage());
            return;
        }
        Notification.show("Senha alterada com sucesso.", 3000, Notification.Position.BOTTOM_START)
                .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        UI.getCurrent().navigate("");
    }

    private static void error(String message) {
        Notification.show(message, 6000, Notification.Position.MIDDLE).addThemeVariants(NotificationVariant.LUMO_ERROR);
    }
}
