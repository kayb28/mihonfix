#!/usr/bin/env python3
"""Comprobador de coherencia entre los documentos vivos y `app/build.gradle.kts`.

T-15.2 (PROMPT 15). El problema que resuelve: cualquier dato de estado copiado a
mano a un `.md` se caduca (el «versionCode (hoy 39)» de AGENTS.md convivía con el
40 real del Gradle y nada lo detectaba).

Reglas que comprueba (solo stdlib; sin red ni Android SDK):

1. **Marcador de estado.** Los documentos vivos — `AGENTS.md`, `docs/HISTORIA.md`,
   `docs/ESTADO.md`, `README.md` — llevan una línea marcador:
   `<!-- build-state: versionCode=40 versionName=0.21.3 applicationId=app.mihonfix -->`
   El script la compara con `app/build.gradle.kts` y falla si no coinciden (o si
   falta en un documento vivo). Cualquier otro `.md` que lleve el marcador también
   se comprueba.
2. **Afirmaciones de versionCode.** En los documentos vivos, una línea que afirme
   un `versionCode` actual («versionCode (hoy N)», «versionCode actual N»,
   «versionCode N») debe decir el número del Gradle. También cuenta la
   fila-resumen de tabla («| versionCode / versionName / applicationId | N / ...»,
   la de docs/ESTADO.md), que el patrón pegado no captura. Se excluyen los bloques de
   código (vallas ```), las asignaciones de Kotlin (`versionCode =`) y los
   contextos históricos («de 39 a 40», «39→40»). Los documentos históricos
   (`docs/REGISTRO.md`, `CHANGELOG.md`, `docs/TRASPASO.md`, `docs/INFORME_*.md`)
   quedan fuera de esta regla: sus entradas son fechadas y correctas por
   definición.
3. **Shas citados.** Una línea de un documento vivo que mencione `main`/`punta`/
   `tip` y cite un sha (hex de 7–40) se verifica con `git cat-file -e
   <sha>^{commit}`. Decisión documentada: en repositorios superficiales (la CI
   hace checkout con depth=1) el sha no comprobado es un AVISO, nunca un fallo;
   en un clon completo, en modo --check es un fallo. Así la CI no da falsos
   rojos por shas antiguos y el clon local del agente sí los audita.
4. **Marcador de problemas abiertos (T-16.2, PROMPT 16).** `docs/ESTADO.md` lleva
   `<!-- open-issues: N -->` donde N = número de filas de la tabla de
   `docs/PROBLEMAS.md` cuyo campo Estado empieza por «Abierto». El script cuenta
   las filas y falla si N no cuadra (o si falta el marcador en `docs/ESTADO.md`).
   Así «lo abierto» vive en el repo y nadie lo mantiene de memoria (regla de
   AGENTS.md §5.5). Los documentos históricos no llevan este marcador: el conteo
   es siempre el de la tabla viva, única.

Modos:
- `--warn` (por defecto, uso local): informa de todo pero sale 0.
- `--check` (CI): sale 1 si hay cualquier error.

Uso:
    python3 scripts/check_docs_consistency.py [--check] [--repo-root RUTA]

Corre en < 5 s y no necesita red ni SDK. Códigos de salida: 0 = sin errores;
1 = errores (solo --check); 2 = error de herramienta (Gradle ilegible, etc.).
"""
import argparse
import glob
import os
import re
import subprocess
import sys

LIVING_DOCS = ["AGENTS.md", "docs/HISTORIA.md", "docs/ESTADO.md", "README.md"]
HISTORICAL_DOCS = ["docs/REGISTRO.md", "CHANGELOG.md", "docs/TRASPASO.md"]

