#!/usr/bin/env python3
"""Copia el original del módulo «familia» (android/familia de este repo, Arka) a cada app de la familia.

Busca, junto a este repo, las carpetas de las otras apps que ya traen `android/familia` y reemplaza esa copia por
la de aquí, sin carpetas `build/`. No hace commits ni sube nada: luego revisas el diff en cada app.

Uso: python3 tools/sync_familia.py [carpeta-con-los-repos]   (por defecto, la carpeta que contiene este repo)
"""
import os
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ORIGINAL = os.path.join(ROOT, "android", "familia")


def main():
    parent = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.dirname(ROOT)
    copied = []
    for name in sorted(os.listdir(parent)):
        repo = os.path.join(parent, name)
        target = os.path.join(repo, "android", "familia")
        if os.path.realpath(repo) == os.path.realpath(ROOT) or not os.path.isdir(target):
            continue
        shutil.rmtree(target)
        shutil.copytree(ORIGINAL, target, ignore=shutil.ignore_patterns("build"))
        copied.append(name)
    print("Copiado a:", ", ".join(copied) if copied else "ninguna app (¿están clonadas junto a este repo?)")


if __name__ == "__main__":
    main()
