package com.xflprflx.neokioski.ui.components;

import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.xflprflx.neokioski.models.access.Permission;
import com.xflprflx.neokioski.models.enums.AccessLevel;
import com.xflprflx.neokioski.models.enums.AccessResource;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Matriz de permissões: uma linha por recurso com duas caixas (Leitura / Escrita).
 * É o mesmo componente para editar perfis e para conceder exceções temporárias a um usuário.
 *
 * <ul>
 *   <li><b>value</b>: permissões marcadas e editáveis;</li>
 *   <li><b>inherited</b>: já garantidas (ex.: pelo perfil) — aparecem marcadas e travadas;</li>
 *   <li><b>allowed</b>: o que o operador pode marcar (o restante fica desabilitado);</li>
 *   <li>marcar Escrita marca Leitura; desmarcar Leitura desmarca Escrita.</li>
 * </ul>
 */
public class PermissionMatrix extends VerticalLayout {

    private final Grid<AccessResource> grid = new Grid<>();
    private final Set<Permission> value = new HashSet<>();
    private Set<Permission> inherited = new HashSet<>();
    private Set<Permission> allowed = null; // null = tudo
    private boolean readOnly;

    public PermissionMatrix() {
        setPadding(false);
        setSpacing(false);
        grid.addThemeVariants(GridVariant.LUMO_COMPACT, GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_NO_BORDER);
        grid.setAllRowsVisible(true);
        grid.setSelectionMode(Grid.SelectionMode.NONE);

        grid.addComponentColumn(resource -> {
            Span label = new Span(resource.getLabel());
            label.getStyle().set("font-weight", "600");
            Span desc = new Span(resource.getDescription());
            desc.getStyle().set("font-size", "var(--lumo-font-size-xs)")
                    .set("color", "var(--lumo-secondary-text-color)");
            Div box = new Div(label, new Div(desc));
            return box;
        }).setHeader("Recurso").setFlexGrow(2).setAutoWidth(true);

        grid.addComponentColumn(resource -> cell(resource, AccessLevel.READ))
                .setHeader("Leitura").setFlexGrow(0).setWidth("110px");
        grid.addComponentColumn(resource -> cell(resource, AccessLevel.WRITE))
                .setHeader("Escrita").setFlexGrow(0).setWidth("110px");

        grid.addComponentColumn(resource -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Leitura: ").append(resource.hint(AccessLevel.READ));
            if (resource.supportsWrite()) {
                sb.append(" · Escrita: ").append(resource.hint(AccessLevel.WRITE));
            }
            Span hint = new Span(sb.toString());
            hint.getStyle().set("font-size", "var(--lumo-font-size-xs)")
                    .set("color", "var(--lumo-secondary-text-color)");
            return hint;
        }).setHeader("O que permite").setFlexGrow(3);

        grid.setItems(Arrays.asList(AccessResource.values()));
        add(grid);
    }

    private com.vaadin.flow.component.Component cell(AccessResource resource, AccessLevel level) {
        if (level == AccessLevel.WRITE && !resource.supportsWrite()) {
            Span none = new Span("—");
            none.getStyle().set("color", "var(--lumo-disabled-text-color)");
            return none;
        }
        Permission permission = Permission.of(resource, level);
        boolean isInherited = isInherited(permission);
        boolean checked = isInherited || value.contains(permission) || impliedByWrite(permission);

        Checkbox box = new Checkbox(isInherited ? "perfil" : null);
        box.setValue(checked);
        boolean allowedHere = allowed == null || allowed.contains(permission);
        boolean lockedByWrite = level == AccessLevel.READ && value.contains(Permission.of(resource, AccessLevel.WRITE));
        box.setEnabled(!readOnly && !isInherited && allowedHere && !lockedByWrite);
        if (isInherited) {
            box.getElement().setAttribute("title", "Já garantido pelo perfil do usuário");
        } else if (!allowedHere && !readOnly) {
            box.getElement().setAttribute("title", "Você não possui esta permissão e não pode concedê-la");
        }
        box.addValueChangeListener(e -> {
            if (!e.isFromClient()) return;
            if (e.getValue()) {
                value.add(permission);
                if (level == AccessLevel.WRITE) {
                    value.add(Permission.of(resource, AccessLevel.READ));
                }
            } else {
                value.remove(permission);
                if (level == AccessLevel.READ) {
                    value.remove(Permission.of(resource, AccessLevel.WRITE));
                }
            }
            grid.getDataProvider().refreshAll();
        });
        return box;
    }

    private boolean isInherited(Permission p) {
        if (inherited.contains(p)) return true;
        return p.getLevel() == AccessLevel.READ && inherited.contains(Permission.of(p.getResource(), AccessLevel.WRITE));
    }

    private boolean impliedByWrite(Permission p) {
        return p.getLevel() == AccessLevel.READ && value.contains(Permission.of(p.getResource(), AccessLevel.WRITE));
    }

    /** Permissões marcadas pelo operador (sem as herdadas). */
    public Set<Permission> getValue() {
        Set<Permission> result = new HashSet<>(value);
        result.removeAll(inherited);
        return result;
    }

    public void setValue(Set<Permission> permissions) {
        value.clear();
        if (permissions != null) value.addAll(permissions);
        grid.getDataProvider().refreshAll();
    }

    /** Permissões já garantidas por outra fonte (ex.: perfil), exibidas marcadas e travadas. */
    public void setInherited(Set<Permission> permissions) {
        this.inherited = permissions == null ? new HashSet<>() : new HashSet<>(permissions);
        grid.getDataProvider().refreshAll();
    }

    /** Limita o que pode ser marcado; {@code null} libera tudo. */
    public void setAllowed(Set<Permission> permissions) {
        this.allowed = permissions == null ? null : new HashSet<>(permissions);
        grid.getDataProvider().refreshAll();
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
        grid.getDataProvider().refreshAll();
    }
}
