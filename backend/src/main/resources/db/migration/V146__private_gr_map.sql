CREATE TABLE gr_map_viewer (
    member_id BIGINT PRIMARY KEY REFERENCES member(id),
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Bind existing unambiguous eligible accounts ONCE by ID, never trust request nicknames.
INSERT INTO gr_map_viewer(member_id)
SELECT min(id) FROM member
WHERE lower(nickname) IN ('meow','assassino')
  AND status='APROVADO' AND profile_complete=true
  AND deleted_at IS NULL AND suspended_at IS NULL
GROUP BY lower(nickname) HAVING count(*)=1;