MARKER_RE = re.compile(r"<!--\s*build-state:\s*(?P<body>[^>]*?)\s*-->")
OPEN_ISSUES_MARKER_RE = re.compile(r"<!--\s*open-issues:\s*(?P<n>\d+)\s*-->")
# Regla 2 (endurecida, tablero §4 del 2026-12-02): una afirmación de versionCode es un
# número PEGADO a la palabra (≤10 no-palabra, opcionalmente «hoy»/«actual» con su
# puntuación) y CORTO (1-3 dígitos, sin carácter de palabra justo detrás). El viejo
# `versionCode\D{0,30}?(\d+)` saltaba letras y capturaba dígitos de tokens vecinos
# (el «sha256» de AGENTS.md:196 se leyó como «versionCode 256»): con \W las letras de
# «sha256», «run», «del build b8a989b09» o «el commit 214866d» ya no se pueden saltar,
# y (\d{1,3})(?!\w) veta números que son parte de un token más largo (fechas
# 20261203, tamaños, run ids de Actions). Fixture rojo→verde: scripts/tests/
CLAIM_RE = re.compile(r"versionCode\W{0,10}?(?:(?:hoy|actual)\W{0,4})?(\d{1,3})(?!\w)")
# La fila-resumen de la tabla «Estado vigente» de docs/ESTADO.md («| versionCode /
# versionName / applicationId | 73 / ...») no la captura CLAIM_RE: entre la palabra y
# el número van los nombres de las otras dos columnas (caracteres de palabra), no
# puntuación. Esa fila quedó congelada en 73 con el Gradle en 87 y nada lo detectó
# (cruce código↔docs del 2026-12-21). Patrón aparte, solo para esa sintaxis de tabla.
TABLE_CLAIM_RE = re.compile(r"^\|\s*versionCode\s*/\s*versionName(?:\s*/\s*applicationId)?\s*\|\s*(\d{1,3})(?!\w)")
HISTORICAL_CONTEXT_RE = re.compile(r"(de\s+\d+\s+a\s+\d+|\d+\s*(?:→|->)\s*\d+|versionCode\s*=)")
SHA_LINE_RE = re.compile(r"(?i)\b(main|punta|tip)\b")
# sha de git candidato: hex de 7-40 que contenga AL MENOS UNA letra a-f. Los tokens
# de solo dígitos (run ids de Actions «45542702890», fechas «20261127», tamaños
# «35245426») también casan con [0-9a-f]{7,40} y NO son commits: se excluyen. Un sha
# de git de 7+ caracteres totalmente numérico tiene probabilidad ~6e-6: se acepta el
# trade-off y se documenta.
SHA_RE = re.compile(r"(?<![0-9a-fA-F])(?=[0-9a-f]*[a-f])[0-9a-f]{7,40}(?![0-9a-fA-F])")

FENCE_RE = re.compile(r"^\s*(```|~~~)")

EXIT_OK = 0
EXIT_ERRORS = 1
EXIT_TOOLING = 2


class ToolingError(Exception):
    pass


def parse_build_gradle(path):
    patterns = {
        "applicationId": re.compile(r'applicationId\s*=\s*"([^"]+)"'),
        "versionCode": re.compile(r"versionCode\s*=\s*(\d+)"),
        "versionName": re.compile(r'versionName\s*=\s*"([^"]+)"'),
    }
    found = {}
    if not os.path.isfile(path):
        raise ToolingError(f"no existe {path}; usa --repo-root si el repo está en otra ruta")
    with open(path, encoding="utf-8") as fh:
        for lineno, line in enumerate(fh, start=1):
            for key, pat in patterns.items():
                if key in found:
                    continue
                m = pat.search(line)
                if m:
                    found[key] = (m.group(1), lineno)
    missing = [k for k in patterns if k not in found]
    if missing:
        raise ToolingError(f"{path}: no se pudo leer {', '.join(missing)}")
    return found


def non_fenced_text(lines):
    """El texto sin las líneas dentro de vallas de código (``` / ~~~)."""
    out = []
    fence = False
    for line in lines:
        if FENCE_RE.match(line):
            fence = not fence
            continue
        if not fence:
            out.append(line)
    return "\n".join(out)


def marker_of(lines):
    """Devuelve el dict clave→valor del primer marcador build-state fuera de vallas."""
    m = MARKER_RE.search(non_fenced_text(lines))
    if not m:
        return None
    body = m.group("body")
    out = {}
    for token in body.split():
        if "=" in token:
            k, v = token.split("=", 1)
            out[k.strip()] = v.strip()
    return out


