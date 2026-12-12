-- Inventário do membro (DLL 1.69.0+): a DLL lê as 5 bolsas do personagem e manda a cópia inteira quando muda.
-- Só a última cópia de cada membro; quem vê é Administrador+ (perfil do membro).
CREATE TABLE member_inventory (
    member_id   BIGINT PRIMARY KEY REFERENCES member(id) ON DELETE CASCADE,
    "character" VARCHAR(32) NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);

-- bag 0..4 e slot 0..19 como no jogo; code = o código do item sem o prefixo da tabela ("csa02" de iicsa02), nulo se a
-- DLL não decodificou.
CREATE TABLE member_inventory_item (
    member_id BIGINT NOT NULL REFERENCES member_inventory(member_id) ON DELETE CASCADE,
    bag       SMALLINT NOT NULL CHECK (bag BETWEEN 0 AND 4),
    slot      SMALLINT NOT NULL CHECK (slot BETWEEN 0 AND 19),
    item      VARCHAR(64) NOT NULL,
    code      VARCHAR(5),
    quantity  INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 9999),
    PRIMARY KEY (member_id, bag, slot)
);

-- Ícone pelo nome que vem do jogo.
CREATE INDEX idx_game_lua_item_lower_name ON game_lua_item (lower(name));
