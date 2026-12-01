import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('generator', Path(__file__).with_name('generate-edf-auction-catalog.py'))
generator = importlib.util.module_from_spec(spec)
spec.loader.exec_module(generator)


class EdfAuctionCatalogTest(unittest.TestCase):
    def row(self, **changes):
        return dict(Code='IWLUQ47', Name="ASS-17-B 'Gigantes'", IsExist=1, IsExchange=1,
                    LevelLim=47, Type=7, Icon=148, Civil='00001', Grade=3,
                    GAMinAF=1788, GAMaxAF=3805, EffNum=2, Eff1Code=6, Eff1Unit=.13,
                    Eff2Code=30, Eff2Unit=.04, **changes)

    def test_actual_variant_stats_and_effects(self):
        row = generator.normalize(self.row(), 'WEAPON', 10832)
        self.assertEqual(('iwluq47', 47, 'Launcher', 1788, 3805),
                         tuple(row[k] for k in ('code', 'level', 'subtype', 'attack_min', 'attack_max')))
        self.assertEqual([{'code': 6, 'unit': .13}, {'code': 30, 'unit': .04}], row['effects'])

    def test_disabled_nontradable_and_above_existing_level_policy(self):
        for field, value in [('IsExist', 0), ('IsExchange', 0), ('LevelLim', 56), ('Code', 'hex:11223344')]:
            row = self.row()
            row[field] = value
            self.assertIsNone(generator.normalize(row, 'WEAPON', 1))

    def test_sql_source_cannot_create_duplicates_or_inject_delimiter(self):
        row = generator.normalize(self.row(), 'WEAPON', 10832)
        with self.assertRaises(ValueError):
            generator.generate([row, row], 'a' * 64, 'b' * 64)
        row['name'] = '$edf$'
        with self.assertRaises(ValueError):
            generator.generate([row], 'a' * 64, 'b' * 64)


if __name__ == '__main__':
    unittest.main()
