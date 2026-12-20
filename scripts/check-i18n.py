#!/usr/bin/env python3
"""Confere os três idiomas do TankFree antes de subir.

Português é a chave do dicionário em I18nData.kt. Inglês e
espanhol precisam ter exatamente as mesmas chaves, os mesmos
marcadores {0}, {1} em cada texto e nenhum travessão. Também
confere os recursos values, values-en e values-es.

Uso: python3 scripts/check-i18n.py
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "android/app/src/main/java/app/tankfree/I18nData.kt"


def unescape(s: str) -> str:
    return (
        s.replace("\\n", "\n")
        .replace("\\t", "\t")
        .replace('\\"', '"')
        .replace("\\$", "$")
        .replace("\\\\", "\\")
    )


def parse_map(src: str, name: str) -> dict:
    start = src.index(f"val {name}")
    end = src.index("\n    )", start)
    body = src[start:end]
    pairs = re.findall(
        r'"((?:\\.|[^"\\])*)"\s+to\s+"((?:\\.|[^"\\])*)"', body
    )
    return {unescape(k): unescape(v) for k, v in pairs}


def main() -> int:
    src = DATA.read_text(encoding="utf-8")
    en = parse_map(src, "EN")
    es = parse_map(src, "ES")
    errors = []
    if set(en) != set(es):
        errors.append(
            "chaves diferentes entre EN e ES: "
            f"só EN {sorted(set(en) - set(es))[:5]}, "
            f"só ES {sorted(set(es) - set(en))[:5]}"
        )
    for lang, table in (("EN", en), ("ES", es)):
        for key, value in table.items():
            if sorted(re.findall(r"\{\d+}", key)) != sorted(
                re.findall(r"\{\d+}", value)
            ):
                errors.append(f"{lang} marcador diferente: {key!r}")
            if "—" in value or "—" in key:
                errors.append(f"{lang} travessão: {key!r}")
            if not value.strip():
                errors.append(f"{lang} texto vazio: {key!r}")
    res = ROOT / "android/app/src/main/res"
    key_sets = {}
    for folder in ("values", "values-en", "values-es"):
        tree = ET.parse(res / folder / "strings.xml")
        key_sets[folder] = {
            el.get("name") for el in tree.getroot().iter("string")
        }
    if len({frozenset(v) for v in key_sets.values()}) != 1:
        errors.append(f"recursos com chaves diferentes: {key_sets}")
    if errors:
        print("i18n com problema:")
        for error in errors:
            print("-", error)
        return 1
    print(
        f"i18n ok: {len(en)} chaves em português, inglês e espanhol, "
        "marcadores iguais, sem travessão."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
