-- Nick com espaço no começo/fim não batia com o nome do personagem enviado pela DLL
-- ("Personagem sem conta aprovada no site"). O site passa a gravar sem os espaços; aqui limpa os antigos.
UPDATE member
SET nickname = regexp_replace(nickname, '^\s+|\s+$', '', 'g')
WHERE nickname ~ '^\s|\s$';
