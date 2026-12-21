#!/usr/bin/env python3
"""Fixture rojo→verde de la Regla 2 del checker (endurecida, tablero §4 del 2026-12-02).

El viejo `versionCode\\D{0,30}?(\\d+)` capturaba dígitos de tokens vecinos: una línea
que citara «sha256», un run id o un sha PEGADOS a «versionCode» se leía como una
afirmación de otro versionCode (el incidente real: el «sha256» de AGENTS.md:196 se
leyó como «versionCode 256»). El CLAIM_RE endurecido solo acepta un número pegado
(≤10 no-palabra, opcional «hoy»/«actual») y corto (1-3 dígitos, sin \\w detrás).

Ejecución: python3 -m unittest discover -s scripts/tests -v
"""

import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent
_spec = importlib.util.spec_from_file_location(
    "check_docs_consistency", SCRIPTS / "check_docs_consistency.py"
)
checker = importlib.util.module_from_spec(_spec)
sys.modules[_spec.name] = checker
_spec.loader.exec_module(checker)

# El regex viejo, conservado aquí para la parte ROJA del fixture: demuestra el
# falso positivo que endureció la Regla 2 (los tokens vecinos capturados).
OLD_CLAIM_RE = checker.__dict__.get("_OLD_CLAIM_RE_FOR_TEST", None) or __import__("re").compile(
    r"versionCode\D{0,30}?(\d+)"
)

GRADLE_45 = {"versionCode": ("45", 40)}


def scan_text(text, gradle=GRADLE_45):
    """Escanea un doc sintético con la Regla 2 y devuelve los mensajes de issues.

    Lleva el marcador build-state válido (Regla 1) para que solo hable la Regla 2.
    """
    marker = "<!-- build-state: versionCode=45 versionName=0.21.3 applicationId=app.mihonfix -->\n\n"
    with tempfile.TemporaryDirectory() as td:
        doc = Path(td) / "AGENTS_fixture.md"
        doc.write_text(marker + text + "\n", encoding="utf-8")
        issues = []
        checker.scan_doc(str(doc), doc, td, gradle, False, issues)
        return [msg for _, _, msg in issues]


class ClaimReEndurecidoTest(unittest.TestCase):
    """VERDE: el CLAIM_RE endurecido ya no captura dígitos de tokens vecinos."""

    def test_sha256_pegado_a_versioncode_ya_no_es_claim(self):
        # El caso del incidente de AGENTS.md:196: «versionCode» + «sha256» pegado.
        self.assertEqual(
            scan_text("El correctivo re-firma con el versionCode del build, sha256 `8fdfcc42…b1cca6`, run 46502031689."),
            [],
        )

    def test_run_id_y_fechas_cercanas_no_son_claim(self):
        self.assertEqual(
            scan_text("versionCode fijado en el bump del run 46500527035 (2026-11-30)."),
            [],
        )

    def test_sha_de_commit_en_medio_no_es_claim(self):
        self.assertEqual(
            scan_text("El versionCode de la merge `b8a989b09` quedó congelado hasta la próxima."),
            [],
        )

    def test_claim_pegada_valida_no_da_error(self):
        self.assertEqual(scan_text("Desde el 17/11/2026 todo vive consolidado en main (versionCode 45 tras el bump)."), [])

    def test_claim_hoy_bold_valida_no_da_error(self):
        self.assertEqual(scan_text("- `versionCode` (hoy **45**, bump de la orden «tablero») debe ser siempre ≥ al instalado."), [])

    def test_claim_incoherente_sigue_dando_error(self):
        errors = scan_text("versionCode 44 desde el bump del 2026-12-02.")
        self.assertEqual(len(errors), 1)
        self.assertIn("afirma versionCode 44", errors[0])

    def test_claim_hoy_incoherente_sigue_dando_error(self):
        errors = scan_text("El `versionCode` (hoy **44**) quedó desfasado.")
        self.assertEqual(len(errors), 1)


class TablaResumenClaimTest(unittest.TestCase):
    """La fila-resumen de ESTADO.md también es una afirmación de versionCode.

    CLAIM_RE no la captura (entre la palabra y el número van los nombres de las
    otras columnas) y la fila quedó congelada en un valor viejo sin que el
    checker lo detectara (cruce del 2026-12-21). TABLE_CLAIM_RE la cubre.
    """

    def test_fila_resumen_incoherente_da_error(self):
        errors = scan_text("| versionCode / versionName / applicationId | 44 / «0.21.3» / `app.mihonfix` | evidencia |")
        self.assertEqual(len(errors), 1)
        self.assertIn("afirma versionCode 44", errors[0])

    def test_fila_resumen_coherente_no_da_error(self):
        self.assertEqual(
            scan_text("| versionCode / versionName / applicationId | 45 / «0.21.3» / `app.mihonfix` | evidencia |"),
            [],
        )


class ViejoClaimReRojoTest(unittest.TestCase):
    """ROJA: el fixture que el viejo regex leía mal — la razón del endurecimiento."""

    def test_el_viejo_regex_capturaba_256_del_sha256(self):
        # El caso real del incidente: el token vecino DESPUÉS de «versionCode».
        self.assertEqual(OLD_CLAIM_RE.search("versionCode del build, sha256 `8fdfcc42…b1cca6`.").group(1), "256")

    def test_el_viejo_regex_capturaba_run_ids_enteros(self):
        self.assertEqual(OLD_CLAIM_RE.search("versionCode del bump, run 46500527035").group(1), "46500527035")

    def test_el_nuevo_regex_no_matchea_ninguno_de_esos(self):
        self.assertIsNone(checker.CLAIM_RE.search("versionCode del build, sha256 `8fdfcc42…b1cca6`."))
        self.assertIsNone(checker.CLAIM_RE.search("versionCode del bump, run 46500527035"))


if __name__ == "__main__":
    unittest.main()
