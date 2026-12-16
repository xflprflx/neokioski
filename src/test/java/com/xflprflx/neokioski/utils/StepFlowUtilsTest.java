package com.xflprflx.neokioski.utils;

import com.xflprflx.neokioski.utils.StepFlowUtils.StepLink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit Test: StepFlowUtils — etapas de entrada e de destino do fluxo")
class StepFlowUtilsTest {

    private static StepLink step(String label, String... next) {
        return new StepLink(label, false, List.of(next));
    }

    @Test
    @DisplayName("Etapa listada como próxima de outra não é de entrada")
    void targetIsNotEntry() {
        // Given: SEPARAR -> CONFERIR -> ENTREGUE, CANCELAR solta
        List<StepLink> steps = List.of(step("SEPARAR", "CONFERIR"), step("CONFERIR", "ENTREGUE"),
                step("CANCELAR"), step("ENTREGUE"));

        // When / Then
        assertEquals(List.of("SEPARAR", "CANCELAR"), List.copyOf(StepFlowUtils.entryLabels(steps)));
        assertTrue(StepFlowUtils.usesFlow(steps));
        assertEquals(List.of("SEPARAR"), StepFlowUtils.referrers(steps, "CONFERIR"));
    }

    @Test
    @DisplayName("Etapa recriada sem ninguém apontando para ela vira etapa de entrada")
    void recreatedStepBecomesEntry() {
        // Given: SEPARAR perdeu a ligação ao apagar CONFERIR; CONFERIR foi recriada apontando para ENTREGUE
        List<StepLink> before = List.of(step("SEPARAR", "CONFERIR"), step("CONFERIR", "ENTREGUE"), step("ENTREGUE"));
        List<StepLink> after = List.of(step("SEPARAR"), step("ENTREGUE"), step("CONFERIR", "ENTREGUE"));

        // When
        Set<String> entriesAfter = StepFlowUtils.entryLabels(after);

        // Then
        assertEquals(Set.of("SEPARAR"), StepFlowUtils.entryLabels(before));
        assertEquals(Set.of("SEPARAR", "CONFERIR"), entriesAfter);
    }

    @Test
    @DisplayName("Sem nenhuma ligação, o template é livre e toda etapa não global é de entrada")
    void freeTemplate() {
        List<StepLink> steps = List.of(step("A"), step("B"), new StepLink("G", true, null));
        assertFalse(StepFlowUtils.usesFlow(steps));
        assertEquals(Set.of("A", "B"), StepFlowUtils.entryLabels(steps));
    }

    @Test
    @DisplayName("Ligações feitas por etapa global e para rótulos inexistentes não restringem")
    void globalAndDanglingLinksDoNotRestrict() {
        // Given: G (global) aponta para B; A aponta para um rótulo que não existe mais
        List<StepLink> steps = List.of(step("A", "SUMIU"), step("B"), new StepLink("G", true, List.of("B")));

        // When / Then
        assertFalse(StepFlowUtils.usesFlow(steps));
        assertEquals(Set.of("A", "B"), StepFlowUtils.entryLabels(steps));
    }

    @Test
    @DisplayName("Etapa que aponta para si mesma não conta como quem a referencia")
    void selfReferenceIgnoredInReferrers() {
        List<StepLink> steps = List.of(step("A", "A", "B"), step("B", "A"));
        assertEquals(List.of("B"), StepFlowUtils.referrers(steps, "A"));
    }
}
