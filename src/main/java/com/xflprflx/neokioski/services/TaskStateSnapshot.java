package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.Task;
import org.hibernate.Hibernate;

/**
 * Retrato do estado de uma tarefa no momentx em que o card foi montado na tela: a etapa atual e quantos apontamentos
 * (eventos) ela tinha. O clique em uma etapa envia este retrato junto e o servidor só grava se a tarefa ainda estiver
 * exatamente nesse estado. Assim, um clique repetido, uma aba desatualizada ou dois usuários clicando ao mesmo tempo
 * não geram apontamentos duplicados.
 *
 * @param currentStepId Id da etapa atual vista na tela (nulo quando a tarefa estava pendente).
 * @param eventCount Quantidade de eventos vista na tela (nulo quando a coleção não estava carregada; nesse caso só a
 *                   etapa atual é comparada).
 */
public record TaskStateSnapshot(Long currentStepId, Integer eventCount) {

    /**
     * Captura o estado atual de uma tarefa já carregada.
     * @param task A tarefa exibida no card.
     * @return O retrato com a etapa atual e a quantidade de eventos.
     */
    public static TaskStateSnapshot of(Task task) {
        Long stepId = task.getCurrentStep() != null ? task.getCurrentStep().getId() : null;
        Integer count = Hibernate.isInitialized(task.getTaskEvents()) ? task.getTaskEvents().size() : null;
        return new TaskStateSnapshot(stepId, count);
    }

    /**
     * Indica se a tarefa (lida do banco com a linha travada) ainda está no estado deste retrato.
     * @param task A tarefa atual, recém-lida do banco.
     * @return true se a etapa atual e a quantidade de eventos continuam iguais.
     */
    public boolean matches(Task task) {
        TaskStateSnapshot now = of(task);
        boolean sameStep = java.util.Objects.equals(currentStepId, now.currentStepId());
        boolean sameCount = eventCount == null || java.util.Objects.equals(eventCount, now.eventCount());
        return sameStep && sameCount;
    }
}
