package com.xflprflx.neokioski.validation;

/** Senha que não atende à {@link PasswordPolicy}. A mensagem é amigável e pode ser exibida ao usuário. */
public class PasswordPolicyException extends RuntimeException {
    public PasswordPolicyException(String message) {
        super(message);
    }
}
