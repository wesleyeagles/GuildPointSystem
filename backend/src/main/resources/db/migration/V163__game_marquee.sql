-- Tarja (marquee) no jogo: o Líder/Administrador liga pela DLL (Configurações > TARJA) e ela passa
-- no alto ou embaixo da tela de todos os membros com a DLL. Só uma tarja (id = 1).
CREATE TABLE game_marquee (
    id               SMALLINT     PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    text             VARCHAR(200) NOT NULL,
    text_en          VARCHAR(400),
    playing          BOOLEAN      NOT NULL,
    position         VARCHAR(6)   NOT NULL CHECK (position IN ('TOP', 'BOTTOM')),
    height           INT          NOT NULL,
    font_size        INT          NOT NULL,
    speed            INT          NOT NULL,
    background       CHAR(6)      NOT NULL,
    background_alpha INT          NOT NULL,
    color            CHAR(6)      NOT NULL,
    version          BIGINT       NOT NULL,
    updated_by       VARCHAR(64),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
