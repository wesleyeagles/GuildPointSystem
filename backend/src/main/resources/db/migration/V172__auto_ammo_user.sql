-- Munição automática da DLL (2.9.2+): função escondida; além do Líder, só os membros desta lista usam.
-- O Líder monta a lista dentro do jogo (Configurações > MUNIÇÃO). Começa vazia.
CREATE TABLE auto_ammo_user (
    member_id BIGINT PRIMARY KEY REFERENCES member(id) ON DELETE CASCADE,
    added_by  BIGINT REFERENCES member(id) ON DELETE SET NULL,
    added_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
