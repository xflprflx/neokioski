-- Configurações gerais do sistema editáveis pelo administrador (chave/valor).
-- Primeira configuração: tempo sem uso real (em minutos) após o qual a sessão do usuário é encerrada.
-- Valor inicial: 8 horas (um turno). Alterável na tela Controle de Acesso > Sessão.

CREATE TABLE tb_system_settings
(
    setting_key character varying(100) NOT NULL,
    setting_value character varying(255) NOT NULL,
    updated_at timestamp(6) with time zone,
    updated_by character varying(100),
    CONSTRAINT tb_system_settings_pkey PRIMARY KEY (setting_key)
);

INSERT INTO tb_system_settings (setting_key, setting_value) VALUES ('session.idle-timeout-minutes', '480');
