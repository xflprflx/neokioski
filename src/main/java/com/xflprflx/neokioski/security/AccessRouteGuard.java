package com.xflprflx.neokioski.security;

import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinServiceInitListener;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.ui.views.AccessDeniedView;
import com.xflprflx.neokioski.ui.views.ChangePasswordView;
import com.xflprflx.neokioski.ui.views.LoginView;
import com.xflprflx.neokioski.services.AccessService;
import org.springframework.stereotype.Component;

/**
 * Verifica, em cada navegação, se o usuário possui o acesso exigido pela view de destino
 * ({@link RequiresAccess}). As concessões temporárias são avaliadas na hora, então uma permissão
 * que expirou deixa de abrir a tela já na navegação seguinte.
 */
@Component
public class AccessRouteGuard implements VaadinServiceInitListener {

    private final AccessService accessService;

    public AccessRouteGuard(AccessService accessService) {
        this.accessService = accessService;
    }

    @Override
    public void serviceInit(ServiceInitEvent event) {
        event.getSource().addUIInitListener(uiEvent ->
                uiEvent.getUI().addBeforeEnterListener(this::beforeEnter));
    }

    void beforeEnter(BeforeEnterEvent event) {
        Class<?> target = event.getNavigationTarget();
        // Senha definida por um administrador (ou conta semeada): nada além da troca de senha até o usuário definir a sua.
        if (target != ChangePasswordView.class && target != LoginView.class
                && accessService.currentUser().map(User::isMustChangePassword).orElse(false)) {
            event.forwardTo(ChangePasswordView.class);
            return;
        }
        RequiresAccess required = target.getAnnotation(RequiresAccess.class);
        if (required == null) {
            return;
        }
        boolean allowed = accessService.canCurrent(required.value(), required.level());
        if (!allowed) {
            Notification.show("Você não tem permissão para acessar \"" + required.value().getLabel() + "\".",
                    4000, Notification.Position.MIDDLE).addThemeVariants(NotificationVariant.LUMO_ERROR);
            event.forwardTo(AccessDeniedView.class);
        }
    }
}
