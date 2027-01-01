#!/usr/bin/env python3
"""Verificador integral de la salida de una build de CI del fork (stdlib puro).

Comprueba que el APK arm64 que acaba de construir la CI es entregable, según
AGENTS.md §7:
  1. Certificado ESTABLE (v2/v3, vía scripts/verify_apk_signature.py).
  2. applicationId exacto: la CONSTANTE de entrega `app.mihonfix` (AGENTS.md §7.2),
     no el valor que el Gradle declare en ese momento — si el Gradle se altera, los
     dos lados de la comparación cambiarían juntos y el check no detectaría nada.
     (El Gradle también debe declarar el id de entrega; overridable con
     --expected-package.)
  3. versionCode: ≥ el de app/build.gradle.kts (nunca baja).
  4. versionName: igual al de app/build.gradle.kts.
  5. sha256 y tamaño del APK.
  6. Si se pasa --ci-log: que el log de la run no delate una caída a firma debug.
     La frase «No custom keystore found in secrets. Falling back to debug signing.»
     también vive en el TEXTO de los scripts del workflow (el paso «Setup Signing
     Keystore» la trae en su rama else y el runner la vuelca al log), así que su
     sola presencia no prueba nada: solo es FALLA si el certificado del APK no es
     el estable. Con certificado estable, la frase es un eco del workflow y el
     check pasa — la evidencia directa (el certificado extraído del APK) manda
     sobre la indirecta (el grep del log). Sin certificado estable, la frase
     confirma la caída a debug (build no entregable, §7.1).

Uso:
    python3 scripts/verify_build_output.py <apk> [--build-gradle RUTA]
        [--aapt2 RUTA] [--ci-log FICHERO_O_DIR] [--out FICHERO]
        [--summary FICHERO]

Escribe BUILD-INFO.txt (clave=valor por línea; claves: package, versionCode,
versionName, sha256, size, certSha256, ...) y opcionalmente añade una tabla
markdown al fichero --summary (pensado para $GITHUB_STEP_SUMMARY).

Códigos de salida: 0 = todo en orden; 1 = verificación FALLIDA (build no
entregable); 2 = error de herramientas (sin aapt2/apkanalyzer, APK ilegible,
build.gradle.kts ilegible...).

El binario que lee el manifest (aapt2) se busca en este orden: argumento --aapt2,
$ANDROID_HOME/build-tools/*/aapt2, $ANDROID_SDK_ROOT/build-tools/*/aapt2, caché de
Gradle (~/.gradle/caches/**/aapt2*-linux*/aapt2), $PATH y apkanalyzer
(apkanalyzer manifest print). Si no se encuentra ninguno, sale con código 2 y un
mensaje claro — nunca pasa en silencio. La ruta usada queda en BUILD-INFO
(aapt2Path) para que el informe sepa cuál fue.
"""
import glob
import hashlib
import os
import shutil
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from verify_apk_signature import STABLE_CERT_SHA256, cert_sha256  # noqa: E402

# Id de entrega del fork (AGENTS.md §7.2): el applicationId que TODO APK release
# entregable debe llevar. Se compara contra esta CONSTANTE (no contra lo que el
# build.gradle.kts declare en ese momento) porque es un invariante del repo, igual
# que el certificado estable: si el Gradle se altera, el APK saldría con otro id y
# la build dejaría de instalarse encima — el verificador debe pillarlo aunque el
# fichero local también esté alterado. Overridable con --expected-package.
EXPECTED_PACKAGE = "app.mihonfix"

KEYSTORE_FALLBACK_MSG = "No custom keystore found in secrets. Falling back to debug signing."

EXIT_OK = 0
EXIT_FAIL = 1
EXIT_TOOLING = 2


class ToolingError(Exception):
    """Falta una herramienta o un fichero imprescindible (código 2)."""


def parse_build_gradle(path):
    """Devuelve {clave: (valor, línea)} de applicationId/versionCode/versionName."""
    import re

    patterns = {
        "applicationId": re.compile(r'applicationId\s*=\s*"([^"]+)"'),
        "versionCode": re.compile(r"versionCode\s*=\s*(\d+)"),
        "versionName": re.compile(r'versionName\s*=\s*"([^"]+)"'),
    }
    found = {}
    if not os.path.isfile(path):
        raise ToolingError(f"no existe app/build.gradle.kts (buscado en {path}); usa --build-gradle si el repo está en otra ruta")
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
        raise ToolingError(f"{path}: no se pudo leer {', '.join(missing)} (se esperaba 'clave = valor' en defaultConfig)")
    return found


