package com.xflprflx.neokioski.models.enums;

/**
 * Catálogo fixo dos recursos protegidos pelo controle de acesso. Os recursos não são criados
 * pela interface: o administrador apenas decide quem pode ler e/ou escrever em cada um.
 */
public enum AccessResource {
    HOME("Início", "Dashboard inicial", "Visualizar o dashboard", null),
    CHAT("Chat", "Conversas dos grupos", "Ler mensagens dos grupos", "Enviar mensagens, reagir e editar as próprias"),
    CHAT_MODERATION("Chat – Moderação", "Moderação de conversas", "Ver histórico de edições e mensagens excluídas", "Excluir mensagens de outros usuários"),
    TASKS("Tarefas", "Tarefas dos grupos", "Visualizar tarefas", "Criar tarefas e executar etapas"),
    GENERAL_REPORT("Relatório Geral", "Relatório geral de tarefas", "Visualizar e exportar o relatório", null),
    STORE_REPORT("Relatório Loja", "Relatório de loja", "Visualizar e exportar o relatório", null),
    STORE_REPORT_CONFIG("Modelos de Relatório", "Configuração dos relatórios de loja", "Visualizar modelos", "Criar, editar e excluir modelos"),
    TEMPLATES("Templates", "Templates de tarefas", "Visualizar templates", "Criar, editar, excluir e restaurar templates"),
    GROUPS("Grupos", "Cadastro de grupos", "Visualizar grupos", "Criar, editar e excluir grupos"),
    USERS("Usuários", "Cadastro de usuários", "Visualizar usuários", "Criar, editar, excluir e anonimizar usuários"),
    ACCESS_CONTROL("Controle de Acesso", "Perfis e permissões temporárias", "Visualizar perfis e concessões", "Editar perfis e conceder permissões temporárias");

    private final String label;
    private final String description;
    private final String readHint;
    private final String writeHint;

    AccessResource(String label, String description, String readHint, String writeHint) {
        this.label = label;
        this.description = description;
        this.readHint = readHint;
        this.writeHint = writeHint;
    }

    public String getLabel() {
        return label;
    }

    public String getDescription() {
        return description;
    }

    /** Descrição do que o nível informado permite fazer neste recurso. */
    public String hint(AccessLevel level) {
        return level == AccessLevel.READ ? readHint : writeHint;
    }

    /** Indica se o recurso possui alguma ação de escrita configurável. */
    public boolean supportsWrite() {
        return writeHint != null;
    }
}
