-- AD no jogo: o Administrador/Líder sobe um MP4 no site (Admin -> DLL) e manda tocar; a DLL 1.94.0+ de todos os
-- membros online baixa o vídeo e toca pequeno no canto esquerdo da tela, com som, sem botão de fechar.
-- "English Player" não recebe.
CREATE TABLE game_ad (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    file_data   BYTEA        NOT NULL,
    file_size   INT          NOT NULL,
    sha256      CHAR(64)     NOT NULL,
    uploaded_by BIGINT       REFERENCES member(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- O que está tocando agora (uma linha só). A DLL só toca se o "tocar" foi há pouco (GameAdService.PLAY_WINDOW).
CREATE TABLE game_ad_play (
    id         SMALLINT    PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    ad_id      BIGINT      NOT NULL REFERENCES game_ad(id) ON DELETE CASCADE,
    version    BIGINT      NOT NULL,
    started_by BIGINT      REFERENCES member(id),
    started_at TIMESTAMPTZ NOT NULL
);

-- Para quem: todos os membros ou só a lista escolhida no "Tocar agora" ("English Player" nunca recebe).
ALTER TABLE game_ad_play ADD COLUMN all_members BOOLEAN NOT NULL DEFAULT TRUE;
CREATE TABLE game_ad_play_member (
    member_id BIGINT PRIMARY KEY REFERENCES member(id) ON DELETE CASCADE
);
