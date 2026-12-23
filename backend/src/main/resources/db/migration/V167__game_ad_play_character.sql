-- AD no jogo: além dos membros, nicks de personagens de fora da guild (aliados com a DLL allyinfo 1.5.0+) que também
-- recebem o "Tocar agora". Guardado em minúsculas; vale junto com "todos os membros" ou com a lista de membros.
CREATE TABLE game_ad_play_character (
    character_name VARCHAR(40) PRIMARY KEY
);
