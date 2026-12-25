-- Killfeed no jogo (DLL 2.1.0+): raça de quem matou e de quem morreu, para o símbolo ao lado do nick de quem é de fora.
-- 1 Bellato, 2 Cora, 4 Accretia; null = a DLL não soube (ou é antiga).
ALTER TABLE pvp_kill ADD COLUMN killer_race SMALLINT, ADD COLUMN victim_race SMALLINT;
