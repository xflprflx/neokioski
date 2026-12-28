package com.xflprflx.neokioski.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PastedListUtils — colar lista (ex.: do SAP) em campo de chips")
class PastedListUtilsTest {

    @Test
    @DisplayName("Lista copiada do SAP (CRLF, espaços e linha vazia) vira um valor por linha, na ordem")
    void sapColumn_splitsOnePerLine() {
        // Given: coluna copiada do SAP, com zeros à esquerda, espaços nas pontas e linha em branco
        String pasted = "000000000012345678\r\n000000000012345679\r\n   98765   \r\n\r\n12345680\r\n";
        // When
        List<String> values = PastedListUtils.split(pasted);
        // Then: zeros à esquerda preservados, espaços removidos, linha vazia ignorada
        assertEquals(List.of("000000000012345678", "000000000012345679", "98765", "12345680"), values);
    }

    @Test
    @DisplayName("Células separadas por tabulação (linha copiada do Excel/SAP) também viram valores")
    void tabSeparated_splits() {
        assertEquals(List.of("A1", "B1", "A2"), PastedListUtils.split("A1\tB1\nA2"));
    }

    @Test
    @DisplayName("Espaço não separável nas pontas é removido")
    void nonBreakingSpace_isStripped() {
        assertEquals(List.of("123", "456"), PastedListUtils.split("\u00A0123\u00A0\n456"));
    }

    @Test
    @DisplayName("Só é lista se tiver quebra de linha ou tabulação; valor único segue o fluxo normal")
    void isList_onlyWithLineBreakOrTab() {
        assertTrue(PastedListUtils.isList("1\n2"));
        assertTrue(PastedListUtils.isList("1\r\n2"));
        assertTrue(PastedListUtils.isList("1\t2"));
        assertFalse(PastedListUtils.isList("12345 678"));
        assertFalse(PastedListUtils.isList(null));
    }

    @Test
    @DisplayName("Texto vazio ou nulo não gera valores")
    void empty_noValues() {
        assertEquals(List.of(), PastedListUtils.split(null));
        assertEquals(List.of(), PastedListUtils.split("\r\n \n\t"));
    }
}
