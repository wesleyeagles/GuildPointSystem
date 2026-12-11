-- Rifts (Mystic/Fade) avisados no chat do jogo (DLL 1.70.1+): a DLL de quem viu o aviso manda; todas as DLLs pedem
-- a lista e desenham a bolinha no mapa, inclusive quem entrou no jogo depois do aviso.
CREATE TABLE rift_notice (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(80) NOT NULL,          -- "Mystic Rift (Caliana)"
    location    VARCHAR(64) NOT NULL,          -- como veio no aviso: "Ether", "SetteDesert", "Crag Mine"
    grid_x      SMALLINT NOT NULL CHECK (grid_x BETWEEN 3 AND 400),
    grid_y      SMALLINT NOT NULL CHECK (grid_y BETWEEN 3 AND 400),
    forms_at    TIMESTAMPTZ NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    ended_at    TIMESTAMPTZ,                   -- aviso de fim visto por alguma DLL
    reported_by BIGINT REFERENCES member(id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_rift_notice_active ON rift_notice (expires_at) WHERE ended_at IS NULL;
