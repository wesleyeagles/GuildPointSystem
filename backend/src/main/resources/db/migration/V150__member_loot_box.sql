-- Conteúdo das caixas de recompensa (DLL 1.59.0+): abrir a caixa não escreve nada no chat, então a DLL compara as
-- bolsas antes e depois e manda "X opened CAIXA and got N ITEM". kind BOX; source = a caixa aberta
-- ("BD 50-65(55) Reward Box(st 1.4)", "2x ..." ou caixas diferentes juntas com " + "). Nulo nos outros tipos.
ALTER TABLE member_loot ADD COLUMN source VARCHAR(200);
