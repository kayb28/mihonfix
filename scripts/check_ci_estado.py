#!/usr/bin/env python3
"""Verificación autenticada de PRs, checks y runs de CI contra la API de GitHub.

Correctivo I15 (PROMPT CORRECTIVO, 2026-11-30). El hueco que cierra: las
verificaciones hechas «sin autenticación» chocan con el rate limit de la API
anónima (60 req/h) y dejan cosas «no verificadas» (REGISTRO, 2026-11-29, encargo
de coherencia documental: «No verificado a 2026-11-29 (API de GitHub
rate-limited sin autenticación)»). Antes esa verificación dependía de scripts
efímeros del workspace del agente (AGENTS.md §6 citaba `create_pr.py`,
`verify_pr.py`, `ci_diag.py`, que no sobreviven al reciclaje del sandbox);
ahora la herramienta vive en el repo, como `check_docs_consistency.py` y
`verify_build_output.py`.

El token SIEMPRE viene del entorno (variable `GITHUB_TOKEN` o `GH_TOKEN`),
nunca del repo ni de disco, nunca se imprime ni se registra (AGENTS.md §6).
La API se consulta con `Accept: application/vnd.github+json`.

Solo stdlib (urllib), sin dependencias de terceros. Códigos de salida:
0 = lo pedido quedó verificado y VERDE (para rama/sha: la run MÁS RECIENTE de cada
workflow está success — las rojas históricas de días pasados no penalizan; para un PR:
todos los checks success o **skipped por diseño** — Publish/Unminified/Determinism solo
corren en `main`/ramas `infra/*`/dispatch: un skip con el resto verde es el estado
normal de un PR de rama, igual que en AGENTS.md §2 «checks verdes (o "skipped"…)»);
1 = algo rojo o sin verificar; 2 = error de herramienta (sin token, sin red,
repo/PR inexistente).

Uso:
    GITHUB_TOKEN=… python3 scripts/check_ci_estado.py                      # PRs abiertos + últimas runs de main
    GITHUB_TOKEN=… python3 scripts/check_ci_estado.py --pr 41              # estado y checks de un PR
    GITHUB_TOKEN=… python3 scripts/check_ci_estado.py --branch correctivo/proceso
    GITHUB_TOKEN=… python3 scripts/check_ci_estado.py --sha <sha>          # runs y check-runs de un commit
    GITHUB_TOKEN=… python3 scripts/check_ci_estado.py --repo kayb28/mihonfix --limit 20
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request

API = "https://api.github.com"
EXIT_OK = 0
EXIT_NOT_GREEN = 1
EXIT_TOOLING = 2


class ToolingError(Exception):
    pass


def get_token():
    for var in ("GITHUB_TOKEN", "GH_TOKEN"):
        tok = os.environ.get(var, "").strip()
        if tok:
            return tok, var
    raise ToolingError(
        "sin token: exporta GITHUB_TOKEN (o GH_TOKEN) antes de llamar — "
        "el token va en el entorno del proceso, nunca en el repo ni en disco (AGENTS.md §6)"
    )


def api_get(path, token):
    url = path if path.startswith("http") else API + path
    req = urllib.request.Request(
        url,
        headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "mihonfix-check-ci-estado",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.load(resp)
    except urllib.error.HTTPError as e:
        if e.code in (403, 429):
            raise ToolingError(
                f"{e.code} en {url}: rate limit o permisos — este script requiere token "
                "(es justo el hueco que cierra: la API anónima se agota)"
            ) from e
        if e.code == 404:
            raise ToolingError(f"404 en {url}: no existe (¿repo/PR/sha mal escrito?)") from e
        raise ToolingError(f"{e.code} en {url}: {e.reason}") from e
    except urllib.error.URLError as e:
        raise ToolingError(f"sin red o API inalcanzable ({url}): {e.reason}") from e


def show_runs(runs, limit):
    print(f"\n== Últimas runs de CI ({min(limit, len(runs))} de {len(runs)}) ==")
    print(f"{'run id':<12} {'workflow':<22} {'rama':<28} {'sha':<10} {'estado':<10} conclusión")
    for r in runs[:limit]:
        wf = (r.get("name") or "?")[:22]
        br = (r.get("head_branch") or "?")[:28]
        sha = (r.get("head_sha") or "")[:9]
        print(f"{r['id']:<12} {wf:<22} {br:<28} {sha:<10} {r.get('status', '?'):<10} {r.get('conclusion') or '—'}")
        print(f"{'':<12} {r.get('html_url', '')}")


def verdict(runs):
    """0 si la run más reciente de cada workflow consultado está success."""
    if not runs:
        print("\nVEREDICTO: SIN RUNS — nada que verificar (push solo-`.md` por diseño, T-15.3/PR #31; "
              "o rama/sha sin pushes de código)")
        return EXIT_NOT_GREEN
    latest = {}
    for r in runs:
        wf = r.get("name") or "?"
        if wf not in latest or r["id"] > latest[wf]["id"]:
            latest[wf] = r
    bad = [r for r in latest.values() if r.get("conclusion") != "success"]
    if bad:
        print(f"\nVEREDICTO: NO VERDE — la run más reciente de {len(bad)} workflow(s) "
              f"no está success ({', '.join(str(r['id']) for r in bad)})")
        return EXIT_NOT_GREEN
    print(f"\nVEREDICTO: VERDE — la run más reciente de cada workflow consultado "
          f"({', '.join(str(r['id']) for r in latest.values()) if latest else 'sin runs'}) está success")
    return EXIT_OK


def main(argv):
    ap = argparse.ArgumentParser(description="PRs, checks y runs de CI verificados con la API autenticada.")
    ap.add_argument("--repo", default="kayb28/mihonfix", help="repo slug (default: kayb28/mihonfix)")
    ap.add_argument("--pr", type=int, help="estado y check-runs de un PR")
    ap.add_argument("--branch", help="últimas runs de una rama")
    ap.add_argument("--sha", help="runs y check-runs de un commit")
    ap.add_argument("--limit", type=int, default=10, help="runs a listar (default 10)")
    args = ap.parse_args(argv)

    try:
        token, var = get_token()
        if args.pr:
            pr = api_get(f"/repos/{args.repo}/pulls/{args.pr}", token)
            print(f"== PR #{pr['number']}: {pr['title']}")
            print(f"   estado={pr['state']} merged={pr['merged']} mergeable_state={pr.get('mergeable_state') or '?'}")
            print(f"   {pr['head']['ref']} → {pr['base']['ref']} @ {pr['head']['sha'][:9]}")
            print(f"   {pr['html_url']}")
            checks = api_get(
                f"/repos/{args.repo}/commits/{pr['head']['sha']}/check-runs?per_page=100", token
            ).get("check_runs", [])
            if not checks:
                print("\n   sin check-runs en la punta (PR solo-`.md`: «Build & Test» no corre por diseño, T-15.3/PR #31)")
            bad = 0
            for c in checks:
                concl = c.get("conclusion")
                if concl == "success":
                    mark = "✅"
                elif concl == "skipped":
                    mark = "⏭️ (por diseño)"
                elif c["status"] != "completed":
                    mark = "⏳"
                    bad += 1
                else:
                    mark = "❌"
                    bad += 1
                print(f"   {mark} {c['name']}: {c['status']} / {concl or '—'}")
            if bad:
                print(f"\nVEREDICTO: NO VERDE — {bad} check(s) fallidos o pendientes de {len(checks)} "
                      "(los ⏭️ skipped por diseño no penalizan)")
                return EXIT_NOT_GREEN
            print(f"\nVEREDICTO: {'VERDE — todo success o skipped por diseño' if checks else 'SIN RUNS por diseño (solo-.md)'}")
            return EXIT_OK
        if args.sha:
            runs = api_get(
                f"/repos/{args.repo}/actions/runs?head_sha={args.sha}&per_page=100", token
            ).get("workflow_runs", [])
        else:
            branch = args.branch or "main"
            runs = api_get(
                f"/repos/{args.repo}/actions/runs?branch={branch}&per_page=100", token
            ).get("workflow_runs", [])
            if not args.branch:
                prs = api_get(f"/repos/{args.repo}/pulls?state=open&per_page=100", token)
                print(f"== PRs abiertos: {len(prs)}")
                for p in prs:
                    print(f"   #{p['number']:<4} {p['head']['ref']} → {p['base']['ref']}: {p['title'][:80]}")
        show_runs(runs, args.limit)
        return verdict(runs)
    except ToolingError as e:
        print(f"[ERROR] {e}", file=sys.stderr)
        return EXIT_TOOLING


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
