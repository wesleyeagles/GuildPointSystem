-- Chat+ (DLL 1.68.0): chat em grupo. Quem cria escolhe nome, prefixo e cor e convida pelo nick (pode ser de fora da
-- guild, como o ",Nick,Nick" do RF). As mensagens não ficam no banco: passam pela memória do site por alguns segundos.
CREATE TABLE chat_group (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(24) NOT NULL,
    prefix VARCHAR(8) NOT NULL,
    color INT NOT NULL DEFAULT 0,
    owner_name VARCHAR(16) NOT NULL,          -- nick do dono, minúsculo
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- status: INVITED (convite ainda não aceito) ou MEMBER.
CREATE TABLE chat_group_member (
    group_id BIGINT NOT NULL REFERENCES chat_group(id) ON DELETE CASCADE,
    character_name VARCHAR(16) NOT NULL,      -- minúsculo
    display_name VARCHAR(16) NOT NULL,        -- como foi digitado / como a DLL mandou
    status VARCHAR(8) NOT NULL,
    invited_by VARCHAR(16),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, character_name)
);
CREATE INDEX chat_group_member_character ON chat_group_member(character_name);
