#!/usr/bin/env python3
"""Compile desktop-word-helper JSON dictionaries into a Room-compatible SQLite database.

Usage examples:
    python tools/build_dict_db.py --sample --out app/src/main/assets/databases/word_catalog.db
    python tools/build_dict_db.py --source-dir ../desktop-word-helper/assets/dict --out app/src/main/assets/databases/word_catalog.db
    python tools/build_dict_db.py --from-github jonesli/desktop-word-helper --out app/src/main/assets/databases/word_catalog.db
"""

from __future__ import annotations

import argparse
import html
import json
import re
import sqlite3
import tempfile
import urllib.request
from pathlib import Path
from typing import Any

TAG_RE = re.compile(r"<[^>]+>")

SCHEMA_SQL = """
PRAGMA user_version=2;

CREATE TABLE dict_books (
    dict_key TEXT NOT NULL,
    name TEXT NOT NULL,
    word_count INTEGER NOT NULL,
    sort_order INTEGER NOT NULL,
    PRIMARY KEY(dict_key)
);

CREATE TABLE catalog_words (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    dict_key TEXT NOT NULL,
    seq_index INTEGER NOT NULL,
    word TEXT NOT NULL,
    word_lower TEXT NOT NULL,
    us_phonetic TEXT NOT NULL,
    uk_phonetic TEXT NOT NULL,
    trans_json TEXT NOT NULL,
    sents_json TEXT NOT NULL,
    exams_json TEXT NOT NULL
);

CREATE INDEX idx_catalog_dict_seq ON catalog_words (dict_key, seq_index);
CREATE INDEX idx_catalog_word_lower ON catalog_words (word_lower);
"""


def clean_text(value: Any) -> str:
    if value is None:
        return ""
    text = html.unescape(str(value))
    return TAG_RE.sub("", text).strip()


def normalize_words(raw_words: list[dict[str, Any]]) -> list[dict[str, Any]]:
    seen: set[str] = set()
    normalized: list[dict[str, Any]] = []
    for entry in raw_words:
        word = clean_text(entry.get("word"))
        if not word:
            continue
        word_lower = word.lower()
        if word_lower in seen:
            continue

        trans = []
        for t in entry.get("trans") or []:
            tran_text = clean_text(t.get("tran") or t.get("tranCn"))
            if tran_text:
                trans.append({"pos": clean_text(t.get("pos")), "tran": tran_text})
        if not trans:
            continue

        sents = []
        for s in entry.get("sentences") or []:
            en = clean_text(s.get("en"))
            if en:
                sents.append({"en": en, "cn": clean_text(s.get("cn"))})

        exams = []
        for ex in entry.get("exam") or entry.get("exams") or []:
            en = clean_text(ex.get("en"))
            if en:
                exams.append({"en": en, "src": clean_text(ex.get("src"))})

        seen.add(word_lower)
        normalized.append(
            {
                "word": word,
                "word_lower": word_lower,
                "us": clean_text(entry.get("us")),
                "uk": clean_text(entry.get("uk")),
                "trans_json": json.dumps(trans, ensure_ascii=False, separators=(",", ":")),
                "sents_json": json.dumps(sents, ensure_ascii=False, separators=(",", ":")),
                "exams_json": json.dumps(exams, ensure_ascii=False, separators=(",", ":")),
            }
        )
    return normalized


def write_database(books: list[tuple[str, str, list[dict[str, Any]]]], out_path: Path) -> dict[str, int]:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    if out_path.exists():
        out_path.unlink()

    conn = sqlite3.connect(out_path)
    total_words = 0
    try:
        conn.executescript(SCHEMA_SQL)
        with conn:
            for sort_order, (dict_key, name, raw_words) in enumerate(books):
                words = normalize_words(raw_words)
                conn.execute(
                    "INSERT INTO dict_books (dict_key, name, word_count, sort_order) VALUES (?, ?, ?, ?)",
                    (dict_key, name, len(words), sort_order),
                )
                conn.executemany(
                    """
                    INSERT INTO catalog_words (
                        dict_key, seq_index, word, word_lower,
                        us_phonetic, uk_phonetic, trans_json, sents_json, exams_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    [
                        (
                            dict_key,
                            idx,
                            w["word"],
                            w["word_lower"],
                            w["us"],
                            w["uk"],
                            w["trans_json"],
                            w["sents_json"],
                            w["exams_json"],
                        )
                        for idx, w in enumerate(words)
                    ],
                )
                total_words += len(words)

        conn.execute("PRAGMA journal_mode=DELETE")
        conn.execute("VACUUM")
    finally:
        conn.close()

    return {"books": len(books), "words": total_words}


def build_from_sample(sample_path: Path, out_path: Path) -> dict[str, int]:
    data = json.loads(sample_path.read_text(encoding="utf-8"))
    books = [
        (b["key"], b["name"], b["words"])
        for b in data.get("books", [])
    ]
    return write_database(books, out_path)


def build_from_source_dir(source_dir: Path, out_path: Path) -> dict[str, int]:
    index_path = source_dir / "index.json"
    index = json.loads(index_path.read_text(encoding="utf-8"))
    books: list[tuple[str, str, list[dict[str, Any]]]] = []
    for dict_key, meta in index.items():
        dict_file = source_dir / meta["file"]
        raw_words = json.loads(dict_file.read_text(encoding="utf-8"))
        books.append((dict_key, meta["name"], raw_words))
    return write_database(books, out_path)


def build_from_github(repo: str, branch: str, out_path: Path) -> dict[str, int]:
    base_url = f"https://raw.githubusercontent.com/{repo}/{branch}/assets/dict"
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        req = urllib.request.Request(f"{base_url}/index.json", headers={"User-Agent": "WordBar-DictBuilder"})
        with urllib.request.urlopen(req, timeout=30) as resp:
            index_bytes = resp.read()
        (tmp_dir / "index.json").write_bytes(index_bytes)
        index = json.loads(index_bytes.decode("utf-8"))

        for dict_key, meta in index.items():
            filename = meta["file"]
            print(f"Downloading {dict_key} ({filename})...")
            file_req = urllib.request.Request(f"{base_url}/{filename}", headers={"User-Agent": "WordBar-DictBuilder"})
            with urllib.request.urlopen(file_req, timeout=60) as resp:
                (tmp_dir / filename).write_bytes(resp.read())

        return build_from_source_dir(tmp_dir, out_path)


def main() -> None:
    parser = argparse.ArgumentParser(description="Compile WordBar Android pre-packaged SQLite dictionary DB.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--sample", action="store_true", help="Build from bundled MIT tools/sample_dict.json")
    group.add_argument("--source-dir", type=Path, help="Local directory containing index.json and dict JSON files")
    group.add_argument("--from-github", type=str, help="GitHub repo slug, e.g. jonesli/desktop-word-helper")
    parser.add_argument("--branch", type=str, default="main", help="Git branch for --from-github")
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("app/src/main/assets/databases/word_catalog.db"),
        help="Output SQLite database path",
    )
    args = parser.parse_args()

    if args.sample:
        sample_path = Path(__file__).parent / "sample_dict.json"
        stats = build_from_sample(sample_path, args.out)
    elif args.source_dir:
        stats = build_from_source_dir(args.source_dir, args.out)
    else:
        stats = build_from_github(args.from_github, args.branch, args.out)

    size_kb = args.out.stat().st_size / 1024.0
    print(f"Built {args.out}: {stats['books']} books, {stats['words']} words ({size_kb:.1f} KB)")


if __name__ == "__main__":
    main()
