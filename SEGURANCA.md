# Segurança: o que está em vigor

## Cabeçalhos HTTP (`SecurityConfig`)
Todas as respostas, inclusive a página de login, saem com `X-Frame-Options: SAMEORIGIN`, `X-Content-Type-Options: nosniff`,
`Referrer-Policy`, `Permissions-Policy` e `Content-Security-Policy` (`frame-ancestors`, `base-uri`, `object-src`, `form-action`).
`Strict-Transport-Security` (1 ano, sem `includeSubDomains`) só é enviado em HTTPS.

- Um filtro (`EagerSecurityHeadersFilter`) grava os cabeçalhos no início da requisição, porque o gravador padrão do Spring
  não é acionado nas respostas 200 servidas pelo Vaadin (o login ficava sem proteção).
- O CSP **não restringe `script-src`** de propósito: o Vaadin precisa de inline/eval e os gráficos vêm de CDN. Endurecer
  isso exige fixar a versão do ApexCharts (hoje `npm/apexcharts` sem versão) e testar o Vaadin com nonce.
- `nginx`: `server_tokens off` e TLS 1.2/1.3.

## Cookie de sessão (`application-prod.yml`)
`Secure`, `HttpOnly` e `SameSite=Lax`.

## Console H2
Não existe rota pública para ele (o H2 é dependência só de teste).

## XSS nos gráficos (regra para quem edita `HomeView`/`TaskDetailsDialog`)
Nome de template, etapa, SLA e justificativas são **texto livre de usuários**.

- **Nunca** atribua a `innerHTML` algo que não seja um literal fixo; use `textContent`/DOM. `XssGuardTest` falha se alguém fizer.
- O ApexCharts 8.x insere nome de série e título dos tooltips via `innerHTML` sem sanitizar. Por isso `ChartSafety` instala
  uma subclasse que neutraliza `<` e `>` nas chaves `name`, `x`, `categories` e `labels` antes de criar o gráfico.
- Em HTML montado à mão (tooltip `custom`), use `window.nkNeutralize(...)`.
- Efeito colateral: um nome com `<` ou `>` aparece como `&lt;`/`&gt;` em textos SVG do gráfico (só ocorre com conteúdo malicioso).
