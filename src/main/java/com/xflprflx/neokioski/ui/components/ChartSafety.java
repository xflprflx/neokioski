package com.xflprflx.neokioski.ui.components;

/**
 * Proteção contra XSS nos gráficos (ApexCharts).
 *
 * <p>O ApexCharts insere nome de série, título e rótulos dos tooltips via {@code innerHTML} sem sanitizar.
 * Nomes de template, etapa e SLA (e justificativas) são texto livre de usuários, então precisam ser neutralizados
 * antes de chegar à biblioteca. O script abaixo define, no navegador:
 * <ul>
 *   <li>{@code window.nkNeutralize(texto)}: troca {@code <} e {@code >} por entidades (idempotente);</li>
 *   <li>{@code window.nkInstallApexSafety()}: instala (uma vez) uma subclasse de {@code ApexCharts} que aplica
 *       {@code nkNeutralize} às chaves de texto das opções ({@code name}, {@code x}, {@code categories},
 *       {@code labels}). Deve ser chamada depois que {@code ApexCharts} estiver carregado e antes do primeiro
 *       {@code new ApexCharts(...)}.</li>
 * </ul>
 * O código não usa {@code %} nem {@code $} de propósito: é concatenado em textos formatados com
 * {@code String.format} e passado a {@code executeJs}.
 */
public final class ChartSafety {

    private ChartSafety() {
    }

    /** Define as funções globais de proteção. Executar uma vez antes dos scripts que criam gráficos. */
    public static final String DEFINE_JS = String.join("\n",
            "window.nkNeutralize = function (value) {",
            "  return String(value == null ? '' : value).replace(/</g, '&lt;').replace(/>/g, '&gt;');",
            "};",
            "window.nkInstallApexSafety = function () {",
            "  if (typeof ApexCharts === 'undefined' || window.__nkApexSafe) { return; }",
            "  const TEXT_KEYS = ['name', 'x', 'categories', 'labels'];",
            "  const walk = function (node, key) {",
            "    if (typeof node === 'string') { return TEXT_KEYS.indexOf(key) >= 0 ? window.nkNeutralize(node) : node; }",
            "    if (Array.isArray(node)) { return node.map(function (n) { return walk(n, key); }); }",
            "    if (node && typeof node === 'object' && Object.getPrototypeOf(node) === Object.prototype) {",
            "      const out = {};",
            "      Object.keys(node).forEach(function (k) { out[k] = walk(node[k], k); });",
            "      return out;",
            "    }",
            "    return node;",
            "  };",
            "  const Original = ApexCharts;",
            "  window.ApexCharts = class SafeApexCharts extends Original {",
            "    constructor(el, opts) { super(el, walk(opts, null)); }",
            "  };",
            "  window.__nkApexSafe = true;",
            "};");
}
