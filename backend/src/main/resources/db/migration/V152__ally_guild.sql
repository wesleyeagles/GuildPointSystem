-- Guilds aliadas: mesma lista do radar (Admin → DLL), marcadas com ally = true. A DLL 1.64.0+ (fx=7) recebe
-- "A<TAB>guild" e desenha a barra de HP em cima de quem é dessas guilds. O nome continua único na tabela:
-- uma guild não pode ser inimiga e aliada ao mesmo tempo.
ALTER TABLE enemy_guild ADD COLUMN ally BOOLEAN NOT NULL DEFAULT false;
