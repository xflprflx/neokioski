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
    @DisplayName("Etapa listada por uma etapa global não é de entrada")
    void globalLinkRestricts() {
        // Given: G (global) aponta para B
        List<StepLink> steps = List.of(step("A"), step("B"), new StepLink("G", true, List.of("B")));

        // When / Then
        assertTrue(StepFlowUtils.usesFlow(steps));
        assertEquals(Set.of("A"), StepFlowUtils.entryLabels(steps));
    }

    @Test
    @DisplayName("Ligação para rótulo inexistente não restringe")
    void danglingLinkDoesNotRestrict() {
        List<StepLink> steps = List.of(step("A", "SUMIU"), step("B"));
        assertFalse(StepFlowUtils.usesFlow(steps));
        assertEquals(Set.of("A", "B"), StepFlowUtils.entryLabels(steps));
    }

    @Test
    @DisplayName("Detecta template em que nenhuma etapa não global aparece na abertura")
    void detectsNoEntryStep() {
        // Given: a global G lista A e B, as únicas etapas não globais
        List<StepLink> steps = List.of(step("A"), step("B"), new StepLink("G", true, List.of("A", "B")));

        // When / Then
        assertTrue(StepFlowUtils.noEntryStep(steps));
        assertFalse(StepFlowUtils.noEntryStep(List.of(new StepLink("G", true, List.of()))));
        assertFalse(StepFlowUtils.noEntryStep(List.of(step("A"), new StepLink("G", true, List.of("B")))));
    }

    @Test
    @DisplayName("Etapa que aponta para si mesma não conta como quem a referencia")
    void selfReferenceIgnoredInReferrers() {
        List<StepLink> steps = List.of(step("A", "A", "B"), step("B", "A"));
        assertEquals(List.of("B"), StepFlowUtils.referrers(steps, "A"));
    }
}
