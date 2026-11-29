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

## Regras anti-escalada

- Só se concede/acrescenta o que o próprio ator possui **no perfil** (concessão temporária não se repassa).
- Ninguém concede a si mesmo nem altera o próprio perfil.
- Acesso ao próprio Controle de Acesso só é concedido por super administrador.
- Prazo obrigatório, no futuro e limitado por `neokioski.access.max-grant-days` (padrão 90); motivo obrigatório (mín. 5 caracteres).
- O último super administrador ativo não pode ser rebaixado, desativado, excluído nem anonimizado.
- Perfil em uso não pode ser excluído.

## Adicionar um recurso novo

1. Incluir o valor em `AccessResource` (rótulo, descrição e o que Leitura/Escrita permitem; `null` em escrita se não houver ação de escrita).
2. Anotar a view com `@RequiresAccess` e os métodos de escrita do serviço com `@PreAuthorize`.
3. Se algum perfil não administrador deve ter o recurso, dar a permissão pela tela (o perfil Administrador já recebe automaticamente).

## Função operacional vs. perfil de acesso

`Role` (Comercial/Logística/Administrador) continua existindo como **função operacional** (responsável por etapas, destino de alertas). Quem decide o que o usuário pode acessar é o **perfil de acesso**. Os perfis iniciais (migration V37) reproduzem o acesso anterior: usuários existentes foram migrados para o perfil equivalente à sua `Role`.
