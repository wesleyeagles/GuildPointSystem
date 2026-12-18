-- Controls only delivery of red enemy points; registered guilds and access remain unchanged.
CREATE TABLE enemy_radar_settings (
    id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    game_points_enabled BOOLEAN NOT NULL DEFAULT TRUE
);
INSERT INTO enemy_radar_settings (id) VALUES (1);
