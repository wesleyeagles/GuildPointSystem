"""Generate an additive Flyway migration using the verified local EDF reader.

python backend/scripts/generate-edf-auction-catalog.py --reader-dir /path/to/edf_converter \
    --item /path/to/Item.edf --locale /path/to/en-gb/NDItem.edf --output /path/to/new-migration.sql
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import sys
from collections import Counter

# Keep the existing catalog families and equipment level policy.
CATEGORIES = {1: 'UPPER', 2: 'LOWER', 3: 'GLOVES', 4: 'SHOES', 5: 'HELMET',
              6: 'WEAPON', 7: 'SHIELD', 9: 'RING', 10: 'AMULET', 13: 'POTION',
              17: 'RESOURCE', 20: 'BOOTY', 31: 'BOX'}
SPRITES = {'WEAPON': ('weapon', 32), 'SHIELD': ('shield', 8),
           'RING': ('ringseamulets', 128), 'AMULET': ('ringseamulets', 128),
           'RESOURCE': ('resource', 16), 'BOX': ('potion', 32)}
WEAPONS = ['Knife', 'Sword', 'Axe', 'Mace', 'Spear', 'Bow', 'Firearm', 'Launcher',
           'Throwing Knife', 'Staff', 'Mining Tool', 'Grenade Launcher']


def normalize(row, category, index):
    code = row['Code'].lower()
    level = row.get('LevelLim', row.get('LvLim', 0))
    equipment = category not in {'BOOTY', 'BOX', 'POTION', 'RESOURCE'}
    if row.get('IsExist') != 1 or row.get('IsExchange') != 1:
        return None
    if not re.fullmatch('[a-z0-9]{7}', code) or not row.get('Name', '').strip():
        return None
    if equipment and not 0 <= level <= 55:
        return None
    if category == 'WEAPON' and row.get('Type') not in range(len(WEAPONS)):
        raise ValueError('Unsupported weapon type: ' + code)
    effects = []
    for n in range(1, min(row.get('EffNum', 0), 4) + 1):
        effect = row.get(f'Eff{n}Code', row.get(f'EffCode{n}'))
        unit = row.get(f'Eff{n}Unit', row.get(f'EffUnit{n}'))
        if effect and unit is not None:
            if not math.isfinite(unit):
                raise ValueError('Nonfinite effect: ' + code)
            effects.append({'code': effect, 'unit': round(unit, 6)})
    sheet, cols = SPRITES.get(category, (category.lower(), 32))
    facing = row.get('DefFacing', 0)
    return dict(code=code, category=category, index=index, name=row['Name'].strip(),
                level=max(0, level), grade=row.get('Grade', row.get('ItemGrade', 0)),
                icon=row['Icon'], sprite='/sprites/' + sheet + '.png', cols=cols,
                civil=row['Civil'], expert=row.get('ExpertID1'), effects=effects,
                weapon_type=row.get('Type') if category == 'WEAPON' else None,
                subtype=WEAPONS[row['Type']] if category == 'WEAPON' else category,
                armor_class={0: 'Warrior', 1: 'Ranger', 2: 'Force', 3: 'Specialist'}.get(row.get('ExpertID1'), 'Unknown'),
                attack_min=row.get('GAMinAF', 0), attack_max=row.get('GAMaxAF', 0),
                force_min=row.get('MAMinAF', 0), force_max=row.get('MAMaxAF', 0),
                defense=row.get('DefFc', 0), dsr=int((100 / facing) ** (1 / 1.3) + .5) if facing > 0 else 0,
                race='Accretia' if row['Civil'] == '00001' else 'Cora' if row['Civil'] == '00110' else 'Bellato')


def generate(rows, item_hash, locale_hash):
    codes = [r['code'] for r in rows]
    if len(codes) != len(set(codes)):
        raise ValueError('Duplicate EDF code; resolve the source before importing')
    data = json.dumps(sorted(rows, key=lambda r: r['code']), ensure_ascii=False, separators=(',', ':'), allow_nan=False)
    if '$edf$' in data:
        raise ValueError('Invalid SQL delimiter in source')
    return f"""-- Additive auction catalog reconciliation. Generated from verified client records.
-- Item.edf SHA-256: {item_hash}
-- NDItem.edf SHA-256: {locale_hash}
-- Existing codes (including soft-deleted records) and manual edits are preserved.
LOCK TABLE game_lua_item, item IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE _edf_auction ON COMMIT DROP AS
SELECT source.*, COALESCE((
  SELECT jsonb_agg(COALESCE(d.name, 'Effect ' || e.code) || ' ' ||
    CASE d.display_type WHEN 'BOOLEAN' THEN 'Yes'
      WHEN 'PERCENT_100' THEN round(e.unit * 100, 4)::text || '%'
      ELSE round(e.unit, 4)::text END ORDER BY ord)
  FROM jsonb_array_elements(source.effects) WITH ORDINALITY f(value, ord)
  CROSS JOIN LATERAL jsonb_to_record(f.value) e(code int, unit numeric)
  LEFT JOIN effect_definition d ON d.code=e.code
), '[]'::jsonb) AS display_effects
FROM jsonb_to_recordset($edf${data}$edf$::jsonb) source(
  code text, category text, index int, name text, level int, grade int, icon int,
  sprite text, cols int, civil text, expert int, effects jsonb, weapon_type int,
  subtype text, armor_class text, attack_min int, attack_max int, force_min int,
  force_max int, defense int, dsr int, race text);
