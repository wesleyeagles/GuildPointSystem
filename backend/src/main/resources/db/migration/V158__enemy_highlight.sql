-- Inimigos em destaque (DLL 1.89.0): o Admin escolhe pelo nick do jogo um ícone que fica em cima do ponto vermelho
-- dele no Mapa Geral e no mapa do jogo (M), e esse ponto fica por cima dos outros. icon: 1 coroa, 2 caveira,
-- 3 estrela, 4 X.
CREATE TABLE enemy_highlight (
    id         BIGSERIAL PRIMARY KEY,
    nick       VARCHAR(16) NOT NULL,
    icon       SMALLINT    NOT NULL DEFAULT 1 CHECK (icon BETWEEN 1 AND 4),
    created_by BIGINT REFERENCES member(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_enemy_highlight_nick ON enemy_highlight (lower(nick));
