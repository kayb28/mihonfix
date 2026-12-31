#!/usr/bin/env python3
"""Higiene de ramas del fork (T-15.4, PROMPT 15) — stdlib puro, contra un clon local.

Reglas (la convención queda en AGENTS.md §3; Ajuste C del CHAT_EQUIPO.md aplicado):

1. `evidence/*` (rojos intencionales ya consumidos y documentados en
   `docs/REGISTRO.md`) → **borrar**. PROTEGIDAS por defecto (Ajuste C: son la
   prueba roja de T-C/T-D, PRs #25/#26 aún abiertos): `evidence/t-c-red` y
   `evidence/t-d-red` — nunca se tocan sin orden del usuario.
2. Ramas **mergeadas en `origin/main`** (verificado por `git merge-base
   --is-ancestor`, no por nombre) → **borrar**: el historial del código queda en
   `main` y en el PR correspondiente.
3. **Líneas históricas** (rama del ciclo anterior consolidada en `main`,
   predecesoras documentadas como «archivo histórico», y las squash-mergeadas
   que el ancestro no detecta) → **archivar**: push del ref como
   `archive/<nombre>` y borrado del original.
4. **No se toca**: `main`, toda rama NO mergeada (incluye los PRs abiertos y el
   trabajo en curso de otros encargos), y la lista `--protect` (añadidos a las
   protegidas por defecto).

Modos: `--dry-run` (POR DEFECTO — lista y clasifica sin tocar nada) y `--apply`
(actúa solo sobre mergeadas + históricas de archivo; las `evidence/*` además
requieren `--include-evidence`; con `--apply` se exige `--push-url <url con
credenciales>` porque el borrado/archive requiere push — el token NUNCA se
escribe en disco ni en `.git/config`).

Uso (agente, clon local):
    python3 scripts/archive_branch.py --dry-run
    python3 scripts/archive_branch.py --apply --include-evidence \
        --push-url https://x-access-token:$GIT_TOKEN@github.com/kayb28/mihonfix.git
"""
import argparse
import subprocess
import sys

DEFAULT_PROTECTED = [
    "evidence/t-c-red",  # Ajuste C (CHAT_EQUIPO.md): prueba roja de T-C, PR #25 abierto
    "evidence/t-d-red",  # Ajuste C (CHAT_EQUIPO.md): prueba roja de T-D, PR #26 abierto
]

# Líneas históricas (por qué, en el inventario de docs/REGISTRO.md):
DEFAULT_ARCHIVE = [
    # ciclo anterior del visor, consolidada en main (= v0.21.3-fork.1); AGENTS §3 «archivo histórico»
    "feature/webgpu-clean",
    # predecesora de feat/t6-page-state-machine-wiring; AGENTS §3 «queda como archivo histórico»
    "feat/reader-page-state-wiring",
    # squash-mergeada en main como c8d2f52 (T1–T7): el contenido está en main, el
    # ancestro no lo detecta; se archiva por prudencia en lugar de borrar
    "fix/viewer-refactor-t1-t7",
]

EXIT_OK = 0
EXIT_ERRORS = 1


def git(*args, check=True):
    out = subprocess.run(["git", *args], capture_output=True, text=True)
    if check and out.returncode != 0:
        raise RuntimeError(f"git {' '.join(args[:3])} falló: {out.stderr.strip()[:200]}")
    return out


def remote_branches():
    """[(nombre, sha)] de refs/remotes/origin, sin el ref base 'origin', ni HEAD ni main."""
    out = git("for-each-ref", "refs/remotes/origin", "--format=%(refname:short) %(objectname)")
    pairs = []
    for line in out.stdout.splitlines():
        parts = line.split()
        if len(parts) != 2:
            continue
        name, sha = parts
        if not name.startswith("origin/"):  # el ref base 'origin' NO es una rama
            continue
        name = name[len("origin/"):]
        if name == "HEAD" or name == "main":
            continue
        pairs.append((name, sha))
    return pairs


def is_merged(sha):
    out = git("merge-base", "--is-ancestor", sha, "origin/main", check=False)
    return out.returncode == 0


def classify(name, sha, protected, archive_list):
    """(categoría, acción). El estado de merge se comprueba por ancestro, nunca por nombre."""
    if name == "main" or name in protected:
        return ("protegida", "no tocar")
    if name.startswith("evidence/"):
        return ("evidence (rojo intencional)", "borrar tras documentar en REGISTRO")
    if name in archive_list:
        return ("línea histórica", "archivar como archive/" + name)
    if is_merged(sha):
        return ("mergeada en main", "borrar")
    return ("no mergeada (en curso o pendiente)", "no tocar")