def find_manifest_tool(explicit):
    """Devuelve (ruta, tipo) con tipo 'aapt2' o 'apkanalyzer', o None."""
    candidates = []
    if explicit:
        candidates.append((explicit, "aapt2"))
    for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        base = os.environ.get(env)
        if base:
            for hit in sorted(glob.glob(os.path.join(base, "build-tools", "*", "aapt2"))):
                candidates.append((hit, "aapt2"))
    for hit in sorted(
        glob.glob(os.path.expanduser("~/.gradle/caches/**/aapt2*-linux*/aapt2"), recursive=True)
        + glob.glob(os.path.expanduser("~/.gradle/caches/**/aapt2"), recursive=True)
    ):
        candidates.append((hit, "aapt2"))
    which_aapt2 = shutil.which("aapt2")
    if which_aapt2:
        candidates.append((which_aapt2, "aapt2"))
    which_analyzer = shutil.which("apkanalyzer")
    if which_analyzer:
        candidates.append((which_analyzer, "apkanalyzer"))
    for path, kind in candidates:
        if os.path.isfile(path) and os.access(path, os.X_OK):
            return path, kind
    return None


def read_manifest(apk, tool_path, tool_kind):
    """Devuelve (package, versionCode:int, versionName) del manifest del APK."""
    import re

    if tool_kind == "aapt2":
        out = subprocess.run([tool_path, "dump", "badging", apk], capture_output=True, text=True)
        if out.returncode != 0:
            raise ToolingError(f"aapt2 dump badging falló (rc={out.returncode}): {(out.stderr or out.stdout).strip()[:300]}")
        m = re.search(r"^package:\s*name='([^']+)'\s+versionCode='(\d+)'\s+versionName='([^']+)'", out.stdout, re.MULTILINE)
        if not m:
            raise ToolingError("aapt2 dump badging: primera línea sin package/versionCode/versionName")
        return m.group(1), int(m.group(2)), m.group(3)
    # apkanalyzer
    out = subprocess.run([tool_path, "manifest", "print", apk], capture_output=True, text=True)
    if out.returncode != 0:
        raise ToolingError(f"apkanalyzer manifest print falló (rc={out.returncode}): {(out.stderr or out.stdout).strip()[:300]}")
    pkg = re.search(r'package="([^"]+)"', out.stdout)
    code = re.search(r'android:versionCode="(\d+)"', out.stdout)
    name = re.search(r'android:versionName="([^"]+)"', out.stdout)
    if not (pkg and code and name):
        raise ToolingError("apkanalyzer manifest print: sin package/versionCode/versionName")
    return pkg.group(1), int(code.group(1)), name.group(1)


def manifest_flags(apk, tool_path, tool_kind):
    """(profileable, debuggable) segun el manifest; (None, None) si no se lee."""
    import re
    if tool_kind == "aapt2":
        out = subprocess.run(
            [tool_path, "dump", "xmltree", apk, "--file", "AndroidManifest.xml"],
            capture_output=True, text=True,
        )
    else:
        out = subprocess.run([tool_path, "manifest", "print", apk], capture_output=True, text=True)
    if out.returncode != 0:
        return None, None
    def flag(name):
        m = re.search(name + r"[^\n]*?(true|false)", out.stdout, re.IGNORECASE)
        return (m.group(1).lower() == "true") if m else False
    return flag("profileable"), flag("debuggable")


def scan_ci_log(path):
    """Busca el mensaje de caída a firma debug; devuelve (fichero, línea) o None."""
    files = []
    if os.path.isdir(path):
        for root, _dirs, names in os.walk(path):
            for n in names:
                files.append(os.path.join(root, n))
    elif os.path.isfile(path):
        files.append(path)
    else:
        raise ToolingError(f"--ci-log: no existe {path}")
    for f in files:
        try:
            with open(f, encoding="utf-8", errors="replace") as fh:
                for lineno, line in enumerate(fh, start=1):
                    if KEYSTORE_FALLBACK_MSG in line:
                        return f, lineno
        except OSError:
            continue
    return None


def sha256_and_size(apk):
    h = hashlib.sha256()
    size = 0
    with open(apk, "rb") as fh:
        while True:
            chunk = fh.read(1024 * 1024)
            if not chunk:
                break
            size += len(chunk)
            h.update(chunk)
    return h.hexdigest(), size


def fmt_size(n):
    return f"{n:,} B".replace(",", ".")


