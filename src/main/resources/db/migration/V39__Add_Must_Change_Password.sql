-- Troca de senha obrigatória no próximo login.
-- Marcada quando um administrador define/gera a senha de alguém (ele a conhece) e para as contas semeadas pela V1,
-- cujos hashes BCrypt estão no repositório.
ALTER TABLE tb_users ADD COLUMN must_change_password boolean NOT NULL DEFAULT false;

UPDATE tb_users SET must_change_password = true WHERE username IN ('flpmcd', 'rbnmcd', 'mrnbdn');
