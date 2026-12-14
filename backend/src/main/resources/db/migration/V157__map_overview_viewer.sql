-- Mapa geral da DLL (1.84.0): além de Líder/Administrador da Cerberus (sempre), quem o Admin libera pelo nome do
-- personagem no jogo, inclusive líderes das guilds aliadas que usam a DLL allyinfo (sem conta no site).
CREATE TABLE map_overview_viewer (
    id             BIGSERIAL PRIMARY KEY,
    character_name VARCHAR(32) NOT NULL,
    note           VARCHAR(60),                  -- "Líder da Energy"
    created_by     BIGINT REFERENCES member(id) ON DELETE SET NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_map_overview_viewer_name ON map_overview_viewer (lower(character_name));

-- Canal da DLL publicada: "cerberus" (a nossa) ou "allyinfo" (a dos aliados, só o mapa geral). Cada DLL só pergunta
-- pelo próprio canal, então a dos aliados nunca baixa a nossa nem o contrário.
ALTER TABLE dll_release ADD COLUMN channel VARCHAR(20) NOT NULL DEFAULT 'cerberus';
CREATE INDEX idx_dll_release_channel ON dll_release (channel, published_at DESC);

-- A versão passa a ser única dentro do canal (a allyinfo começa em 1.0.0, que a nossa já usou).
ALTER TABLE dll_release DROP CONSTRAINT IF EXISTS dll_release_version_key;
CREATE UNIQUE INDEX ux_dll_release_channel_version ON dll_release (channel, version);
