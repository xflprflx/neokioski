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

## Login e senhas
- **Política única** (`PasswordPolicy`): 10 a 72 bytes, com maiúscula, minúscula, número e símbolo (qualquer caractere
  não alfanumérico), sem conter o nome de usuário. Vale na interface e **no servidor** (`UserService`).
- **Troca obrigatória** (`must_change_password`): senha definida por um administrador (cadastro, edição ou "Gerar Senha")
  e o super administrador inicial (`AdminBootstrap`) forçam a tela `/trocar-senha` no próximo acesso; nada mais abre até
  a troca (`AccessRouteGuard`). A senha temporária tem 14 caracteres.
- **Própria senha** só pelo botão "Senha" do topo (`/trocar-senha`, confere a senha atual). No cadastro de usuários o
  campo Senha e o "Gerar Senha" somem na própria conta e o `UserService` recusa: redefinir senha encerra as sessões do
  alvo e derrubaria a sessão em uso ("Invalid JSON response").
- **Sem usuários nas migrations**: a V1 não semeia mais contas (antes criava `flpmcd`, `rbnmcd`, `mrnbdn`, cujos hashes
  BCrypt continuam no histórico do git; não reutilize essas senhas). Banco novo = nenhum usuário; o primeiro acesso vem
  do `AdminBootstrap` (seção abaixo). `import.sql` (morto: com `ddl-auto: validate` o Hibernate não o executa) foi removido.
- **Força bruta** (`LoginAttemptService`): 5 falhas em 15 min bloqueiam o usuário por 15 min (nem a senha correta entra);
  20 falhas de um IP bloqueiam o envio do formulário desse IP. Mesma mensagem genérica para usuário inexistente.
  O estado é em memória (reiniciar zera; com várias instâncias cada uma conta separado). Redefinir a senha desbloqueia.
  Ajustável: `neokioski.security.login.{max-user-attempts,max-ip-attempts,window-minutes,lock-minutes}`.
- **nginx**: `limit_req` só no `POST /login` (30/min por IP, rajada de 20), como primeira barreira.

## Sessões
Desativar, excluir, anonimizar ou redefinir a senha de um usuário **encerra as sessões dele** (`UserSessionService` +
`SessionRegistry`): na próxima ação ele volta ao login. Mudanças de permissão valem na hora para quem opera (cache de 15 s).

**Tempo sem uso** (Controle de Acesso > Sessão; padrão 8 h, de 30 min a 24 h; tabela `tb_system_settings`, chave
`session.idle-timeout-minutes`): `IdleSessionFilter` encerra a sessão HTTP de quem passou desse tempo sem uso real.
Conta como uso abrir/recarregar página e mouse, teclado, toque ou rodinha (o `MainLayout` avisa o servidor no máximo
1x/min por `registerActivity`). Heartbeat do Vaadin, push e rolagem automática do chat **não** contam: sem isso, uma aba
aberta ficava logada para sempre. Com a aba parada, o próprio heartbeat (a cada 5 min) encerra a sessão e a tela volta
ao login. O tempo da sessão HTTP também segue o prazo (antes era o padrão de 30 min quando o navegador
parava de falar com o servidor: tablet com a tela apagada, aba em segundo plano, hibernação). Fechar o navegador
apaga o cookie de sessão e exige novo login. Deploy/reinício continua derrubando todas as sessões
(ficam em memória). Alterações vão para a auditoria (`SESSION_POLICY_UPDATED`).

## `@ClientCallable`
Métodos `@ClientCallable` são chamáveis direto pelo navegador, sem passar pelas telas. `AccessCoverageTest` mantém uma
lista dos revisados; um novo falha o teste até alguém conferir o acesso dentro do método e incluí-lo.

## Logs
Sem `System.out`/`System.err`/`printStackTrace` (guarda: `NoConsoleLoggingTest`); use SLF4J. Dados de usuário só em `debug`.

## Cadeia de suprimentos
- Actions do GitHub fixadas por **SHA** (comentário `# vN` indica a versão); o Dependabot (`.github/dependabot.yml`)
  propõe atualizações semanais de Maven, npm, Docker e Actions.
- ApexCharts ainda vem do CDN sem versão (`npm/apexcharts`). Fixar a versão é recomendado (ver acima).

## Usuário de migração separado (menor privilégio, opcional)
Por padrão a aplicação e o Flyway usam o mesmo usuário de banco, que tem `CREATE` no schema. **Nada muda se você não fizer
nada abaixo.** Para separar (o `application-prod.yml` não tem configuração própria para isso, de propósito: ver "Deploy"):

