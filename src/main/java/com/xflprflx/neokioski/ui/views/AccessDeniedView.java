package com.xflprflx.neokioski.ui.views;

import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.PermitAll;

/**
 * Tela exibida quando o usuário tenta abrir um recurso sem a permissão necessária.
 */
@PermitAll
@Route(value = "acesso-negado", layout = MainLayout.class)
@PageTitle("Acesso negado | NeoKioski")
public class AccessDeniedView extends VerticalLayout {

    public AccessDeniedView() {
        setPadding(true);
        add(new H2("Acesso negado"),
                new Paragraph("Você não possui permissão para acessar esta área. "
                        + "Se precisar dela, solicite ao administrador do sistema."));
    }
}
