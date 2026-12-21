-- Bloqueio de venda conforme a lista da guild no site da Cerberus em 21/12/2026 (passada pelo Líder).
-- "Web sell locked to <data>" -> bloqueado até a data; "Character selling alowed" -> sem bloqueio.
-- Casa pelo nick sem diferenciar caixa, só contas não excluídas. Daqui em diante o bot do canal
-- "bloqueio-de-contas" atualiza pelas prints.
WITH snapshot(nick, until) AS (VALUES
    ('xStrikerZ',     DATE '2026-12-26'),
    ('BabyZ',         DATE '2026-12-25'),
    ('xChubby',       NULL::date),
    ('PUQIMAY',       NULL),
    ('MagoHomem',     DATE '2027-01-14'),
    ('Pernoca',       DATE '2027-02-18'),
    ('Anubis',        DATE '2026-12-25'),
    ('Sabeta',        DATE '2026-12-22'),
    ('CLACK',         NULL),
    ('Lailaa',        NULL),
    ('NaughtyKid',    NULL),
    ('Aminesia',      DATE '2026-12-24'),
    ('Crackerzzz',    NULL),
    ('Vegetto',       DATE '2026-12-26'),
    ('Duke',          NULL),
    ('zChubby',       DATE '2026-12-27'),
    ('Sylla',         DATE '2026-12-24'),
    ('DPOY',          NULL),
    ('BlackBlood',    NULL),
    ('MrS',           NULL),
    ('xLucio',        DATE '2026-12-24'),
    ('MamaAL',        NULL),
    ('MiaL',          NULL),
    ('Twe',           NULL),
    ('pliq',          NULL),
    ('Alma',          DATE '2026-12-23'),
    ('Kiriko',        NULL),
    ('DarkScreaM',    DATE '2027-01-04'),
    ('ChunkerZ',      DATE '2027-01-15'),
    ('Lilith',        DATE '2027-01-02'),
    ('AngelSeven',    NULL),
    ('WakYeng',       DATE '2027-01-14'),
    ('Didi',          DATE '2026-12-31'),
    ('Juninho',       NULL),
    ('meow',          NULL),
    ('Felps',         DATE '2026-12-29'),
    ('Shimba',        DATE '2027-01-19'),
    ('CKP',           DATE '2027-01-05'),
    ('EliDabliu',     DATE '2026-12-28'),
    ('DanonaoGrosso', NULL),
    ('Coxinha',       DATE '2026-12-29'),
    ('EULCE',         NULL),
    ('MBG',           NULL),
    ('zCabulosa',     NULL),
    ('Sarrada',       NULL),
    ('ILSA',          DATE '2027-01-14'),
    ('Paca',          DATE '2027-01-11'),
    ('Sulis',         NULL),
    ('xHidee',        DATE '2026-12-28')
)
UPDATE member m
SET blocked_for_sell_until = s.until,
    updated_at = now()
FROM snapshot s
WHERE lower(m.nickname) = lower(s.nick)
  AND m.status <> 'EXCLUIDO'
  AND m.deleted_at IS NULL
  AND m.blocked_for_sell_until IS DISTINCT FROM s.until;
