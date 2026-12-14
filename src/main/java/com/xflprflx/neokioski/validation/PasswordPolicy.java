package com.xflprflx.neokioski.validation;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Política única de senha, aplicada na interface e também no servidor ({@code UserService}).
 *
 * <p>Mínimo de {@value #MIN_LENGTH} caracteres, com maiúscula, minúscula, dígito e símbolo, sem conter o nome de usuário.
 * O limite superior existe porque o BCrypt só considera os primeiros {@value #MAX_BYTES} bytes da senha.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_BYTES = 72;
    /** Exemplos mostrados ao usuário; na validação qualquer caractere não alfanumérico conta como símbolo. */
    public static final String SPECIAL_EXAMPLES = "@ $ ! % * ? & # -";

    /** Texto para mostrar ao usuário quando a senha não atende à política. */
    public static final String REQUIREMENTS = "A senha deve ter de " + MIN_LENGTH + " a " + MAX_BYTES
            + " caracteres, com maiúsculas, minúsculas, números e símbolos (ex.: " + SPECIAL_EXAMPLES + ") e não conter o nome de usuário.";

    private PasswordPolicy() {
    }

    /** Retorna a mensagem de erro, ou {@code null} se a senha é válida. {@code username} pode ser nulo. */
    public static String error(String password, String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            return REQUIREMENTS;
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return REQUIREMENTS;
        }
        if (!password.matches(".*[A-Z].*") || !password.matches(".*[a-z].*")
                || !password.matches(".*\\d.*") || !password.matches(".*[^A-Za-z0-9].*")) {
            return REQUIREMENTS;
        }
        if (username != null && username.length() >= 3
                && password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT))) {
            return REQUIREMENTS;
        }
        return null;
    }

    public static boolean isValid(String password, String username) {
        return error(password, username) == null;
    }

    /** Lança {@link PasswordPolicyException} se a senha não atender à política. */
    public static void require(String password, String username) {
        String error = error(password, username);
        if (error != null) {
            throw new PasswordPolicyException(error);
        }
    }
}
