-- Evento de Ano Novo 2027 da Cerberus (thread 33440).

-- Páginas https://cerberus-games.com/tree/* lidas pelas DLLs (a Cerberus barra o IP do site): a última boa de cada
-- uma, para o painel não ficar vazio depois de reiniciar o backend. code = tipo*3 + raça (NewYearService.PAGES).
CREATE TABLE new_year_page (
    code     SMALLINT PRIMARY KEY,
    html     TEXT        NOT NULL,
    read_at  TIMESTAMPTZ NOT NULL
);

-- Evolução dos enfeites de cada raça (uma linha quando nível ou pontos mudam). type: 0 Toys, 1 Garland, 2 Star.
CREATE TABLE new_year_decoration_sample (
    id       BIGSERIAL PRIMARY KEY,
    race     SMALLINT    NOT NULL,
    type     SMALLINT    NOT NULL,
    level    SMALLINT    NOT NULL,
    points   INT,
    needed   INT,
    read_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_new_year_decoration_sample ON new_year_decoration_sample (race, type, read_at);

-- Quests do evento feitas por membro e dia (Brasília), contadas pela DLL: cada Random Reward Box (lvl.N) que entra nas
-- bolsas é uma quest entregue. level = N (nível de Toys da quest). points = pontos do site dados por elas.
CREATE TABLE new_year_quest (
    member_id BIGINT   NOT NULL REFERENCES member(id) ON DELETE CASCADE,
    day       DATE     NOT NULL,
    level     SMALLINT NOT NULL,
    count     INT      NOT NULL DEFAULT 0,
    points    INT      NOT NULL DEFAULT 0,
    PRIMARY KEY (member_id, day, level)
);

-- Pontos do site por quest do evento (Admin+ na página Ano Novo). 0 = desligado.
CREATE TABLE new_year_config (
    id             SMALLINT PRIMARY KEY CHECK (id = 1),
    quest_points   INT         NOT NULL DEFAULT 0,
    daily_cap      INT         NOT NULL DEFAULT 0,
    updated_by     VARCHAR(64),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO new_year_config (id) VALUES (1);

-- Rally nas árvores de Ano Novo (White Hole, Ether): regras prontas e DESLIGADAS em Admin → Pontos automáticos.
-- A árvore nasce toda hora :30 (Brasília); estas são as do horário nobre. O Admin liga as que quiser e escolhe os pontos.
INSERT INTO auto_point_rule (code, label, enabled, shouts_before, shout, shout_en,
                             rg_enabled, rg_at, rg_map, rg_regions, rg_points)
VALUES ('NY_TREE_1930', 'Árvore de Ano Novo 19:30', FALSE, '10,3',
        'Árvore de Ano Novo no White Hole (Ether) às 19:30, venha!',
        'New Year Tree at White Hole (Ether) at 05:30 (Jakarta time), come!',
        TRUE, '19:32', 'Ether of Heaven', 'White Hole', 2),
       ('NY_TREE_2030', 'Árvore de Ano Novo 20:30', FALSE, '10,3',
        'Árvore de Ano Novo no White Hole (Ether) às 20:30, venha!',
        'New Year Tree at White Hole (Ether) at 06:30 (Jakarta time), come!',
        TRUE, '20:32', 'Ether of Heaven', 'White Hole', 2),
       ('NY_TREE_2130', 'Árvore de Ano Novo 21:30', FALSE, '10,3',
        'Árvore de Ano Novo no White Hole (Ether) às 21:30, venha!',
        'New Year Tree at White Hole (Ether) at 07:30 (Jakarta time), come!',
        TRUE, '21:32', 'Ether of Heaven', 'White Hole', 2),
       ('NY_TREE_2230', 'Árvore de Ano Novo 22:30', FALSE, '10,3',
        'Árvore de Ano Novo no White Hole (Ether) às 22:30, venha!',
        'New Year Tree at White Hole (Ether) at 08:30 (Jakarta time), come!',
        TRUE, '22:32', 'Ether of Heaven', 'White Hole', 2)
ON CONFLICT (code) DO NOTHING;