1. **Banco novo:** defina `MIGRATION_DB_USER` e `MIGRATION_DB_PASSWORD` no `.env` do servidor antes de criar o volume;
   o `init-db.sh` cria os dois usuários.
2. **Banco existente** (SQL como superusuário `postgres`, no banco da aplicação; faça backup antes):

```sql
CREATE USER migracao WITH PASSWORD '...';
GRANT CONNECT ON DATABASE <banco> TO migracao;
GRANT USAGE, CREATE ON SCHEMA public TO migracao;
REASSIGN OWNED BY <usuario_da_app> TO migracao;     -- tabelas, sequências e flyway_schema_history
REVOKE CREATE ON SCHEMA public FROM <usuario_da_app>;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO <usuario_da_app>;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO <usuario_da_app>;
ALTER DEFAULT PRIVILEGES FOR ROLE migracao IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO <usuario_da_app>;
ALTER DEFAULT PRIVILEGES FOR ROLE migracao IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO <usuario_da_app>;
```

3. No `docker-compose.yml` **da VPS**, no serviço `app`, acrescente `SPRING_FLYWAY_USER=migracao` e
   `SPRING_FLYWAY_PASSWORD=...` (variáveis nativas do Spring Boot). Testado: a aplicação continua lendo/gravando e perde o DDL.

## Super administrador inicial (`AdminBootstrap`)
Ao subir, se **não existir nenhum super administrador ativo** (perfil de sistema "Administrador", criado pela V37), a
aplicação cria um a partir de `NEOKIOSKI_BOOTSTRAP_ADMIN_USERNAME` / `NEOKIOSKI_BOOTSTRAP_ADMIN_PASSWORD` (nome opcional em
`NEOKIOSKI_BOOTSTRAP_ADMIN_NAME`, padrão "Administrador"), com troca de senha obrigatória. Se já existir um, as variáveis
são ignoradas: trocar o secret **não** altera senha de ninguém. Senha fora da política, login já ocupado ou variáveis
ausentes geram só log de erro/aviso (a aplicação sobe mesmo assim; procure `AdminBootstrap` em `docker logs neokioski_app`).

Em produção os valores vêm dos secrets do GitHub `ADMIN_BOOTSTRAP_USERNAME` e `ADMIN_BOOTSTRAP_PASSWORD`: o `deploy.yml`
os exporta na VPS e o `docker-compose.yml` repassa ao container. A senha **não pode conter aspas simples (`'`)**. Depois do
primeiro login, os secrets podem ser apagados.

## Zerar o banco de produção
Apaga tudo (tarefas, chat, templates, usuários). O banco recriado tem só: perfis Administrador/Comercial/Logística, o
modelo do Relatório Loja (V26) e o super administrador dos secrets.

1. Secrets `ADMIN_BOOTSTRAP_USERNAME`/`ADMIN_BOOTSTRAP_PASSWORD` no GitHub, e o `docker-compose.yml` da VPS com as duas
   linhas `NEOKIOSKI_BOOTSTRAP_ADMIN_*` no serviço `app`.
2. Backup: `docker exec neokioski_db pg_dumpall -U postgres > ~/backup-neokioski-$(date +%Y%m%d).sql`.
3. `docker compose stop app`, `docker compose rm -sf db`, `docker volume rm <projeto>_postgres_data` (nome exato em
   `docker volume ls`), `docker compose up -d db` (o `init-db.sh` roda de novo e recria o usuário da aplicação).
4. Deploy (push na `main`): a aplicação aplica V1..V39 no banco vazio e cria o super administrador.

A V1 foi editada (sem os inserts): um banco que já tinha a V1 antiga **não sobe** com a imagem nova (checksum do Flyway
diferente). Todo banco existente, inclusive de desenvolvimento, precisa ser zerado.

## Deploy: o que a imagem recebe
O pipeline só faz `docker compose pull app` e sobe o container: **o `docker-compose.yml` e o `nginx/default.conf` da VPS não
são atualizados pelo deploy**. Por isso o `application-prod.yml` só pode usar as variáveis que o compose **já instalado**
passa ao container (`SPRING_DATASOURCE_*`, `APP_PROFILE`, `TZ`; `NEOKIOSKI_BOOTSTRAP_ADMIN_*` é lido pelo código com padrão vazio). `ProdConfigPlaceholdersTest` falha se um placeholder novo
depender de outra variável. Mudanças em compose/nginx precisam ser copiadas para a VPS manualmente.
