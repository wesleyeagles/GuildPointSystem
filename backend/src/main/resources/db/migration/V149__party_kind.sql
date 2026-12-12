-- Separate boards: EXP (farm) and BD (Battle Dungeon). Each PT and each waiting-list entry belongs to one.
ALTER TABLE party ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'EXP';
ALTER TABLE party ADD CONSTRAINT chk_party_kind CHECK (kind IN ('EXP', 'BD'));
ALTER TABLE party_lfg ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'EXP';
ALTER TABLE party_lfg ADD CONSTRAINT chk_party_lfg_kind CHECK (kind IN ('EXP', 'BD'));
