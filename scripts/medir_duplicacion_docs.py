#!/usr/bin/env python3
"""medir_duplicacion_docs.py — métrica de la compactación documental (orden del usuario
2026-12-02, §2A/§5).

Mide, sin red ni SDK (stdlib puro):
  1. Superficies documentales: todos los .md del repo con rol vivo documentado.
  2. Datos duros citados por documento: shas (hex 40/64), run ids de Actions (10-12 dígitos).
  3. Duplicación: valores de datos duros citados en MÁS DE UN documento (donde nace el drift).

Salida legible por sesiones (stdout) para pegarla en docs/INFORME_COMPACTACION_DOCS.md.
Uso: python3 scripts/medir_duplicacion_docs.py [--json]
"""

from __future__ import annotations

import json
import re
import sys
from collections import defaultdict
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent

# Rol vivo de cada superficie (documento → (rol, se actualiza por sesión?)) — orden del
# usuario 2026-12-02 §3 y modelo compactado. "vivo" = una sesión puede tener que tocarlo.
SUPERFICIES: dict[str, tuple[str, bool]] = {
    "docs/REGISTRO.md": ("diario operativo único (todo evento: fecha, commit, build, estado)", True),
    "CHANGELOG.md": ("entradas por release publicada (resumen de REGISTRO de ese push)", True),
    "docs/ESTADO.md": ("estado verificado por máquina (tabla + marcadores)", True),
    "docs/PROBLEMAS.md": ("filas de problemas (nombre, estado, cómo cierra, ancla)", True),
    "AGENTS.md": ("reglas de proceso (sin datos duros cambiantes)", True),
    "docs/HISTORIA.md": ("narrativa consolidada (solo consolidaciones mayores)", True),
    "docs/CHAT_EQUIPO.md": ("coordinación del equipo (sin datos duros)", True),
    "docs/VALIDACION_DISPOSITIVO.md": ("checklist activa de dispositivo (excepción funcional)", True),
    "README.md": ("portada del repo (marcador + qué es el fork)", True),
}

SHA_RE = re.compile(r"\b[0-9a-f]{40}(?:[0-9a-f]{24})?\b")
RUN_ID_RE = re.compile(r"\b\d{10,12}\b")
# Los run ids de GitHub Actions vistos en este repo son 10-12 dígitos; se filtran números
# que son claramente otra cosa (fechas compactas 8 dígitos, bytes de más dígitos ya
# excluidos por el rango).
RUN_ID_MIN, RUN_ID_MAX = 4_000_000_000, 999_999_999_999


def extraer(texto: str) -> tuple[set[str], set[str]]:
    shas = {m.group(0) for m in SHA_RE.finditer(texto)}
    runs = {
        m.group(0)
        for m in RUN_ID_RE.finditer(texto)
        if RUN_ID_MIN <= int(m.group(0)) <= RUN_ID_MAX
    }
    return shas, runs


def main() -> int:
    docs = sorted(
        str(p.relative_to(REPO))
        for p in list((REPO / "docs").glob("*.md"))
        + [REPO / "AGENTS.md", REPO / "README.md", REPO / "CHANGELOG.md"]
        if p.is_file()
    )
    por_doc: dict[str, dict[str, set[str]]] = {}
    for d in docs:
        texto = (REPO / d).read_text(encoding="utf-8", errors="replace")
        shas, runs = extraer(texto)
        por_doc[d] = {"shas": shas, "runs": runs}

    # Duplicación: valor → documentos que lo citan
    donde: dict[str, set[str]] = defaultdict(set)
    for d, datos in por_doc.items():
        for v in datos["shas"] | datos["runs"]:
            donde[v].add(d)
    duplicados = {v: sorted(ds) for v, ds in donde.items() if len(ds) > 1}

    vivos = [d for d, (_, vivo) in SUPERFICIES.items() if vivo]
    informes = [d for d in docs if "/INFORME_" in d]

    if "--json" in sys.argv:
        print(json.dumps({
            "docs": {d: {k: sorted(v) for k, v in datos.items()} for d, datos in por_doc.items()},
            "duplicados": duplicados,
            "vivos": vivos,
            "informes": informes,
        }, indent=2, ensure_ascii=False))
        return 0

    print(f"== Superficies documentales: {len(docs)} .md totales ==")
    print(f"   vivas (sesión puede tener que tocarlas): {len(vivos)}")
    for d in vivos:
        print(f"     - {d} — {SUPERFICIES[d][0]}")
    congelables = [d for d in docs if d not in SUPERFICIES]
    print(f"   congelables (snapshots/decisión/investigación): {len(congelables)} "
          f"({len(informes)} INFORME_*)")
    for d in congelables:
        print(f"     - {d}")

    total_citas = sum(len(x["shas"]) + len(x["runs"]) for x in por_doc.values())
    print(f"\n== Datos duros citados: {total_citas} valores ({sum(len(x['shas']) for x in por_doc.values())} shas + "
          f"{sum(len(x['runs']) for x in por_doc.values())} run ids) ==")
    print(f"   duplicados (citados en >1 documento): {len(duplicados)}")
    por_par: dict[tuple[str, ...], int] = defaultdict(int)
    for v, ds in duplicados.items():
        por_par[tuple(ds)] += 1
    print("   top pares de documentos que comparten datos duros:")
    for par, n in sorted(por_par.items(), key=lambda kv: -kv[1])[:12]:
        print(f"     {n:3d} × {' <-> '.join(p.replace('docs/', '') for p in par)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
