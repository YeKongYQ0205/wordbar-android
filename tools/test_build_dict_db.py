import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

import sys
sys.path.insert(0, str(Path(__file__).parent))

import build_dict_db


class BuildDictDbTest(unittest.TestCase):
    def test_compile_source_dir_strips_html_deduplicates_and_creates_indices(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            src_dir = tmp_path / "dict"
            src_dir.mkdir()
            (src_dir / "index.json").write_text(
                json.dumps(
                    {
                        "CET4": {"name": "大学英语四级", "count": 2, "file": "CET4.json"},
                        "CET6": {"name": "大学英语六级", "count": 1, "file": "CET6.json"},
                    },
                    ensure_ascii=False,
                ),
                encoding="utf-8",
            )
            (src_dir / "CET4.json").write_text(
                json.dumps(
                    [
                        {
                            "word": "Abruptly",
                            "us": "ə'brʌptli",
                            "uk": "",
                            "trans": [{"pos": "adv", "tran": "突然地"}],
                            "sentences": [{"en": "Stopped <b>abruptly</b>.", "cn": "突然停下。"}],
                            "exam": [{"en": "Quit <em>abruptly</em>.", "src": "2017.6 阅读"}],
                        },
                        {
                            "word": "abruptly",  # duplicate case-insensitively
                            "us": "dup",
                            "uk": "",
                            "trans": [{"pos": "adv", "tran": "重复"}],
                            "sentences": [],
                            "exam": [],
                        },
                        {
                            "word": "   ",  # empty word skipped
                            "trans": [{"pos": "n", "tran": "无效"}],
                        },
                        {
                            "word": "absorb",
                            "us": "əbˈzɔːrb",
                            "uk": "əbˈzɔːb",
                            "trans": [{"pos": "v", "tran": "吸收"}],
                        },
                    ],
                    ensure_ascii=False,
                ),
                encoding="utf-8",
            )
            (src_dir / "CET6.json").write_text(
                json.dumps(
                    [
                        {
                            "word": "vivid",
                            "us": "",
                            "uk": "ˈvɪvɪd",
                            "trans": [{"pos": "adj", "tran": "生动的"}],
                            "sentences": [],
                            "exam": [],
                        }
                    ],
                    ensure_ascii=False,
                ),
                encoding="utf-8",
            )

            out_db = tmp_path / "word_catalog.db"
            stats = build_dict_db.build_from_source_dir(src_dir, out_db)

            self.assertEqual(stats["books"], 2)
            self.assertEqual(stats["words"], 3)

            conn = sqlite3.connect(out_db)
            try:
                self.assertEqual(conn.execute("PRAGMA user_version").fetchone(), (2,))
                books = conn.execute(
                    "SELECT dict_key, name, word_count, sort_order FROM dict_books ORDER BY sort_order"
                ).fetchall()
                self.assertEqual(
                    books,
                    [("CET4", "大学英语四级", 2, 0), ("CET6", "大学英语六级", 1, 1)],
                )

                rows = conn.execute(
                    "SELECT dict_key, seq_index, word, word_lower, us_phonetic, uk_phonetic, trans_json, sents_json, exams_json "
                    "FROM catalog_words ORDER BY dict_key, seq_index"
                ).fetchall()
                self.assertEqual(len(rows), 3)
                self.assertEqual(rows[0][1], 0)
                self.assertEqual(rows[0][2], "Abruptly")
                self.assertEqual(rows[0][3], "abruptly")
                self.assertEqual(json.loads(rows[0][7])[0]["en"], "Stopped abruptly.")
                self.assertEqual(json.loads(rows[0][8])[0]["en"], "Quit abruptly.")
                self.assertEqual(rows[1][1], 1)
                self.assertEqual(rows[1][2], "absorb")
                self.assertEqual(rows[1][7], "[]")
                self.assertEqual(rows[1][8], "[]")

                indices = {
                    r[0]
                    for r in conn.execute(
                        "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='catalog_words'"
                    ).fetchall()
                }
                self.assertIn("idx_catalog_dict_seq", indices)
                self.assertIn("idx_catalog_word_lower", indices)
            finally:
                conn.close()

    def test_compile_sample_file_produces_50_words(self):
        sample_path = Path(__file__).parent / "sample_dict.json"
        with tempfile.TemporaryDirectory() as tmp:
            out_db = Path(tmp) / "word_catalog.db"
            stats = build_dict_db.build_from_sample(sample_path, out_db)
            self.assertEqual(stats["books"], 2)
            self.assertEqual(stats["words"], 50)


if __name__ == "__main__":
    unittest.main()
