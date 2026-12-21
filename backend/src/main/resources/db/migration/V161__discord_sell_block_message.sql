-- Prints do canal "bloqueio-de-contas" que o bot já leu: evita ler duas vezes e marca de onde retomar
-- depois de um deploy (mensagens que chegaram com o bot fora do ar).
CREATE TABLE discord_sell_block_message (
    message_id        VARCHAR(32)  PRIMARY KEY,
    author_discord_id VARCHAR(32)  NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    detail            TEXT,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
