# Controle de acesso (perfis + permissões temporárias)

Tela: **Controle de Acesso** (`/controle-acesso`), com três abas.

| Aba | O que faz |
|---|---|
| Perfis | Matriz **Leitura / Escrita** por recurso para cada perfil. Escrita inclui leitura. |
| Exceções por usuário | Mesma matriz, para conceder permissões **extras e temporárias** a um usuário (ex.: cobertura de férias). Exige prazo e motivo. |
| Auditoria | Quem criou/alterou perfis e concedeu/revogou permissões, e quando. |

## Como a permissão é calculada

`efetiva = permissões do perfil do usuário ∪ concessões temporárias vigentes`

- A vigência é avaliada **no momento da decisão** (não há job): vencida, a concessão deixa de valer.
- Concessões são **só aditivas** (nunca retiram o que o perfil dá).
- O perfil **Administrador** é o super administrador: tem tudo (inclusive recursos futuros) e é imutável.
- O catálogo de recursos é fixo em código (`AccessResource`); a tela só decide quem pode ler/escrever em cada um.

## Onde é aplicado

- **Telas**: `@RequiresAccess(AccessResource.X)` + `@PermitAll` em cada view (`AccessRouteGuard` valida a cada navegação). O menu lateral só mostra o que o usuário pode ler.
- **Servidor**: métodos que alteram dados têm `@PreAuthorize("@accessService.canWrite('RECURSO')")`. Esconder botão não é segurança; o serviço também barra.
- `AccessCoverageTest` falha se uma view nova ficar sem `@RequiresAccess` ou se um `@PreAuthorize` apontar para recurso inexistente.

## Regras de administração

Quem tem **escrita em Controle de Acesso** administra o acesso de todos: concede e revoga **qualquer** permissão, cria/edita/exclui perfis e atribui perfis a usuários, **mesmo para permissões que ele próprio não possui**. Os limites são de segurança operacional:

- Ninguém concede permissão a si mesmo nem altera o próprio perfil.
- O perfil **Administrador** (sistema) é imutável e indelével; só um super administrador o atribui ou retira de alguém.
- Não se remove do próprio perfil a permissão de administrar o Controle de Acesso (evita trancar-se para fora).
- Concessão temporária exige prazo no futuro, limitado por `neokioski.access.max-grant-days` (padrão 90), e motivo (mín. 5 caracteres).
- O último super administrador ativo não pode ser rebaixado, desativado, excluído nem anonimizado.
- Perfil em uso não pode ser excluído.
- Atribuir perfil a um usuário exige, além de escrita em Usuários, escrita em Controle de Acesso.

## Adicionar um recurso novo

1. Incluir o valor em `AccessResource` (rótulo, descrição e o que Leitura/Escrita permitem; `null` em escrita se não houver ação de escrita).
2. Anotar a view com `@RequiresAccess` e os métodos de escrita do serviço com `@PreAuthorize`.
3. Se algum perfil não administrador deve ter o recurso, dar a permissão pela tela (o perfil Administrador já recebe automaticamente).

## Perfil substitui o antigo enum `Role`

O enum `Role` (Administrador/Comercial/Logística) foi removido. O **perfil de acesso** passa a ser o único conceito, e serve para duas coisas:

- **Acesso**: o que o usuário pode ler/escrever (matriz acima).
- **Setor**: "Setor Responsável" do template/etapa e "Perfis que ouvem" nos alertas apontam para perfis. Criar um perfil novo já o disponibiliza nesses combos.

Migration `V38`: usuários, responsável de template/etapa e perfis de alerta migram do enum para os perfis iniciais (por nome: `ADMIN`→Administrador, `SELLER`→Comercial, `LOGISTICS`→Logística). Usuários sem perfil/role recebem o perfil menos privilegiado (Comercial). O campo `alert_roles` das mensagens de chat passa a guardar **ids de perfil** separados por vírgula (ex.: `2,1`; vazio = todos).

> A V38 localiza os perfis pelos nomes criados na V37. Se algum perfil inicial tiver sido **renomeado** antes de aplicar a V38, o mapeamento daquele perfil é ignorado (responsável/alerta ficam em branco; o usuário cai no perfil menos privilegiado). Aplique as duas migrations juntas ou revise manualmente nesse caso.