CREATE UNIQUE INDEX ON _edf_auction(code);

INSERT INTO game_lua_item(category,game_index,game_code,name,icon_id,sprite_sheet,sprite_cols,item_grade,level_required,
  edf_source_hash,edf_name,edf_level,edf_grade,edf_icon_id,edf_civil,edf_expert_id,edf_weapon_type)
SELECT category,index,code,name,icon,sprite,cols,grade,level,
  '{item_hash}',name,level,grade,icon,civil,expert,weapon_type
FROM _edf_auction s
WHERE NOT EXISTS (SELECT 1 FROM game_lua_item g WHERE lower(g.game_code)=s.code);

CREATE TEMP TABLE _edf_new_items ON COMMIT DROP AS
WITH added AS (
  INSERT INTO item(type,name,rarity,image_url,game_code,lua_category,created_by_id,deleted)
  SELECT CASE WHEN category='WEAPON' THEN 'WEAPON'
    WHEN category IN ('RING','AMULET') THEN 'ACCESSORY'
    WHEN category IN ('HELMET','UPPER','LOWER','GLOVES','SHOES','SHIELD') THEN 'ARMOR' ELSE 'MISC' END,
    name, CASE grade WHEN 1 THEN 'Intense' WHEN 2 THEN 'Purple' WHEN 3 THEN 'Orange'
      WHEN 4 THEN 'Leon' WHEN 5 THEN 'Relic' WHEN 6 THEN 'PVP' WHEN 7 THEN 'Event' ELSE 'Normal' END,
    NULL,code,category,(SELECT id FROM member WHERE role='LIDER' ORDER BY id LIMIT 1),false
  FROM _edf_auction s
  WHERE NOT EXISTS (SELECT 1 FROM item i WHERE lower(i.game_code)=s.code)
  RETURNING id,game_code,type
) SELECT added.*,s.* FROM added JOIN _edf_auction s ON s.code=added.game_code;

INSERT INTO item_weapon(item_id,level,subtype,attack_min,attack_max,force_attack_min,force_attack_max,special_effects)
SELECT id,level,subtype,attack_min,attack_max,force_min,force_max,display_effects FROM _edf_new_items WHERE type='WEAPON';
INSERT INTO item_armor(item_id,level,subtype,armor_class,avg_def_power,defense_success_rate,special_effects)
SELECT id,level,subtype,armor_class,defense,dsr,display_effects FROM _edf_new_items WHERE type='ARMOR';
INSERT INTO item_accessory(item_id,race_id,subtype,special_effects)
SELECT id,(SELECT id FROM game_race WHERE name=s.race),category,display_effects FROM _edf_new_items s WHERE type='ACCESSORY';
INSERT INTO item_misc(item_id) SELECT id FROM _edf_new_items WHERE type='MISC';
DROP TABLE _edf_new_items;
DROP TABLE _edf_auction;
"""


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    for name in ('reader-dir', 'item', 'locale', 'output'):
        cli.add_argument('--' + name, type=Path, required=True)
    args = cli.parse_args()
    sys.path.insert(0, str(args.reader_dir))
    from item_tables import ItemWorkspace
    workspace = ItemWorkspace(args.item, args.locale)
    repo = Path(__file__).resolve().parents[2]
    # Existing relic aliases already point to the same inventory entries.
    aliases = json.loads((repo / 'frontend/src/Domain/Auction/auctionRelicCodes.json').read_text())
    original = (repo / 'backend/src/main/resources/db/migration/V31__lua_item_catalog_data.sql').read_text(encoding='utf-8')
    original_codes = set(re.findall(r"^\('[A-Z]+', \d+, '([a-z0-9]{7})',", original, re.MULTILINE))
    if len(original_codes) < 1000:
        raise ValueError('Original catalog could not be read')
    rows = []
    for number, category in CATEGORIES.items():
        for index, row in enumerate(workspace.category(number)['records']):
            normalized = normalize(row, category, index)
            if normalized and normalized['code'] not in aliases:
                rows.append(normalized)
    counts = Counter(r['code'] for r in rows)
    ambiguous = sorted(c for c, n in counts.items() if n > 1)
    rows = [r for r in rows if counts[r['code']] == 1 and r['code'] not in original_codes]
    hashes = [hashlib.sha256(p.read_bytes()).hexdigest() for p in (args.item, args.locale)]
    args.output.write_text(generate(rows, *hashes), encoding='utf-8', newline='\n')
    print(json.dumps({'records': len(rows), 'categories': {c: sum(r['category'] == c for r in rows) for c in CATEGORIES.values()}, 'ambiguousCodesSkipped': ambiguous, 'sha256': hashes}))


if __name__ == '__main__':
    main()