def historical_paths(repo_root):
    paths = list(HISTORICAL_DOCS)
    paths += [p.replace(os.sep, "/") for p in glob.glob(os.path.join(repo_root, "docs", "INFORME_*.md"))]
    return [os.path.relpath(os.path.join(repo_root, p), repo_root).replace(os.sep, "/") for p in paths]


def discover_marker_docs(repo_root):
    """Otros .md (raíz y docs/) que llevan marcador: también son vivos."""
    out = []
    for path in glob.glob(os.path.join(repo_root, "*.md")) + glob.glob(os.path.join(repo_root, "docs", "*.md")):
        rel = os.path.relpath(path, repo_root).replace(os.sep, "/")
        if rel in LIVING_DOCS or rel in HISTORICAL_DOCS or rel.startswith("docs/INFORME_"):
            continue
        try:
            with open(path, encoding="utf-8") as fh:
                if MARKER_RE.search(non_fenced_text(fh.read().splitlines())):
                    out.append(rel)
        except OSError:
            continue
    return out


def is_shallow(repo_root):
    try:
        out = subprocess.run(
            ["git", "-C", repo_root, "rev-parse", "--is-shallow-repository"],
            capture_output=True, text=True, timeout=10,
        )
        return out.returncode == 0 and out.stdout.strip() == "true"
    except (OSError, subprocess.TimeoutExpired):
        return True  # sin git: tratar como superficial (solo avisos)


def sha_exists(repo_root, sha):
    try:
        out = subprocess.run(
            ["git", "-C", repo_root, "cat-file", "-e", f"{sha}^{{commit}}"],
            capture_output=True, text=True, timeout=10,
        )
        return out.returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        return False


def count_open_issues(problemas_path):
    """Cuenta las filas de la tabla de docs/PROBLEMAS.md cuyo Estado empieza por «Abierto».

    Devuelve (n, líneas) donde líneas es la lista de números de fila contadas — para
    mensajes de error accionables. Una fila = línea que empieza por «|», fuera de la
    cabecera («| Problema») y el separador («| ---»), con al menos 2 celdas.
    """
    if not os.path.isfile(problemas_path):
        return None, []
    n = 0
    counted = []
    with open(problemas_path, encoding="utf-8") as fh:
        for lineno, line in enumerate(fh, start=1):
            stripped = line.strip()
            if not stripped.startswith("|"):
                continue
            # cabecera exacta de la tabla y separador markdown: solo esas dos líneas
            if stripped.startswith("| Problema | Estado") or re.match(r"^\|\s*-{3,}", stripped):
                continue
            cells = [c.strip() for c in stripped.strip("|").split("|")]
            if len(cells) >= 2 and cells[1].startswith("Abierto"):
                n += 1
                counted.append(lineno)
    return n, counted


def scan_doc(rel_path, path, repo_root, gradle, shallow, issues):
    """Añade a issues tuplas (nivel, 'fichero:línea', mensaje)."""
    try:
        with open(path, encoding="utf-8") as fh:
            lines = fh.read().splitlines()
    except OSError as e:
        issues.append(("ERROR", rel_path, f"no se pudo leer: {e}"))
        return
    text = "\n".join(lines)

    # Regla 1: marcador (fuera de vallas de código)
    marker = marker_of(lines)
    if marker is not None:
        where = rel_path
        plain = non_fenced_text(lines)
        m = MARKER_RE.search(plain)
        lineno = plain[: m.start()].count("\n") + 1
        where = f"{rel_path}:{lineno}"
        for key, (gval, gline) in gradle.items():
            if key not in marker:
                issues.append(("ERROR", where, f"marcador build-state sin {key}"))
            elif marker[key] != gval:
                issues.append(("ERROR", where, f"el marcador dice {key}={marker[key]} pero app/build.gradle.kts:{gline} dice {gval}"))
    else:
        issues.append(("ERROR", rel_path, f"falta el marcador build-state (formato: <!-- build-state: versionCode=40 versionName=0.21.3 applicationId=app.mihonfix -->)"))

    # Reglas 2 y 3: afirmaciones de versionCode y shas citados
    g_code, g_line = gradle["versionCode"]
    fence = False
    for i, line in enumerate(lines, start=1):
        if FENCE_RE.match(line):
            fence = not fence
            continue
        if fence:
            continue
        if "versionCode" in line and re.search(r"\d", line):
            if not HISTORICAL_CONTEXT_RE.search(line):
                cm = CLAIM_RE.search(line) or TABLE_CLAIM_RE.search(line)
                if cm:
                    claim = int(cm.group(1))
                    if claim != int(g_code):
                        issues.append((
                            "ERROR", f"{rel_path}:{i}",
                            f"afirma versionCode {claim} pero app/build.gradle.kts:{g_line} dice {g_code}",
                        ))
        if SHA_LINE_RE.search(line):
            for sha in SHA_RE.findall(line):
                if shallow:
                    issues.append(("AVISO", f"{rel_path}:{i}", f"sha {sha} citado en línea de main/punta/tip: repo superficial, no comprobado"))
                elif not sha_exists(repo_root, sha):
                    issues.append(("ERROR", f"{rel_path}:{i}", f"sha {sha} citado en línea de main/punta/tip pero git cat-file -e dice que NO existe"))


