package com.xflprflx.neokioski.ui;

import com.xflprflx.neokioski.ui.components.ChartSafety;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guarda contra XSS nos scripts de gráficos embutidos em Java. Nomes de template/etapa/SLA e justificativas são texto
 * livre de usuários; atribuir a {@code innerHTML} qualquer coisa que não seja um literal fixo reabre a vulnerabilidade.
 * Use {@code textContent}/DOM, ou {@code window.nkNeutralize(...)} quando o destino for HTML.
 */
@DisplayName("Guarda estática contra XSS nos scripts de gráficos")
class XssGuardTest {

    private static final List<String> FILES = List.of(
            "src/main/java/com/xflprflx/neokioski/ui/views/HomeView.java",
            "src/main/java/com/xflprflx/neokioski/ui/components/TaskDetailsDialog.java");

    private static final Pattern ASSIGN = Pattern.compile("\\.innerHTML\\s*=(?!=)\\s*");

    @Test
    @DisplayName("innerHTML só recebe literal fixo (sem concatenação nem ${...})")
    void innerHtmlOnlyReceivesFixedLiterals() throws Exception {
        List<String> offenders = new ArrayList<>();
        int checked = 0;
        for (String file : FILES) {
            String src = Files.readString(Path.of(file));
            Matcher m = ASSIGN.matcher(src);
            while (m.find()) {
                checked++;
                String problem = inspect(src, m.end());
                if (problem != null) {
                    int line = 1 + (int) src.substring(0, m.start()).chars().filter(c -> c == '\n').count();
                    offenders.add(file.substring(file.lastIndexOf('/') + 1) + ":" + line + " -> " + problem);
                }
            }
        }
        assertTrue(checked >= 5, "esperava encontrar atribuições de innerHTML, achei " + checked);
        assertTrue(offenders.isEmpty(), "innerHTML com conteúdo dinâmico: " + offenders);
    }

    /** Retorna o motivo da reprovação, ou null se o lado direito for um único literal fixo. */
    private static String inspect(String src, int pos) {
        char quote = src.charAt(pos);
        if (quote != '"' && quote != '\'' && quote != '`') {
            return "valor não é literal (" + src.substring(pos, Math.min(src.length(), pos + 30)).replace('\n', ' ') + ")";
        }
        int i = pos + 1;
        while (i < src.length()) {
            char c = src.charAt(i);
            if (c == '\\') { i += 2; continue; }
            if (quote == '`' && c == '$' && i + 1 < src.length() && src.charAt(i + 1) == '{') {
                return "interpolação ${...} em template literal";
            }
            if (c == quote) break;
            i++;
        }
        int after = i + 1;
        while (after < src.length() && Character.isWhitespace(src.charAt(after))) after++;
        if (after < src.length() && src.charAt(after) == '+') {
            return "concatenação com valor dinâmico";
        }
        return null;
    }

    @Test
    @DisplayName("Script de proteção é seguro para String.format e executeJs (sem % nem $)")
    void chartSafetyScriptHasNoFormatCharacters() {
        assertFalse(ChartSafety.DEFINE_JS.contains("%"), "% quebraria String.format");
        assertFalse(ChartSafety.DEFINE_JS.contains("$"), "$ seria lido como parâmetro de executeJs");
        assertTrue(ChartSafety.DEFINE_JS.contains("nkNeutralize"));
        assertTrue(ChartSafety.DEFINE_JS.contains("nkInstallApexSafety"));
    }

    @Test
    @DisplayName("Scripts de gráfico instalam a proteção antes de criar qualquer ApexCharts")
    void chartScriptsInstallSafetyBeforeCreatingCharts() throws Exception {
        String home = Files.readString(Path.of(FILES.get(0)));
        assertTrue(home.contains("ChartSafety.DEFINE_JS"));
        assertTrue(home.split("window.nkInstallApexSafety\\(\\);", -1).length - 1 >= 2,
                "os dois scripts de gráficos da Home devem chamar nkInstallApexSafety()");
        String dialog = Files.readString(Path.of(FILES.get(1)));
        assertTrue(dialog.indexOf("nkInstallApexSafety()") < dialog.indexOf("new ApexCharts"));
    }
}
