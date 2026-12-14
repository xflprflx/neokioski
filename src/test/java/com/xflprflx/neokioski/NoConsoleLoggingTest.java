package com.xflprflx.neokioski;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O código de produção registra eventos com SLF4J (nível controlável, sem expor dados sensíveis por padrão). Saída
 * direta em {@code System.out}/{@code System.err} e {@code printStackTrace()} ignoram o nível de log e vazavam nome
 * de usuário e perfil nos logs.
 */
@DisplayName("Logs: sem System.out/System.err/printStackTrace no código de produção")
class NoConsoleLoggingTest {

    @Test
    @DisplayName("Nenhum arquivo de src/main usa saída direta no console")
    void noDirectConsoleOutput() throws Exception {
        List<String> offenders;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            offenders = files.filter(p -> p.toString().endsWith(".java")).flatMap(p -> {
                try {
                    String src = Files.readString(p);
                    return Stream.of("System.out", "System.err", ".printStackTrace(")
                            .filter(src::contains).map(token -> p.getFileName() + " -> " + token);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).toList();
        }
        assertTrue(offenders.isEmpty(), "Use o logger SLF4J no lugar de: " + offenders);
    }
}
