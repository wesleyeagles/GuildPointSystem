-- Guild do jogo de cada personagem, como a DLL 1.67.0+ informa no /guild unificado (a cada 2 s com o jogo aberto).
-- O Buddy > Guild unificado usa para mostrar aos membros de uma guild aliada quem é da outra.
CREATE TABLE member_game_guild (
    character_name VARCHAR(32) PRIMARY KEY,
    guild_name VARCHAR(16) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
