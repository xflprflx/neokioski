package com.xflprflx.neokioski.utils;

import java.util.Arrays;
import java.util.List;

/**
 * Regras para colar uma lista em um campo "Lista de Texto (Chips)". O caso típico é o usuário copiar uma coluna de
 * uma lista do SAP (um valor por linha) e colar no campo: cada linha deve virar um chip, exatamente como se tivesse
 * digitado o valor e apertado ENTER. Assim, ao copiar o campo depois, sai um valor por linha, pronto para a seleção
 * múltipla do SAP.
 */
public final class PastedListUtils {

    private PastedListUtils() {
    }

    /**
     * Indica se o texto colado é uma lista (tem quebra de linha ou tabulação). Um valor único continua sendo colado
     * normalmente no campo, para o usuário conferir antes do ENTER.
     * @param text Texto da área de transferência.
     * @return true se houver mais de um valor.
     */
    public static boolean isList(String text) {
        return text != null && text.chars().anyMatch(c -> c == '\n' || c == '\r' || c == '\t');
    }

    /**
     * Separa o texto colado em valores: uma linha (ou célula separada por tabulação, como ao copiar do Excel/SAP) por
     * valor, sem espaços nas pontas (inclusive o espaço não separável) e sem linhas vazias. A ordem é mantida.
     * @param text Texto da área de transferência.
     * @return Os valores, na ordem em que foram colados.
     */
    public static List<String> split(String text) {
        if (text == null) return List.of();
        return Arrays.stream(text.split("[\\r\\n\\t]+"))
                .map(v -> v.replace('\u00A0', ' ').strip())
                .filter(v -> !v.isEmpty())
                .toList();
    }
}
