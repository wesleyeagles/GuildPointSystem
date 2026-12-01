-- Fill the missing reference verified against Item.edf and the shipped sprite.
UPDATE game_lua_item
SET icon_id=148, sprite_sheet='/sprites/weapon.png', sprite_cols=32
WHERE lower(game_code)='iwluq47' AND category='WEAPON'
  AND NULLIF(btrim(sprite_sheet), '') IS NULL;
