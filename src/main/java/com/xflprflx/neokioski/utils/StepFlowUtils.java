package com.xflprflx.neokioski.utils;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Regras do fluxo de etapas de um template, calculadas sobre rótulos (como o editor guarda as ligações antes de salvar).
 *
 * <p>Espelha {@code TaskService.getAllowedNextSteps}: uma etapa não global que aparece em "Próximas Etapas Permitidas"
 * de qualquer etapa (global ou não) é <b>de destino</b> e só aparece depois dela; as demais etapas não globais são
 * <b>de entrada</b> e aparecem na abertura da tarefa. Sem nenhuma ligação, o template é livre e toda etapa é de entrada.
 * Mantida fora da view para ser testável sem Vaadin; se a regra do serviço mudar, esta precisa acompanhar.
 */
public final class StepFlowUtils {

    /** Visão mínima de uma etapa: rótulo, se é global e os rótulos das próximas etapas permitidas. */
    public record StepLink(String label, boolean global, List<String> nextLabels) {
        public StepLink {
            nextLabels = nextLabels == null ? List.of() : List.copyOf(nextLabels);
        }
    }

    private StepFlowUtils() {
    }

    /** Rótulos que são destino de alguma etapa (os existentes no template). Complexidade O(n·m). */
    public static Set<String> restrictedLabels(Collection<StepLink> steps) {
        Set<String> existing = steps.stream().map(StepLink::label).collect(Collectors.toSet());
        return steps.stream()
                .flatMap(s -> s.nextLabels().stream())
                .filter(existing::contains)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** {@code true} se o template restringe a ordem das etapas (há pelo menos uma ligação válida). */
    public static boolean usesFlow(Collection<StepLink> steps) {
        return !restrictedLabels(steps).isEmpty();
    }

    /** {@code true} se há etapa não global e nenhuma delas aparece na abertura (a tarefa abre só com as globais). */
    public static boolean noEntryStep(Collection<StepLink> steps) {
        return steps.stream().anyMatch(s -> !s.global()) && entryLabels(steps).isEmpty();
    }

    /** Etapas não globais que aparecem na abertura de uma tarefa nova, na ordem do template. */
    public static Set<String> entryLabels(Collection<StepLink> steps) {
        Set<String> restricted = restrictedLabels(steps);
        return steps.stream()
                .filter(s -> !s.global() && !restricted.contains(s.label()))
                .map(StepLink::label)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Etapas (exceto a própria) que listam {@code label} como próxima etapa permitida, na ordem do template. */
    public static List<String> referrers(Collection<StepLink> steps, String label) {
        return steps.stream()
                .filter(s -> !s.label().equals(label) && s.nextLabels().contains(label))
                .map(StepLink::label)
                .toList();
    }
}
