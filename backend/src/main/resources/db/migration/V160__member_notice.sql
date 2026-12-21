-- Avisos que esperam o membro: aparecem numa janela quando ele entra no site, até clicar em "Entendi".
-- Primeiro uso: AUCTION_REFUND (pontos devolvidos de leilões ganhos que foram cancelados).
CREATE TABLE member_notice (
    id         BIGSERIAL PRIMARY KEY,
    member_id  BIGINT      NOT NULL REFERENCES member(id) ON DELETE CASCADE,
    type       VARCHAR(40) NOT NULL,
    payload    JSONB       NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    seen_at    TIMESTAMPTZ
);
CREATE INDEX ix_member_notice_unseen ON member_notice (member_id) WHERE seen_at IS NULL;