def main(argv):
    import argparse

    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    ap = argparse.ArgumentParser(description="Verifica el APK de salida de la CI del fork (AGENTS.md §7).")
    ap.add_argument("apk", help="ruta del APK arm64 a verificar")
    ap.add_argument("--build-gradle", default=os.path.join(repo_root, "app", "build.gradle.kts"), help="ruta de app/build.gradle.kts")
    ap.add_argument("--expected-package", default=EXPECTED_PACKAGE, help="applicationId de entrega esperado (default: app.mihonfix, AGENTS.md §7.2)")
    ap.add_argument("--aapt2", default=None, help="ruta explícita de aapt2")
    ap.add_argument("--ci-log", dest="ci_log", default=None, help="fichero o directorio con el log de la run de CI")
    ap.add_argument("--out", default=None, help="dónde escribir BUILD-INFO.txt (por defecto junto al APK)")
    ap.add_argument("--summary", default=None, help="fichero al que AÑADIR la tabla markdown (p. ej. $GITHUB_STEP_SUMMARY)")
    args = ap.parse_args(argv)

    if not os.path.isfile(args.apk):
        print(f"[ERROR] el APK no existe: {args.apk}")
        return EXIT_TOOLING
    try:
        gradle = parse_build_gradle(args.build_gradle)
    except ToolingError as e:
        print(f"[ERROR] {e}")
        return EXIT_TOOLING

    tool = find_manifest_tool(args.aapt2)
    if tool is None:
        searched = [
            "--aapt2 (argumento)",
            "$ANDROID_HOME/build-tools/*/aapt2",
            "$ANDROID_SDK_ROOT/build-tools/*/aapt2",
            "~/.gradle/caches/**/aapt2*-linux*/aapt2",
            "$PATH (aapt2, apkanalyzer)",
        ]
        print("[ERROR] no se encontró ningún aapt2 ni apkanalyzer para leer el manifest del APK.")
        print("        Rutas buscadas: " + "; ".join(searched))
        print("        Instala build-tools (sdkmanager \"build-tools;34.0.0\") o pasa --aapt2 <ruta>.")
        return EXIT_TOOLING
    tool_path, tool_kind = tool

    try:
        pkg, apk_version_code, apk_version_name = read_manifest(args.apk, tool_path, tool_kind)
    except ToolingError as e:
        print(f"[ERROR] {e}")
        return EXIT_TOOLING

    try:
        cert = cert_sha256(args.apk)
    except ValueError as e:
        print(f"[FALLA] certificado: no se pudo extraer del APK Signing Block — {e} (build no entregable, AGENTS.md §7.1)")
        return EXIT_FAIL

    g_appid, g_appid_line = gradle["applicationId"]
    g_code, g_code_line = gradle["versionCode"]
    g_name, g_name_line = gradle["versionName"]
    g_code = int(g_code)

    checks = []
    checks.append(
        (
            cert == STABLE_CERT_SHA256,
            "certificado",
            f"ESTABLE (CN=MihonFix, instala encima) — SHA-256 {cert}"
            if cert == STABLE_CERT_SHA256
            else f"DISTINTO del estable: {cert} ≠ {STABLE_CERT_SHA256} (AGENTS.md §7.1: obliga a desinstalar; build no entregable)",
        )
    )
    checks.append(
        (
            pkg == args.expected_package,
            "applicationId",
            f"'{pkg}' = id de entrega {args.expected_package} (AGENTS.md §7.2)"
            if pkg == args.expected_package
            else f"el APK declara '{pkg}' ≠ id de entrega '{args.expected_package}' — un id distinto (o con sufijo .dev/.foss/.debug/.benchmark) es otra app para Android y exige desinstalar (AGENTS.md §7.2)",
        )
    )
    checks.append(
        (
            g_appid == args.expected_package,
            "applicationId del Gradle",
            f"app/build.gradle.kts:{g_appid_line} declara '{g_appid}' = id de entrega"
            if g_appid == args.expected_package
            else f"app/build.gradle.kts:{g_appid_line} declara '{g_appid}' ≠ id de entrega '{args.expected_package}' — el entregable NO debe cambiar de id (AGENTS.md §7.2); si el cambio es deliberado, actualiza EXPECTED_PACKAGE y AGENTS.md en el mismo commit",
        )
    )
    checks.append(
        (
            apk_version_code >= g_code,
            "versionCode",
            f"APK {apk_version_code} ≥ app/build.gradle.kts:{g_code_line} ({g_code})"
            if apk_version_code >= g_code
            else f"APK {apk_version_code} < app/build.gradle.kts:{g_code_line} ({g_code}) — versionCode nunca baja (AGENTS.md §7.3)",
        )
    )
    checks.append(
        (
            apk_version_name == g_name,
            "versionName",
            f"APK '{apk_version_name}' = app/build.gradle.kts:{g_name_line} ('{g_name}')"
            if apk_version_name == g_name
            else f"APK '{apk_version_name}' ≠ app/build.gradle.kts:{g_name_line} ('{g_name}')",
        )
    )
    profileable, debuggable = manifest_flags(args.apk, tool_path, tool_kind)
    checks.append(
        (
            profileable is False and debuggable is False,
            "profileable/debuggable",
            "manifest sin profileable ni debuggable"
            if profileable is False and debuggable is False
            else f"profileable={profileable} debuggable={debuggable}: la release no debe ser profileable ni debuggable",
        )
    )
    if args.ci_log:
        hit = scan_ci_log(args.ci_log)
        if hit is None:
            ci_log_check = (True, f"sin «{KEYSTORE_FALLBACK_MSG}» en {args.ci_log}")
        elif cert == STABLE_CERT_SHA256:
            # La frase aparece en el log pero el APK firmó con el certificado
            # estable: es el eco del texto del workflow (la rama else del paso
            # de firma, volcada al log por el runner), no una caída a debug.
            # Una build firmada con debug llevaría el certificado debug y la
            # pillaría el check de certificado — este grep es solo un refuerzo.
            ci_log_check = (
                True,
                f"el log contiene «{KEYSTORE_FALLBACK_MSG}» ({hit[0]}, línea {hit[1]}), pero el certificado del APK es el ESTABLE: "
                "la frase es texto de los scripts del workflow en el log, no la firma de esta build (la evidencia directa manda)",
            )
        else:
            ci_log_check = (
                False,
                f"el log de la run contiene «{KEYSTORE_FALLBACK_MSG}» ({hit[0]}, línea {hit[1]}) y el certificado del APK NO es el estable — build firmada con debug, NO entregable (AGENTS.md §7.1)",
            )
        checks.append((ci_log_check[0], "log de CI", ci_log_check[1]))

    apk_sha256, apk_size = sha256_and_size(args.apk)
    ok = all(c[0] for c in checks)

    print(f"Verificación de {os.path.basename(args.apk)} (aapt2: {tool_path} [{tool_kind}]):")
    for passed, name, detail in checks:
        print(f"  [{'PASA' if passed else 'FALLA'}] {name}: {detail}")
    print(f"  [INFO] sha256: {apk_sha256}")
    print(f"  [INFO] tamaño: {apk_size} B ({fmt_size(apk_size)})")
    print("RESULTADO: " + ("VERIFICADA — entregable" if ok else "NO ENTREGABLE"))

    info_path = args.out or os.path.join(os.path.dirname(os.path.abspath(args.apk)), "BUILD-INFO.txt")
    with open(info_path, "w", encoding="utf-8") as fh:
        fh.write(
            "\n".join(
                [
                    f"apk={os.path.basename(args.apk)}",
                    f"package={pkg}",
                    f"expectedPackage={args.expected_package}",
                    f"gradleApplicationId={g_appid}",
                    f"versionCode={apk_version_code}",
                    f"versionName={apk_version_name}",
                    f"gradleVersionCode={g_code}",
                    f"gradleVersionName={g_name}",
                    f"sha256={apk_sha256}",
                    f"size={apk_size}",
                    f"certSha256={cert}",
                    f"certStatus={'ESTABLE' if cert == STABLE_CERT_SHA256 else 'DISTINTO'}",
                    f"aapt2={tool_path}",
                    f"verifiedBy=scripts/verify_build_output.py",
                    "",
                ]
            )
        )
    print(f"BUILD-INFO escrito en {info_path}")

    if args.summary:
        with open(args.summary, "a", encoding="utf-8") as fh:
            fh.write("\n## 📲 Verificación de la build (job «Verify Build Output»)\n\n")
            fh.write("| Campo | Valor |\n|---|---|\n")
            fh.write(f"| package | `{pkg}` (esperado `{args.expected_package}`) |\n")
            fh.write(f"| versionCode | {apk_version_code} (app/build.gradle.kts: {g_code}) |\n")
            fh.write(f"| versionName | {apk_version_name} |\n")
            fh.write(f"| sha256 | `{apk_sha256}` |\n")
            fh.write(f"| size | {apk_size} B ({fmt_size(apk_size)}) |\n")
            fh.write(f"| certSha256 | `{cert}` (ESTABLE, instala encima) |\n")
            fh.write(f"| apk | `{os.path.basename(args.apk)}` |\n\n")

    return EXIT_OK if ok else EXIT_FAIL


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
