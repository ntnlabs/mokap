#!/usr/bin/env python3
"""Mená z kódu a súbory, ktoré CLAUDE.md spomína v `backtickoch`, musia existovať.

CLAUDE.md je prevádzková pamäť projektu – keď sa trieda či funkcia premenuje alebo zmaže a dokument nie,
človek aj AI budú veriť niečomu, čo už neplatí. Skript kontroluje tvar `Trieda` a `Trieda.člen` (každá časť
musí byť ako celé slovo v zdrojákoch – app/src, Gradle, workflowy) a súbory repa (`PRIVACY.md`,
`docs/play/whats-new.txt`…). Popis správania strojovo neoverí.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
DOC = ROOT / "CLAUDE.md"
SOURCES = ["app/src/**/*.kt", "app/src/**/*.xml", "app/build.gradle.kts", "*.gradle.kts", "gradle/*.toml",
           ".github/**/*.yml", ".github/**/*.py"]
# `Trieda` alebo `Trieda.člen` (aj `Trieda.Vnorená`); nie konštanty bez triedy (SELF, LOGOUT_IDLE_SEC – to sú
# reťazce či názvy z kyberie), nie cesty, CSS selektory ani príklady s medzerou.
SYMBOL = re.compile(r"[A-Z][A-Za-z0-9]*(?:\.[A-Za-z_][A-Za-z0-9_]*)?")
CONSTANT = re.compile(r"[A-Z0-9_]+")
# Súbor repa: cesta alebo meno s príponou (`PRIVACY.md`, `.github/workflows/android.yml`).
FILE = re.compile(r"[\w./-]+\.(?:md|kt|kts|yml|yaml|toml|txt|json|py|properties|xml|png)")
SKIP = {"CLAUDE.md"}
# Súbory, ktoré CLAUDE.md spomína práve preto, že v repe byť nesmú (secrets) alebo patria inému projektu.
ABSENT_ON_PURPOSE = {"keystore.properties", "google-services.json", "checksums.txt"}


def code() -> str:
    files = {p for pattern in SOURCES for p in ROOT.glob(pattern) if p.is_file() and p.name not in SKIP}
    return "\n".join(p.read_text(encoding="utf-8", errors="replace") for p in sorted(files))


def spans(text: str) -> list[str]:
    return re.findall(r"`([^`\n]+)`", text)


def references(text: str) -> list[str]:
    found = [s for s in spans(text) if SYMBOL.fullmatch(s) and not CONSTANT.fullmatch(s) and not FILE.fullmatch(s)]
    return sorted(set(found))


def files(text: str) -> list[str]:
    return sorted({s for s in spans(text) if FILE.fullmatch(s) and s not in ABSENT_ON_PURPOSE})


def file_exists(name: str) -> bool:
    """Cesta od koreňa repa, inak meno súboru kdekoľvek v repe (mimo build výstupov a .git)."""
    if (ROOT / name).exists():
        return True
    return any(".git" not in p.parts and "build" not in p.parts for p in ROOT.glob(f"**/{pathlib.PurePath(name).name}"))


def main() -> int:
    doc = DOC.read_text(encoding="utf-8")
    source = code()
    refs, paths = references(doc), files(doc)
    missing = [ref for ref in refs if not all(re.search(rf"\b{re.escape(part)}\b", source) for part in ref.split("."))]
    missing += [path for path in paths if not file_exists(path)]
    if missing:
        print("CLAUDE.md spomína mená či súbory, ktoré v repe nie sú (premenované či zmazané?):")
        for ref in missing:
            print(f"  `{ref}`")
        print("Oprav CLAUDE.md (alebo kód), nech sa nerozchádzajú.")
        return 1
    print(f"CLAUDE.md: {len(refs)} mien z kódu a {len(paths)} súborov – všetky existujú.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
