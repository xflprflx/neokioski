# HANDOFF — NeoKioski (atualizado em 2026-12-14, 2ª sessão)

Não existe CLAUDE.md. Idioma do projeto, commits, PRs e respostas ao usuário: **português**. Itens "NV" = não verificado por mim.

## 1. Objetivo
Sistema web interno de operação de lojas/quiosques (domínio inferido do código; NV pelo usuário): **chat por grupo** onde se abrem **tarefas** a partir de templates (campos, etapas, SLA, alertas por tempo e por menção), **dashboard** de KPIs/TMA/SLA, relatórios (Geral e Loja, Excel/PDF) e cadastros (usuários, grupos, templates, modelos de relatório). Usuário final: operadores das lojas e administradores. Em produção em `neokioski.online` (VPS com Docker + nginx). O trabalho desta sessão: controle de acesso (RBAC), segurança, e correção de deploys quebrados.

## 2. Stack e arquitetura
- Java 25, Spring Boot **4.0.4** (Spring Security 7, Hibernate 7, Tomcat 11, Flyway 11), **Vaadin 25.0.7** (Flow, UI toda em Java), PostgreSQL (15 em prod, 16 no ambiente de teste local), Maven (`mvnw`). `jackson-bom` **fixado em 2.18.2** (ver Armadilhas).
- Monólito: Views Vaadin → Services (`@Service`, `@Transactional`) → Repositories (Spring Data JPA). Cache de 2º nível Hibernate (ehcache/JCache) em `User` e coleções de template. Alertas por tempo: `TaskScheduler` **em memória** (`TaskAlertService`, recarregado no boot por `AlertReloader`).
- Segurança: Spring Security + `VaadinSecurityConfigurer`; login por formulário `POST /login` (`LoginView`); acesso fino por **perfis de acesso** (RBAC próprio, seção 7).
- Infra: `Dockerfile` (usuário não-root), `docker-compose.yml` (app, db, nginx, certbot), `nginx/default.conf`, `init-db.sh`. Perfis Spring: `dev`, `test`, `prod` (`application-*.yml`; `APP_PROFILE` escolhe).
- Gráficos do dashboard: ApexCharts carregado do CDN `cdn.jsdelivr.net/npm/apexcharts` **sem versão** (hoje 8.10.1).

## 3. Mapa do código (`src/main/java/com/xflprflx/neokioski/`)
- `models/`: `User` (perfil obrigatório `profile`, `mustChangePassword`), `Group`, `Task`, `TaskEvent`, `ChatMessage` (`alertRoles` = CSV de **ids de perfil**), `TaskSlaResult`; `template/` (`TaskTemplate`, `TemplateStepRelation`, `TaskAlert`: responsável/alertas = `AccessProfile`); `access/` (`AccessProfile`, `Permission`, `AccessGrant`, `AccessAudit`); `enums/AccessResource` (catálogo fixo de 11 recursos), `AccessLevel`.
- `services/`: `AccessService` (decisão de acesso + cache 15 s), `AccessAdminService` (perfis, concessões, auditoria), `UserService`, `TaskService`, `TaskAlertService`, `AlertReloader`, `ChatService`, `DashboardService`, `TaskTemplateService`, `TaskSlaService`, `ExcelService`, `PdfService`.
- `security/`: `SecurityConfig` (cadeia, headers, sessões), `RequiresAccess` + `AccessRouteGuard` (acesso por view e troca de senha forçada), `LoginAttemptService/Listener`, `LoginThrottleFilter`, `UserSessionService`, `SecurityService`.
- `validation/PasswordPolicy` (+`PasswordPolicyException`); `utils/AlertProfileUtils`, `TaskMentionUtils`.
- `ui/views/`: `MainLayout` (menu filtrado por permissão), `ChatView` (~3 mil linhas), `HomeView` (dashboard, JS embutido), `TaskTemplateEditorView` (~2,7 mil, inclui sugestão de menções dinâmicas), `AccessControlView` (`/controle-acesso`), `ChangePasswordView` (`/trocar-senha`), `AccessDeniedView`, `UserListView`/`UserForm`.
- `ui/components/`: `PermissionMatrix` (checkboxes Leitura/Escrita), `ChartSafety` (JS anti-XSS do Apex), `TaskDetailsDialog`.
- `src/main/resources/db/migration/`: V1..V39. V37 RBAC, V38 remove enum `Role`, V39 `must_change_password`.
- Testes (`src/test/.../`): `security/AccessControlIT`, `LoginSecurityIT`, `SecurityHeadersIT`, `AccessCoverageTest` (guardas estruturais), `ProdConfigPlaceholdersTest`, `ProdSessionCookieConfigTest`; `services/Access*Test`, `UserService*Test`; `ui/XssGuardTest`; `NoConsoleLoggingTest`; `support/TestProfiles`.
- Docs: `CONTROLE_DE_ACESSO.md` (modelo e regras do RBAC), `SEGURANCA.md` (o que está em vigor + procedimentos), `fluxo-alertas.md`, `ANALISE_N_MAIS_1.md`.
- CI/CD: `.github/workflows/deploy.yml` (actions fixadas por SHA), `.github/dependabot.yml`.

