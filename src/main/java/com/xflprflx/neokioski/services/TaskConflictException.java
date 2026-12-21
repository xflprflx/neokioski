package com.xflprflx.neokioski.services;

/**
 * Exceção lançada quando um apontamento de etapa é recusado porque a tarefa não está mais no estado que o usuário
 * via na tela (outro clique, outra aba ou outro usuário já registrou algo, a tarefa foi finalizada ou a etapa não é
 * mais permitida). A mensagem é pensada para ser exibida diretamente ao usuário, em português.
 */
public class TaskConflictException extends RuntimeException {
    /**
     * Cria a exceção com a mensagem que será exibida ao usuário.
     * @param message Texto explicando por que o apontamento não foi registrado.
     */
    public TaskConflictException(String message) {
        super(message);
    }
}
