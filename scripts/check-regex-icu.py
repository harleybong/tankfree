#!/usr/bin/env python3
"""Regressão da falha de abertura da 2.7.0.

O ICU do Android rejeita chave de fechamento literal sem escape
em regex, forma que a JVM do computador aceita. Na 2.7.0 dois
regex de marcador assim compilavam na inicialização do I18n e
a abertura caía na tela de segurança. Este teste varre os
literais Regex do código e reprova essa forma e a forma barra
Q, também rejeitada pelo ICU. Quantificador {4} e {32,} é
válido e passa.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "android/app/src/main/java"

def main() -> int:
    errors = []
    for path in sorted(SRC.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        for m in re.finditer(r'Regex\(\s*"((?:\\.|[^"\\])*)"', text):
            pat = m.group(1)
            if "\\\\Q" in pat or "\\\\E" in pat:
                errors.append(f"{path.name}: forma barra Q ou E: {pat}")
            # remove quantificadores válidos e escapes, sobra } literal
            cleaned = re.sub(r"\{\d+(,\d*)?}", "", pat)
            cleaned = cleaned.replace("\\}", "")
            if "}" in cleaned:
                errors.append(f"{path.name}: chave literal sem escape: {pat}")
    i18n = (SRC / "app/tankfree/I18n.kt").read_text(encoding="utf-8")
    if "private val markerRegex" in i18n or "private val markerSplit" in i18n:
        errors.append("I18n voltou a compilar regex de marcador na inicialização")
    if errors:
        print("regex insegura para o ICU do Android:")
        for e in errors:
            print("-", e)
        return 1
    print("regex ok: nenhuma forma rejeitada pelo ICU do Android")
    return 0

if __name__ == "__main__":
    sys.exit(main())