## 4. Comandos
Ambiente desta sessão (efêmero, pode não existir): JDK 25 foi instalado com `apt-get install -y openjdk-25-jdk-headless`; usar sempre `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64`. Postgres local: `/usr/lib/postgresql/16/bin`, dados em `/tmp/pgdata`, porta 5433 (`initdb -A trust`; iniciar com `su postgres -c "pg_ctl -D /tmp/pgdata -o '-p 5433 -c listen_addresses=127.0.0.1' -l /tmp/pg.log start"`). Sem Docker no ambiente.
- Compilar: `mvn compile -DskipTests -Dvaadin.skip=true`. Verificar remoções com `mvn clean ...` (ver Armadilhas).
- Testes unitários/estruturais: `mvn test -Dvaadin.skip=true -Dtest='*Test'` (esperado localmente: 1 erro, `CheckDBTest`, exige Docker). Hoje ~258 passam.
- ITs (não rodam no `mvn test` padrão nem no CI): `IT_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5433/<banco_vazio> mvn test -Dvaadin.skip=true -Dtest='AccessControlIT,SecurityHeadersIT,LoginSecurityIT'` (usa `IT_DATASOURCE_USERNAME/PASSWORD`, padrão `postgres`/`postgres`; **`AccessControlIT` faz `flyway.clean()`: use banco descartável**). Sem a variável, tentam Testcontainers.
- Rodar a app: `APP_PROFILE=dev DATASOURCE_URL_DEV=... DATASOURCE_USERNAME_DEV=... DATASOURCE_PASSWORD_DEV=... mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Dvaadin.launch-browser=false -Dserver.port=8089"` (boot ~90 s, modo dev do Vaadin). Simular o container de prod: `APP_PROFILE=prod SPRING_DATASOURCE_URL/USERNAME/PASSWORD=... ` + `-Dvaadin.productionMode=false`.
- Teste de UI: Playwright (`require('playwright')`, `NODE_PATH=$(npm root -g)`). O CDN jsdelivr é bloqueado no sandbox: interceptar `**/cdn.jsdelivr.net/**` com `ctx.route` e um stub de `ApexCharts`. Ao abrir páginas aparece o modal "Autorizar Áudio" que bloqueia cliques: clicar nele.
- Deploy: automático em **push na `main`** (`deploy.yml`): job `unit-tests` (`mvn test -B`, com Docker) → build/push da imagem `ghcr.io/<repo>:latest` e `:<sha>` → SSH na VPS: `docker compose pull app && up -d --no-build`, recria nginx e faz health check (até 36 tentativas). Secrets do GitHub: `VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`.
- GitHub: ferramentas MCP do GitHub foram aposentadas; usar `gh api` REST (corpo de PR com `-F body=@arquivo`). `gh` só alcança este repositório; para tags de outros repos usar `git ls-remote`.

