#!/bin/bash
# ─────────────────────────────────────────────────────────────────────────────
# Script de inicialização do banco de dados.
# Executado automaticamente pelo PostgreSQL APENAS na primeira vez.
# ─────────────────────────────────────────────────────────────────────────────

set -e

if [ -n "${MIGRATION_DB_USER:-}" ]; then
    # ── Menor privilégio ───────────────────────────────────────────────────────
    # O usuário de migração é dono do schema (cria/altera tabelas via Flyway); o usuário da aplicação só lê e grava dados
    # e NÃO pode criar nem alterar tabelas. As permissões do app valem para tudo que o usuário de migração criar.
    echo "Criando usuário de migração ($MIGRATION_DB_USER) e usuário da aplicação sem DDL ($APP_DB_USER)"

    psql -v ON_ERROR_STOP=1 --username "postgres" --dbname "$POSTGRES_DB" <<-EOSQL
        CREATE USER $MIGRATION_DB_USER WITH PASSWORD '$MIGRATION_DB_PASSWORD';
        GRANT CONNECT ON DATABASE $POSTGRES_DB TO $MIGRATION_DB_USER;
        GRANT USAGE, CREATE ON SCHEMA public TO $MIGRATION_DB_USER;

        CREATE USER $APP_DB_USER WITH PASSWORD '$APP_DB_PASSWORD';
        GRANT CONNECT ON DATABASE $POSTGRES_DB TO $APP_DB_USER;
        GRANT USAGE ON SCHEMA public TO $APP_DB_USER;

        ALTER DEFAULT PRIVILEGES FOR ROLE $MIGRATION_DB_USER IN SCHEMA public
            GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO $APP_DB_USER;
        ALTER DEFAULT PRIVILEGES FOR ROLE $MIGRATION_DB_USER IN SCHEMA public
            GRANT USAGE, SELECT ON SEQUENCES TO $APP_DB_USER;
EOSQL

    echo "Usuários $MIGRATION_DB_USER e $APP_DB_USER criados com sucesso."
    exit 0
fi

echo "Criando usuário dedicado da aplicação: $APP_DB_USER"

psql -v ON_ERROR_STOP=1 --username "postgres" --dbname "$POSTGRES_DB" <<-EOSQL
    CREATE USER $APP_DB_USER WITH PASSWORD '$APP_DB_PASSWORD';
    GRANT CONNECT ON DATABASE $POSTGRES_DB TO $APP_DB_USER;
    GRANT USAGE, CREATE ON SCHEMA public TO $APP_DB_USER;
    GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO $APP_DB_USER;

    ALTER DEFAULT PRIVILEGES IN SCHEMA public
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO $APP_DB_USER;

    GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO $APP_DB_USER;

    ALTER DEFAULT PRIVILEGES IN SCHEMA public
        GRANT USAGE, SELECT ON SEQUENCES TO $APP_DB_USER;
EOSQL

echo "Usuário $APP_DB_USER criado com sucesso."