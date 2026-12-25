-- PvP dos membros (DLL 2.0.0+): Top Killers, Hall of Shame e Histórico na janela do jogo. A DLL de quem matou manda a
-- kill e a de quem morreu manda a morte; as duas pontas da mesma morte viram uma linha só.
CREATE TABLE pvp_kill (
    id               BIGSERIAL PRIMARY KEY,
    -- Nosso membro que matou (null = matador de fora ou desconhecido).
    killer_member_id BIGINT      REFERENCES member(id) ON DELETE SET NULL,
    -- Nome no jogo; null = matador desconhecido (veneno, trap/torre sem dono).
    killer_name      VARCHAR(32),
    killer_guild     VARCHAR(16),
    victim_member_id BIGINT      REFERENCES member(id) ON DELETE SET NULL,
    victim_name      VARCHAR(32) NOT NULL,
    victim_guild     VARCHAR(16),
    map_name         VARCHAR(64),
    -- Fogo amigo: os dois lados são nossos (membros ou guild aliada). Só aparece no Histórico.
    friendly         BOOLEAN     NOT NULL DEFAULT false,
    -- Kill que soma no Top Killers (a mesma vítima de novo em menos de 3 min não soma).
    kill_counts      BOOLEAN     NOT NULL DEFAULT false,
    occurred_at      TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_pvp_kill_at ON pvp_kill(occurred_at DESC);
CREATE INDEX idx_pvp_kill_victim ON pvp_kill(lower(victim_name), occurred_at DESC);
