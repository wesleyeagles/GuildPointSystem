-- Peças vestidas de cada personagem, como a DLL lê do jogo (2.5.0+): linhas "posição tabela registro upgrade ícone".
-- Só a última cópia; serve à janela "Equipamentos" do jogo (Ctrl+clique num membro da guild).
CREATE TABLE worn_gear (
    character_key VARCHAR(16) PRIMARY KEY, -- nick em minúsculas
    items         VARCHAR(600) NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL
);
