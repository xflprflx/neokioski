package com.xflprflx.neokioski.validation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PasswordPolicy — política única de senha")
class PasswordPolicyTest {

    @Test
    @DisplayName("Aceita senha forte com 10+ caracteres")
    void acceptsStrongPassword() {
        assertTrue(PasswordPolicy.isValid("Abcdef1!gh", "maria"));
        assertNull(PasswordPolicy.error("Abcdef1!gh", "maria"));
    }

    @Test
    @DisplayName("Mínimo é 10 caracteres (o antigo mínimo de 6 não basta)")
    void rejectsShortPassword() {
        assertFalse(PasswordPolicy.isValid("Abcd1!", "maria"), "6 caracteres");
        assertFalse(PasswordPolicy.isValid("Abcdef1!g", "maria"), "9 caracteres");
        assertTrue(PasswordPolicy.isValid("Abcdef1!gh", "maria"), "10 caracteres");
    }

    @Test
    @DisplayName("Exige maiúscula, minúscula, número e símbolo")
    void requiresAllCharacterClasses() {
        assertFalse(PasswordPolicy.isValid("abcdefg1!hij", null), "sem maiúscula");
        assertFalse(PasswordPolicy.isValid("ABCDEFG1!HIJ", null), "sem minúscula");
        assertFalse(PasswordPolicy.isValid("Abcdefgh!ijk", null), "sem número");
        assertFalse(PasswordPolicy.isValid("Abcdefgh1ijk", null), "sem símbolo");
    }

    @Test
    @DisplayName("Qualquer caractere não alfanumérico conta como símbolo (#, -, _, espaço...)")
    void anyNonAlphanumericCountsAsSymbol() {
        assertTrue(PasswordPolicy.isValid("Nova-Senha2026", null));
        assertTrue(PasswordPolicy.isValid("Nova#Senha2026", null));
        assertTrue(PasswordPolicy.isValid("Nova_Senha2026", null));
        assertFalse(PasswordPolicy.isValid("NovaSenha2026x", null), "só letras e números");
    }

    @Test
    @DisplayName("Não pode conter o nome de usuário (sem diferenciar maiúsculas)")
    void rejectsPasswordContainingUsername() {
        assertFalse(PasswordPolicy.isValid("xMARIAx1!abc", "maria"));
        assertTrue(PasswordPolicy.isValid("xMARIAx1!abc", "jo"), "usuário curto demais não conta");
        assertTrue(PasswordPolicy.isValid("xMARIAx1!abc", null));
    }

    @Test
    @DisplayName("Limite superior em bytes (BCrypt só considera 72)")
    void rejectsPasswordLongerThanBcryptLimit() {
        String ok = "Aa1!" + "x".repeat(68);       // 72 bytes
        assertTrue(PasswordPolicy.isValid(ok, null));
        assertFalse(PasswordPolicy.isValid(ok + "x", null), "73 bytes");
        assertFalse(PasswordPolicy.isValid("Aa1!" + "é".repeat(35), null), "bytes, não caracteres: 74 bytes");
    }

    @Test
    @DisplayName("Nulo é inválido e require() lança PasswordPolicyException com a mensagem amigável")
    void requireThrows() {
        assertFalse(PasswordPolicy.isValid(null, "maria"));
        PasswordPolicyException ex = assertThrows(PasswordPolicyException.class, () -> PasswordPolicy.require("fraca", "maria"));
        assertEquals(PasswordPolicy.REQUIREMENTS, ex.getMessage());
        assertDoesNotThrow(() -> PasswordPolicy.require("Abcdef1!gh", "maria"));
    }
}