def main(argv):
    ap = argparse.ArgumentParser(description="Clasifica/limpia ramas mergeadas del fork (T-15.4).")
    ap.add_argument("--dry-run", action="store_true", help="solo listar (default)")
    ap.add_argument("--apply", action="store_true", help="ejecutar (borrar/archivar); por defecto solo listar")
    ap.add_argument("--push-url", default=None, help="URL de push con credenciales (solo --apply; nunca en disco)")
    ap.add_argument("--protect", default="", help="ramas extra intocables, separadas por coma")
    ap.add_argument("--archive", default="", help="ramas extra a archivar bajo archive/, separadas por coma")
    ap.add_argument("--include-evidence", action="store_true", help="con --apply, borra también las evidence/* consumidas (NO las protegidas); exige que su rojo esté documentado en REGISTRO")
    args = ap.parse_args(argv)

    if args.apply and args.dry_run:
        print("[ERROR] --apply y --dry-run son excluyentes.")
        return EXIT_ERRORS
    if args.apply and not args.push_url:
        print("[ERROR] --apply requiere --push-url (borrar/archivar requiere push; el token va en la URL, nunca en disco).")
        return EXIT_ERRORS

    protected = list(DEFAULT_PROTECTED) + [p.strip() for p in args.protect.split(",") if p.strip()]
    archive_list = list(DEFAULT_ARCHIVE) + [a.strip() for a in args.archive.split(",") if a.strip()]

    rows = []
    for name, sha in remote_branches():
        cat, action = classify(name, sha, protected, archive_list)
        rows.append((name, sha[:9], cat, action))

    print(f"{'rama':<42} {'tip':<10} {'categoría':<28} acción")
    print("-" * 100)
    for name, sha, cat, action in sorted(rows):
        print(f"{name:<42} {sha:<10} {cat:<28} {action}")
    print("-" * 100)

    to_delete = [r for r in rows if r[3] == "borrar"]
    to_archive = [r for r in rows if r[3].startswith("archivar")]
    evidence_rows = [r for r in rows if r[3] == "borrar tras documentar en REGISTRO"]
    untouchable = len(rows) - len(to_delete) - len(to_archive) - len(evidence_rows)
    print(f"\nResumen: {len(to_delete)} mergeadas a borrar · {len(evidence_rows)} evidence (borrar solo con --include-evidence) · {len(to_archive)} a archivar · {untouchable} sin tocar")

    if not args.apply:
        print("Modo --dry-run (default): no se ha tocado nada. Revisa el inventario en docs/REGISTRO.md y aprueba antes de --apply.")
        return EXIT_OK

    # --apply: solo mergeadas + históricas de la lista; las categorías 'no tocar' y
    # 'protegida' nunca llegan aquí. Las evidence/* solo con --include-evidence
    # (su rojo debe estar ya documentado en REGISTRO; las protegidas quedan fuera).
    failures = 0
    for name, sha, cat, action in rows:
        if action == "borrar":
            print(f"[BORRAR] origin/{name}")
            if git("push", args.push_url, "--delete", f"refs/heads/{name}", check=False).returncode != 0:
                failures += 1
                print(f"[ERROR] no se pudo borrar origin/{name}")
        elif action.startswith("archivar"):
            print(f"[ARCHIVAR] origin/{name} -> archive/{name}")
            archived = git("push", args.push_url, f"refs/remotes/origin/{name}:refs/heads/archive/{name}", check=False)
            if archived.returncode != 0:
                failures += 1
                print(f"[ERROR] archivar {name} fallo; NO se borra el original")
                continue
            if git("push", args.push_url, "--delete", f"refs/heads/{name}", check=False).returncode != 0:
                failures += 1
                print(f"[ERROR] archivado {name}, pero no se pudo borrar el original")
        elif action == "borrar tras documentar en REGISTRO" and args.include_evidence:
            print(f"[BORRAR-EVIDENCE] origin/{name}")
            if git("push", args.push_url, "--delete", f"refs/heads/{name}", check=False).returncode != 0:
                failures += 1
                print(f"[ERROR] no se pudo borrar origin/{name}")
    if failures:
        print(f"\nAplicado con {failures} fallo(s). Anota el resultado en docs/REGISTRO.md (regla AGENTS.md §5.3).")
        return EXIT_ERRORS
    print("\nAplicado. Anota el resultado en docs/REGISTRO.md (regla AGENTS.md §5.3).")
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
