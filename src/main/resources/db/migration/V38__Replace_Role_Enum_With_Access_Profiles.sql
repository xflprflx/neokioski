-- Remove o enum Role: usuários, responsáveis de etapa e alertas passam a referenciar perfis de acesso.
-- O mapeamento do enum para os perfis iniciais criados na V37 é feito pelo nome do perfil.

CREATE TEMPORARY TABLE tmp_role_map
(
    role character varying(20) PRIMARY KEY,
    profile_id bigint NOT NULL
);
INSERT INTO tmp_role_map SELECT 'ADMIN', id FROM tb_access_profiles WHERE name = 'Administrador';
INSERT INTO tmp_role_map SELECT 'SELLER', id FROM tb_access_profiles WHERE name = 'Comercial';
INSERT INTO tmp_role_map SELECT 'LOGISTICS', id FROM tb_access_profiles WHERE name = 'Logística';

-- ---------------------------------------------------------------- usuários
-- Quem ainda estiver sem perfil recebe o equivalente à role; sem role, o perfil menos privilegiado.
UPDATE tb_users u SET profile_id = m.profile_id
FROM tmp_role_map m
WHERE u.profile_id IS NULL AND u.role = m.role;

UPDATE tb_users
SET profile_id = COALESCE(
        (SELECT profile_id FROM tmp_role_map WHERE role = 'SELLER'),
        (SELECT id FROM tb_access_profiles WHERE system_profile = false ORDER BY id LIMIT 1))
WHERE profile_id IS NULL;

ALTER TABLE tb_users ALTER COLUMN profile_id SET NOT NULL;
ALTER TABLE tb_users DROP COLUMN role;

-- ---------------------------------------------------------------- responsáveis
ALTER TABLE tb_task_templates ADD COLUMN default_responsible_profile_id bigint;
ALTER TABLE tb_task_templates ADD CONSTRAINT fk_task_templates_responsible_profile
    FOREIGN KEY (default_responsible_profile_id) REFERENCES tb_access_profiles (id);
UPDATE tb_task_templates t SET default_responsible_profile_id = m.profile_id
FROM tmp_role_map m WHERE t.default_responsible_role = m.role;
ALTER TABLE tb_task_templates DROP COLUMN default_responsible_role;

ALTER TABLE tb_template_step_relations ADD COLUMN responsible_profile_id bigint;
ALTER TABLE tb_template_step_relations ADD CONSTRAINT fk_step_relations_responsible_profile
    FOREIGN KEY (responsible_profile_id) REFERENCES tb_access_profiles (id);
UPDATE tb_template_step_relations r SET responsible_profile_id = m.profile_id
FROM tmp_role_map m WHERE r.responsible_role = m.role;
ALTER TABLE tb_template_step_relations DROP COLUMN responsible_role;

-- ---------------------------------------------------------------- perfis que ouvem alertas
CREATE TABLE tb_task_alert_profiles
(
    task_alert_id bigint NOT NULL,
    profile_id bigint NOT NULL,
    CONSTRAINT tb_task_alert_profiles_pkey PRIMARY KEY (task_alert_id, profile_id),
    CONSTRAINT fk_task_alert_profiles_alert FOREIGN KEY (task_alert_id) REFERENCES tb_task_template_alerts (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_alert_profiles_profile FOREIGN KEY (profile_id) REFERENCES tb_access_profiles (id)
);
INSERT INTO tb_task_alert_profiles (task_alert_id, profile_id)
SELECT DISTINCT o.task_alert_id, m.profile_id FROM tb_task_alert_roles o JOIN tmp_role_map m ON m.role = o.role;
DROP TABLE tb_task_alert_roles;

CREATE TABLE tb_task_template_alert_profiles
(
    task_template_id bigint NOT NULL,
    profile_id bigint NOT NULL,
    CONSTRAINT tb_task_template_alert_profiles_pkey PRIMARY KEY (task_template_id, profile_id),
    CONSTRAINT fk_template_alert_profiles_template FOREIGN KEY (task_template_id) REFERENCES tb_task_templates (id) ON DELETE CASCADE,
    CONSTRAINT fk_template_alert_profiles_profile FOREIGN KEY (profile_id) REFERENCES tb_access_profiles (id)
);
INSERT INTO tb_task_template_alert_profiles (task_template_id, profile_id)
SELECT DISTINCT o.task_template_id, m.profile_id FROM tb_task_template_alert_roles o JOIN tmp_role_map m ON m.role = o.role;
DROP TABLE tb_task_template_alert_roles;

CREATE TABLE tb_template_step_relation_alert_profiles
(
    relation_id bigint NOT NULL,
    profile_id bigint NOT NULL,
    CONSTRAINT tb_template_step_relation_alert_profiles_pkey PRIMARY KEY (relation_id, profile_id),
    CONSTRAINT fk_step_relation_alert_profiles_relation FOREIGN KEY (relation_id) REFERENCES tb_template_step_relations (id) ON DELETE CASCADE,
    CONSTRAINT fk_step_relation_alert_profiles_profile FOREIGN KEY (profile_id) REFERENCES tb_access_profiles (id)
);
INSERT INTO tb_template_step_relation_alert_profiles (relation_id, profile_id)
SELECT DISTINCT o.relation_id, m.profile_id FROM tb_template_step_relation_alert_roles o JOIN tmp_role_map m ON m.role = o.role;
DROP TABLE tb_template_step_relation_alert_roles;

-- ---------------------------------------------------------------- mensagens de chat
-- tb_chat_messages.alert_roles guardava nomes de role separados por vírgula (ex.: "SELLER,ADMIN");
-- passa a guardar ids de perfil separados por vírgula (ex.: "2,1").
UPDATE tb_chat_messages c
SET alert_roles = (
    SELECT string_agg(m.profile_id::text, ',')
    FROM unnest(string_to_array(c.alert_roles, ',')) AS token
    JOIN tmp_role_map m ON m.role = upper(trim(token)))
WHERE c.alert_roles IS NOT NULL AND c.alert_roles <> '';

DROP TABLE tmp_role_map;
