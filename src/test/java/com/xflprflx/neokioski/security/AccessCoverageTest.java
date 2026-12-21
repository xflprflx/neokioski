package com.xflprflx.neokioski.security;

import com.vaadin.flow.router.Route;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.xflprflx.neokioski.services.AccessAdminService;
import com.xflprflx.neokioski.services.ChatService;
import com.xflprflx.neokioski.services.GroupService;
import com.xflprflx.neokioski.services.StoreReportConfigService;
import com.xflprflx.neokioski.services.TaskService;
import com.xflprflx.neokioski.services.TaskTemplateService;
import com.xflprflx.neokioski.services.UserService;
import com.xflprflx.neokioski.ui.views.AccessDeniedView;
import com.xflprflx.neokioski.ui.views.ChangePasswordView;
import com.xflprflx.neokioski.ui.views.LoginView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Rede de segurança estrutural: garante que ninguém adiciona uma tela sem declarar o acesso exigido
 * nem escreve uma expressão {@code @PreAuthorize} com recurso inexistente (que falharia só em runtime).
 */
@DisplayName("Cobertura estrutural do controle de acesso")
class AccessCoverageTest {

    private static final Pattern EXPR = Pattern.compile("@accessService\\.can(Read|Write)\\('([A-Z_]+)'\\)");

    @Test
    @DisplayName("Toda view (@Route) exige login e declara @RequiresAccess, exceto login e acesso negado")
    void everyViewDeclaresRequiredAccess() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Route.class));

        List<String> offenders = new ArrayList<>();
        int found = 0;
        for (BeanDefinition def : scanner.findCandidateComponents("com.xflprflx.neokioski.ui.views")) {
            Class<?> view = Class.forName(def.getBeanClassName());
            if (view == LoginView.class || view == AccessDeniedView.class || view == ChangePasswordView.class) continue;
            found++;
            boolean permitAll = view.isAnnotationPresent(jakarta.annotation.security.PermitAll.class);
            boolean requires = view.isAnnotationPresent(RequiresAccess.class);
            boolean legacyRoles = view.isAnnotationPresent(jakarta.annotation.security.RolesAllowed.class);
            if (!permitAll || !requires || legacyRoles) {
                offenders.add(view.getSimpleName());
            }
        }
        assertTrue(found >= 10, "esperava encontrar as views da aplicação, achei " + found);
        assertTrue(offenders.isEmpty(), "Views sem @PermitAll + @RequiresAccess: " + offenders);
    }

    @Test
    @DisplayName("Todas as expressões @PreAuthorize usam recursos válidos do catálogo")
    void preAuthorizeExpressionsReferToKnownResources() {
        List<String> invalid = new ArrayList<>();
        int checked = 0;
        for (Class<?> service : List.of(UserService.class, GroupService.class, TaskTemplateService.class,
                StoreReportConfigService.class, ChatService.class, TaskService.class, AccessAdminService.class)) {
            for (Method m : service.getDeclaredMethods()) {
                PreAuthorize pre = m.getAnnotation(PreAuthorize.class);
                if (pre == null) continue;
                checked++;
                Matcher matcher = EXPR.matcher(pre.value());
                if (!matcher.matches()) {
                    invalid.add(service.getSimpleName() + "." + m.getName() + " -> " + pre.value());
                    continue;
                }
                try {
                    AccessResource.valueOf(matcher.group(2));
                } catch (IllegalArgumentException e) {
                    invalid.add(service.getSimpleName() + "." + m.getName() + " -> recurso " + matcher.group(2));
                }
            }
        }
        assertTrue(checked > 15, "poucas anotações encontradas: " + checked);
        assertTrue(invalid.isEmpty(), "Expressões inválidas: " + invalid);
    }

    @Test
    @DisplayName("Os métodos que alteram dados exigem escrita no recurso correto")
    void mutatingServiceMethodsRequireWrite() {
        assertGuarded(UserService.class, "USERS", "save", "delete", "anonymizeUser", "generateTemporaryPassword");
        assertGuarded(GroupService.class, "GROUPS", "save", "delete");
        assertGuarded(TaskTemplateService.class, "TEMPLATES", "saveTemplate", "deleteTemplate", "restoreTemplate");
        assertGuarded(StoreReportConfigService.class, "STORE_REPORT_CONFIG", "save", "delete");
        assertGuarded(ChatService.class, "CHAT", "sendMessage", "toggleReaction", "editMessage", "deleteMessage");
        assertGuarded(ChatService.class, "TASKS", "sendMessageWithTask");
        assertGuarded(TaskService.class, "TASKS", "createTask", "executeStep");
        assertGuarded(AccessAdminService.class, "ACCESS_CONTROL", "saveProfile", "deleteProfile", "grant", "revokeBatch");
        assertGuarded(com.xflprflx.neokioski.services.SessionPolicyService.class, "ACCESS_CONTROL", "updateIdleTimeoutMinutes");
    }

    /**
     * Métodos {@code @ClientCallable} podem ser invocados diretamente pelo navegador, sem passar pelas telas nem pelo
     * {@code AccessRouteGuard}. Os atuais só devolvem sugestões de menção (nome/usuário de quem o usuário já enxerga no
     * chat), guardam qual campo está ativo ou renovam o prazo de inatividade da própria sessão; nenhum altera dados. Um método novo exige revisão: confira o acesso DENTRO
     * dele e só então inclua-o aqui.
     */
    private static final java.util.Set<String> REVIEWED_CLIENT_CALLABLES = java.util.Set.of(
            "ChatView.showSuggestions", "ChatView.hideSuggestions", "ChatView.setActiveTargetById",
            "TaskTemplateEditorView.showSuggestions", "TaskTemplateEditorView.hideSuggestions",
            "TaskTemplateEditorView.setActiveTargetById",
            // Só renova o prazo de inatividade da própria sessão (política de sessão); não lê nem altera dados.
            "MainLayout.registerActivity");

    @Test
    @DisplayName("Todo @ClientCallable foi revisado quanto a controle de acesso")
    void clientCallableMethodsAreReviewed() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter((reader, factory) -> true);
        java.util.Set<String> found = new java.util.TreeSet<>();
        for (BeanDefinition def : scanner.findCandidateComponents("com.xflprflx.neokioski.ui")) {
            Class<?> type = Class.forName(def.getBeanClassName());
            for (Method m : type.getDeclaredMethods()) {
                if (m.isAnnotationPresent(com.vaadin.flow.component.ClientCallable.class)) {
                    found.add(type.getSimpleName() + "." + m.getName());
                }
            }
        }
        assertFalse(found.isEmpty(), "esperava encontrar os @ClientCallable existentes");
        java.util.Set<String> unreviewed = new java.util.TreeSet<>(found);
        unreviewed.removeAll(REVIEWED_CLIENT_CALLABLES);
        assertTrue(unreviewed.isEmpty(), "@ClientCallable sem revisão de acesso: " + unreviewed
                + " (valide a permissão dentro do método e inclua-o em REVIEWED_CLIENT_CALLABLES)");
    }

    private void assertGuarded(Class<?> service, String resource, String... methods) {
        for (String name : methods) {
            boolean any = false;
            for (Method m : service.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                any = true;
                PreAuthorize pre = m.getAnnotation(PreAuthorize.class);
                assertNotNull(pre, service.getSimpleName() + "." + name + " sem @PreAuthorize");
                assertEquals("@accessService.canWrite('" + resource + "')", pre.value(),
                        service.getSimpleName() + "." + name);
            }
            assertTrue(any, "método não encontrado: " + service.getSimpleName() + "." + name);
        }
    }
}