## 5. Estado atual
- **Branch**: `claude/compassionate-mendel-6xfxww` (a única em que a sessão pode dar push). Árvore **limpa**, nada sem commit. A branch local está em `4ccdc26`; `origin/main` está em `321b4af` (merge do PR #57), **1 merge à frente**. Começar com `git fetch && git merge --ff-only origin/main`. Todos os PRs desta sessão (#39, #40, #56, #57) já foram mergeados.
- **Pronto e verificado** (testes + navegador/banco reais): RBAC completo (perfis, matriz Leitura/Escrita, concessões temporárias com expiração e motivo, auditoria, tela `/controle-acesso`); remoção do enum `Role` (V38); correção de XSS no dashboard; headers de segurança, cookie de sessão, remoção da rota H2; política de senha única, troca forçada, bloqueio de login por usuário/IP, encerramento de sessões; logs SLF4J; Dependabot e actions por SHA; hotfixes de produção.
- **Deploy**: run #23 (`321b4af`) terminou `success`, incluindo o health check do workflow. **NV por mim**: abrir o site real, confirmar login e que a V39 foi aplicada (esperado: `flpmcd`, `rbnmcd`, `mrnbdn` forçados a trocar a senha). **O usuário ainda não foi avisado do resultado do #23.**
- **Quebrado/risco conhecido**: nada no código. Manual pendente na VPS: `nginx/default.conf` **não** é atualizado pelo deploy (o `limit_req`/`server_tokens`/TLS do #40 só valem depois de copiar o arquivo e rodar `nginx -t`; NV).
- Meio feito: usuário de migração separado (opt-in) está pronto (`init-db.sh`, `SEGURANCA.md`), mas **não ativado** em produção.

## 5b. Sessão seguinte (branch `claude/ecstatic-shannon-gdm956`)
- Usuário confirmou produção no ar; `nginx/default.conf` copiado para a VPS via WinSCP, `nginx -t` ok e reload feito
  (verificado: `Server: nginx` sem versão e headers presentes; TLS 1.1 recusado e `limit_req` NV). Pendência 1 fechada.
- Pedido: poder **zerar o banco** e subir só 1 admin com senha nos secrets do GitHub. Feito: V1 **editada** sem os
  inserts (decisão do usuário: editar a V1, manter Relatório Loja da V26 e perfis Comercial/Logística), `import.sql`
  removido (morto), `security/AdminBootstrap` (cria super admin se não houver nenhum ativo, a partir de
  `NEOKIOSKI_BOOTSTRAP_ADMIN_*`, com troca obrigatória), `deploy.yml` exporta secrets `ADMIN_BOOTSTRAP_USERNAME/PASSWORD`,
  `docker-compose.yml` repassa. Procedimento de reset em `SEGURANCA.md`. Verificado em Postgres local vazio (perfil
  prod): admin criado, login → `/trocar-senha` → painel; 2º boot ignora as variáveis; 265 testes + 3 ITs ok.
- **Consequência**: com a imagem nova, banco que tem a V1 antiga não sobe (checksum). Produção precisa ser zerada no
  mesmo momento do deploy (ordem em `SEGURANCA.md`). NV: o reset real na VPS.

- PR #66 mergeado; deploy #25 falhou com `permission denied for schema public` (usuário do app sem CREATE no banco
  recriado; provável `MIGRATION_DB_USER` no `.env` da VPS, NV). Correção passada ao usuário: `GRANT USAGE, CREATE ON
  SCHEMA public` no `neokioski_prod`; depois o app subiu e o admin foi criado. **Armadilha**: recriar o volume exige
  conferir esse GRANT.
- Bug achado em produção: "Gerar Senha" na própria conta derrubava a sessão ("Invalid JSON response"). Corrigido: UI
  esconde senha/Gerar Senha na própria conta e `UserService.requireNotSelf` recusa. Verificado no navegador local.

- Bug de fluxo de etapas (relatado pelo usuário, reproduzido no navegador local): ligações "Próximas Etapas Permitidas"
  são por **rótulo** no editor; apagar uma etapa e salvar descartava em silêncio as ligações para ela, e recriá-la com o
  mesmo nome a fazia aparecer na abertura da tarefa. Tarefas paradas na etapa apagada ficavam sem botões. Corrigido:
  aviso ao apagar (e remoção da ligação na hora), aviso ao salvar quando surgem novas etapas de entrada
  (`utils/StepFlowUtils`, espelha `TaskService.getAllowedNextSteps`), renomear leva o rótulo para ligações/alertas/SLAs,
  rótulo duplicado bloqueado, e `getAllowedNextSteps` acha a etapa atual pelo rótulo se o id sumiu do template.
  Templates já afetados em produção precisam ser religados à mão. NV: servidor não valida a etapa executada.

- Regra mudada a pedido do usuário: etapa listada em "Próximas Etapas Permitidas" de uma etapa **global** também é
  de destino (só aparece depois dela). Antes o `TaskService` ignorava a lista das globais (`#fix` antigo sem motivo
  registrado), enquanto a prévia do editor já as considerava. Editor avisa ao salvar se nenhuma etapa comum fica na
  abertura (template sem autorização). Verificado no chat local (PAUSAR global → RETOMAR).

- **Idempotência do apontamento de etapa** (relato: mesmo "Entregue" gravado 5x pela mesma usuária; e "cliquei e não
  refletiu"). Causa: botão sem trava, servidor sem validação e o card de quem clicou só atualizava pelo push
  (erro do listener só ia para o log). Reproduzido no navegador local com o código antigo: duplo clique e dois
  cliques simultâneos gravavam SEPARAR 2x. Corrigido em três camadas: (1) `TaskService.executeStep` trava a linha
  (`TaskRepository.lockForExecution`, `SELECT ... FOR UPDATE`) e recusa com `TaskConflictException` se a tarefa mudou
  desde que o card foi exibido (`TaskStateSnapshot`: etapa atual + nº de eventos), se está finalizada ou se a etapa
  não está em `getAllowedNextSteps`; (2) o card de quem clicou é trocado pelo retorno do clique (`ChatView.applyTaskUpdate`,
  também usado pelo broadcast); na recusa, aviso com quem/quando registrou e card recarregado do banco; (3) botão com
  `setDisableOnClick`. Depois do fix: 1 evento em todos os cenários. NV: produção; eventos já duplicados seguem no banco.
  Armadilha local: perfil prod precisa de `SERVER_SERVLET_SESSION_COOKIE_SECURE=false` e `--vaadin.productionMode=false`.

- PR #73 (idempotência) mergeado; deploy #29 passou.
- **Política de sessão** (pedido: "X horas sem uso real", X único, editável pelo admin). Antes: aba aberta = logado
  para sempre (heartbeat de 5 min renova a sessão). `closeIdleSessions` do Vaadin **não serve**: fecha a UI mas deixa o
  login do Spring Security na sessão HTTP (recarregar = logado de novo; lido no fonte do flow-server 25.0.8). Feito:
  V40 `tb_system_settings` (padrão 480 min), `SessionPolicyService` (cache 1 min, 30 min–24 h, auditoria),
  `security/IdleSessionFilter` (antes do Spring Security; heartbeat/push/UIDL não renovam, navegação de página
  renova), `MainLayout.registerActivity` (@ClientCallable, revisado no `AccessCoverageTest`) e aba "Sessão" no
  Controle de Acesso. Verificado no navegador com X=2 min e heartbeat 20 s (mínimo baixado só no teste, revertido):
  aba parada volta ao login sozinha; aba em uso continua; recarregar após expirar continua no login. ITs: rodam com
  `IT_DATASOURCE_URL` (22 ok; 3 exigem Docker). NV: produção, celular/tablet (toque).
  Depois, a pedido ("30 min é pouco"): o filtro ajusta `maxInactiveInterval` da sessão HTTP para o mesmo X, então
  tela apagada/aba congelada não derruba mais em 30 min. Verificado com timeout padrão 1 min e X=2 min.

- PRs #74 e #75 (política de sessão) mergeados.
- **Colar lista em campo "Lista de Texto (Chips)"** (`TEXT_LIST`, `MultiSelectComboBox` no `ChatView`): o navegador
  juntava as linhas coladas com espaço num chip só (reproduzido). Agora colar texto com quebra de linha/tabulação cria
  um chip por linha (`utils/PastedListUtils`: trim, ignora vazias, mantém ordem e zeros à esquerda; repetidos ignorados)
  via listener `paste` no cliente → evento `nk-paste-list`. Valor único continua indo para o campo. A cópia (criação,
  clique no card, resposta de etapa) já saía um por linha. Verificado no navegador local. NV: lista colada direto do
  SAP GUI (testado com texto CRLF equivalente); lista SAP com separador `|` não é tratada.

## 6. Tarefa em andamento
Último pedido de trabalho: acompanhar o deploy depois do merge do #57. Concluído: #23 passou. **Próximo passo concreto**: (1) avisar o usuário que o #23 passou; (2) pedir/checar que o site responde e que o login funciona; (3) lembrar de copiar `nginx/default.conf` para a VPS. Depois disso, o usuário escolhe a prioridade da seção 10 (ele ainda não escolheu).

## 7. Decisões (e por quê)
- **RBAC próprio, não `@RolesAllowed`**: catálogo fixo `AccessResource` (HOME, CHAT, CHAT_MODERATION, TASKS, GENERAL_REPORT, STORE_REPORT, STORE_REPORT_CONFIG, TEMPLATES, GROUPS, USERS, ACCESS_CONTROL) × `AccessLevel` READ/WRITE (WRITE implica READ). **Um perfil por usuário**; exceções só por **concessão aditiva** com prazo (≤90 dias, `neokioski.access.max-grant-days`) e motivo (≥5 chars), avaliada na hora da decisão (sem job); cache de 15 s em `AccessService`. Perfil "Administrador" (`systemProfile`) = super admin, imutável. Descartados: múltiplos perfis por usuário, "negar" em exceção (complexo de explicar), expirar por job (falha silenciosa).
- **Quem tem escrita em ACCESS_CONTROL concede/revoga QUALQUER permissão** (decisão explícita do usuário; eu havia lido o pedido ao contrário e endurecido, depois revertido). Limites que ficaram: sem autoconcessão nem troca do próprio perfil; perfil de sistema só por super admin; anti-lockout; último super admin ativo protegido; atribuir perfil exige também ACCESS_CONTROL:WRITE (evita promoção via colega).
- **Enforcement em duas camadas**: views com `@PermitAll` + `@RequiresAccess` (guard por navegação); escritas nos serviços com `@PreAuthorize("@accessService.canWrite('RECURSO')")`. Leitura **não** é protegida no serviço (UI-only); `AccessCoverageTest` valida as duas e lista `@ClientCallable` revisados.
- **Enum `Role` removido**: o perfil também define "setor responsável" e "perfis que ouvem alertas"; V38 mapeia por **nome** (Administrador/Comercial/Logística). Se um perfil inicial foi renomeado antes da V38, o mapeamento é perdido (documentado).
- **Senha**: mínimo 10, ≤72 bytes, 4 classes (qualquer não alfanumérico é símbolo), sem o usuário; vale na UI e no servidor. Senha definida por admin → `must_change_password`. Contas semeadas na V1 (`flpmcd`, `rbnmcd`, `mrnbdn`) só são forçadas a trocar; **hashes não invalidados** (trancaria o único admin). Os hashes seguem no histórico do git.
- **Bloqueio de login**: 5 falhas/15 min → usuário bloqueado 15 min; 20 falhas/IP → IP bloqueado; em memória (uma instância). nginx `limit_req` 30/min só em `POST /login`.
- **Headers**: filtro eager (`EagerSecurityHeadersFilter`) porque o gravador padrão do Spring não atua nas respostas 200 do Vaadin; CSP **sem `script-src`** (Vaadin precisa de inline/eval + CDN); HSTS sem `includeSubDomains`.
- **XSS**: textos de usuário nunca em `innerHTML`; `ChartSafety` neutraliza `<` `>` em `name/x/categories/labels` porque o Apex 8.x injeta tooltips via `innerHTML`.
- **Usuário de migração**: opt-in via `SPRING_FLYWAY_USER/PASSWORD` no compose da **VPS**, não no YAML (ver Armadilhas). Procedimento para banco existente em `SEGURANCA.md` (testado em Postgres local).
- **Descartados**: force-push (negado pelo ambiente; usar merge), criar branch nova (proibido pela regra de branch), pin do ApexCharts (não testável aqui), `script-src` restrito, ignorar Dependabot por completo.

## 8. Armadilhas
- **Deploy não copia `docker-compose.yml` nem `nginx/default.conf` para a VPS** (só `docker compose pull app`). `application-prod.yml` só pode usar `SPRING_DATASOURCE_*`, `APP_PROFILE`, `TZ`. Incidente: `${DATASOURCE_USERNAME_PROD}` como default de `spring.flyway.user` ficou literal → `FATAL: password authentication failed for user "${DATASOURCE_USERNAME_PROD}"`, app em loop, nginx 502. Guarda: `ProdConfigPlaceholdersTest`.
- **Dependabot mergeou `jackson-bom` 2.23.0** → `NoClassDefFoundError: com/fasterxml/jackson/annotation/JsonSerializeAs` (Flyway não inicializa; `jackson-annotations` fica 2.20 porque o Boot gerencia). Revertido para 2.18.2; Dependabot ignora minor/major do BOM.
- **Não há CI em PR** (`deploy.yml` só em push na `main`): #40 e #55 entraram sem teste. Proposta de workflow `pull_request` foi oferecida e **não aprovada**.
- `target/` guarda `.class` antigos: após remover classe (ex.: `Role`), `mvn compile` fica falsamente verde; usar `mvn clean`.
- Surefire não roda `*IT`. `NeokioskiApplicationTests`/`CheckDBTest` usam Testcontainers (erro local esperado). Postgres local em `trust` gera erros diferentes da prod (`role ... does not exist` vs falha de senha).
- `AccessControlIT`: após `flyway.clean()` o cache L2 guarda entidades antigas (ids reiniciam): `entityManagerFactory.getCache().evictAll()`. Migrations antigas semeiam usuários (V1): o IT faz `DELETE FROM tb_users`. Usuários de fixture precisam de hash de aparência BCrypt (`$2a$10$...`), senão `UserService.save` aplica a política de senha.
- MockMvc não alcança páginas servidas pelo Vaadin (`No servlet with name 'springServlet' defined in web.xml`): testar headers/redirects por um caminho respondido pela cadeia de segurança (ex.: `/h2-console/`, 302).
- `@EntityGraph(attributePaths=...)` e JPQL em string não são checados em compilação: renomear atributo quebrou `TaskTemplateRepository` (`alertRoles`) sem erro de build.
- JPQL do `User` usa o nome do campo `isActive`. `TaskTemplate` carrega perfis `LAZY` (sem open-in-view): inicializar dentro do serviço.
- `AccessService.currentUser()` ignora usuário inativo/excluído: fixtures sem `setActive(true)` caem em "acesso negado" (ex.: `ChatPerformanceIT`).
- Vaadin `LoginForm` faz `POST /login`; em MockMvc precisa de `csrf()`. IP real vem de `server.forward-headers-strategy: native` (nginx → `X-Forwarded-For`); o bloqueio por IP depende disso (NV em produção).
- Excel: valores entram como string (sem risco de fórmula). Word cloud usa `innerText` (seguro); a tabela de comentários e o tooltip eram os pontos vulneráveis.

## 9. Preferências do usuário
- Português; respostas diretas, com seções curtas. Pediu avaliação antes de implementar ("não implemente ainda") e depois "implemente TUDO"/"corrija": verbo de ação = executar até o fim, com testes.
- Quer estimativas **para mim** (IA), não para humanos, e ser avisado do que não consegui verificar.
- Valoriza prova real: reproduzir o erro antes de corrigir, testar no navegador/banco, e dizer o que ficou sem verificar.
- **PR só quando pedir explicitamente** ("faz o pr", "abre o PR…"); quer que eu acompanhe CI/deploy quando solicitado e avise o resultado.
- Commits em português, terminando com as linhas de atribuição exigidas pelo harness (Co-Authored-By + Claude-Session); corpo de PR termina com a linha "Generated with Claude Code" e o link da sessão. Um hook de Stop pede commit+push de mudanças pendentes.
- Código: comentários e mensagens de UI em português; manter o estilo existente (Javadoc verboso).
- Não colocar senhas/hashes/tokens em arquivos do repositório. A senha do usuário dev local foi entregue no chat (não repetir).

## 10. Pendências (prioridade)
1. Confirmar com o usuário o resultado do deploy #23 e que a produção responde; lembrar da troca de senha forçada (V39) e de `nginx -t` + copiar `nginx/default.conf` para a VPS.
2. Workflow de CI em PR (`pull_request` → `mvn test -B`), aguardando aprovação; considerar incluir os ITs (failsafe) no CI.
3. Fixar versão do ApexCharts (+ SRI) no CDN (`HomeView` `@JavaScript` e `TaskDetailsDialog`), validando os gráficos de verdade no navegador.
4. Trocar as senhas das contas semeadas na V1 (hashes no histórico do git) — decisão do usuário.
5. Melhorias propostas e **não iniciadas** (usuário não priorizou): alertas por tempo persistidos no banco com trava (hoje `TaskScheduler` em memória); ciclo de vida de tarefa (cancelar com motivo, reabrir, reatribuir setor); 2FA; notificação fora do navegador (web push/e-mail, escalonamento); SLA com calendário comercial/pausa; anexos; versionar templates e auditar mudanças; retenção/LGPD; Actuator/health; quebrar `ChatView` e `TaskTemplateEditorView`.
6. Opcional: ativar usuário de migração separado na produção (`SEGURANCA.md`).
- **Dúvida em aberto** (precisa do usuário): o que fazer com alertas por tempo vencidos enquanto a aplicação estava fora (disparar na volta ou descartar), antes de persistir os alertas.
