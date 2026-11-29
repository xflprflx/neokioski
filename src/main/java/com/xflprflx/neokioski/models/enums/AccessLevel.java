package com.xflprflx.neokioski.models.enums;

/**
 * Nível de acesso concedido sobre um recurso. {@link #WRITE} implica {@link #READ}.
 */
public enum AccessLevel {
    READ("Leitura"),
    WRITE("Escrita");

    private final String label;

    AccessLevel(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
