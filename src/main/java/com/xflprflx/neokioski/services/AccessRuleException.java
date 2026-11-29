package com.xflprflx.neokioski.services;

/**
 * Violação de uma regra do controle de acesso (ex.: conceder o que não possui, editar o perfil de sistema).
 * A mensagem é amigável e pode ser exibida diretamente ao usuário.
 */
public class AccessRuleException extends RuntimeException {
    public AccessRuleException(String message) {
        super(message);
    }
}