def main(argv):
    ap = argparse.ArgumentParser(description="Coherencia docs vivos ↔ app/build.gradle.kts.")
    ap.add_argument("--check", action="store_true", help="modo CI: sale 1 si hay errores (default: --warn)")
    ap.add_argument("--repo-root", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))), help="raíz del repo (default: la del script)")
    args = ap.parse_args(argv)

    root = os.path.abspath(args.repo_root)
    try:
        gradle = parse_build_gradle(os.path.join(root, "app", "build.gradle.kts"))
    except ToolingError as e:
        print(f"[ERROR] {e}")
        return EXIT_TOOLING

    shallow = is_shallow(root)
    issues = []

    living = [p for p in LIVING_DOCS if os.path.isfile(os.path.join(root, p))]
    living += discover_marker_docs(root)
    for rel in living:
        scan_doc(rel, os.path.join(root, rel), root, gradle, shallow, issues)

    # Regla 4 (T-16.2): marcador open-issues de docs/ESTADO.md ↔ tabla de PROBLEMAS.md
    estado = "docs/ESTADO.md"
    if os.path.isfile(os.path.join(root, estado)):
        real_n, counted = count_open_issues(os.path.join(root, "docs", "PROBLEMAS.md"))
        with open(os.path.join(root, estado), encoding="utf-8") as fh:
            estado_lines = fh.read().splitlines()
        plain = non_fenced_text(estado_lines)
        m = OPEN_ISSUES_MARKER_RE.search(plain)
        if m is None:
            if real_n is not None:
                issues.append(("ERROR", estado, f"falta el marcador open-issues (formato: <!-- open-issues: {real_n} -->; docs/PROBLEMAS.md tiene {real_n} filas «Abierto»)"))
        else:
            lineno = plain[: m.start()].count("\n") + 1
            where = f"{estado}:{lineno}"
            claimed = int(m.group("n"))
            if real_n is None:
                issues.append(("ERROR", where, "no se pudo leer docs/PROBLEMAS.md para verificar el marcador open-issues"))
            elif claimed != real_n:
                detail = f" (filas «Abierto» en docs/PROBLEMAS.md: líneas {counted})" if counted else ""
                issues.append(("ERROR", where, f"el marcador dice open-issues={claimed} pero docs/PROBLEMAS.md tiene {real_n} filas con Estado «Abierto»{detail}"))

    errors = [x for x in issues if x[0] == "ERROR"]
    warns = [x for x in issues if x[0] == "AVISO"]

    for level, where, msg in issues:
        print(f"[{level}] {where}: {msg}")
    print(f"--- {len(living)} documentos vivos comprobados · {len(errors)} errores · {len(warns)} avisos · modo {'--check' if args.check else '--warn'}")

    if errors and args.check:
        print("RESULTADO: FALLA (errores arriba; en modo --warn solo informa)")
        return EXIT_ERRORS
    print("RESULTADO: " + ("SIN ERRORES" if not errors else "con errores (solo aviso en --warn)"))
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
