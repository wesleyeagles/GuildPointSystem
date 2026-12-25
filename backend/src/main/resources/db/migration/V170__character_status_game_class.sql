-- Classe do personagem lida do jogo pela DLL (nome do cliente, ex.: ASSASSIN), para os icones de classe na janela de PT.
-- Null = DLL antes da 2.2.0: vale a classe do perfil do site.
ALTER TABLE character_status ADD COLUMN game_class VARCHAR(32);
