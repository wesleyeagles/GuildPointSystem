ALTER TABLE auto_point_rule
    ADD COLUMN shout_weekdays integer NOT NULL DEFAULT 127
    CHECK (shout_weekdays BETWEEN 0 AND 127);
