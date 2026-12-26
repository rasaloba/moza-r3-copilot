"""Tests de datos del proyecto Moza R3 (agente 17/20).

Valida los CSV que consumirá la app:
  - cars-catalog.csv
  - research-20/wave2-perfiles-v2.csv
  - research-20/wave2-alias-v2.csv
  - apk-presets.csv

Solo biblioteca estándar (no hay pytest en el entorno).
Ejecutar desde la raíz del proyecto (~/workspace/moza-r3-app):
    python3 -m unittest app.tests.test_datos -v
o directamente:
    python3 app/tests/test_datos.py

Los defectos de datos ya conocidos y aún sin corregir se marcan con
@unittest.expectedFailure: la suite queda verde, el defecto queda
rastreado y, cuando se corrija el dato, unittest avisará de
"unexpected success" para retirar el marcador. No se editan los datos.
"""

import csv
import re
import unittest
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]  # moza-r3-app/


def load(rel):
    with open(ROOT / rel, encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        return reader.fieldnames, list(reader)


CAT_FIELDS, CAT = load("cars-catalog.csv")
PROF_FIELDS, PROF = load("research-20/wave2-perfiles-v2.csv")
ALI_FIELDS, ALI = load("research-20/wave2-alias-v2.csv")
PRE_FIELDS, PRE = load("apk-presets.csv")

AC = "Assetto Corsa"
ACC = "Assetto Corsa Competizione"


def norm(s):
    return re.sub(r"\s+", " ", (s or "").strip().lower())


def band(s):
    m = re.fullmatch(r"(\d+)-(\d+)%", s.strip())
    return (int(m.group(1)), int(m.group(2))) if m else None


class TestCatalogo(unittest.TestCase):
    def test_232_coches_178_ac_54_acc(self):
        self.assertEqual(len(CAT), 232)
        self.assertEqual(Counter(r["game"] for r in CAT), {AC: 178, ACC: 54})

    def test_clave_juego_coche_unica(self):
        keys = [(r["game"], r["car_name"]) for r in CAT]
        self.assertEqual(len(keys), len(set(keys)))

    def test_sin_campos_vacios(self):
        for r in CAT:
            for k, v in r.items():
                self.assertTrue(v and v.strip(), f"{r['car_name']}: campo {k} vacío")

    def test_angulos_enteros_plausibles(self):
        for r in CAT:
            lock = int(r["steering_lock_degrees"])  # ValueError si no es entero
            self.assertTrue(180 <= lock <= 1440, f"{r['car_name']}: {lock}°")

    def test_confianza_y_reparto(self):
        self.assertEqual(
            Counter((r["game"], r["steering_lock_confidence"]) for r in CAT),
            {(AC, "media"): 175, (AC, "baja"): 3, (ACC, "alta"): 51, (ACC, "media"): 3},
        )

    def test_esfuerzo_vocabulario(self):
        self.assertLessEqual(
            {r["steering_effort_es"] for r in CAT},
            {"blando", "medio", "medio-duro", "duro", "muy duro"},
        )

    def test_banda_ffb_parseable_y_ordenada(self):
        for r in CAT:
            b = band(r["relative_ffb_level"])
            self.assertIsNotNone(b, f"{r['car_name']}: {r['relative_ffb_level']}")
            self.assertTrue(0 < b[0] < b[1] <= 100)

    def test_fuente_angulo_url(self):
        for r in CAT:
            self.assertTrue(
                r["steering_lock_source"].startswith("http"),
                f"{r['car_name']}: fuente sin URL",
            )


class TestPerfilesV2(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cat = {(r["game"], r["car_name"]): r for r in CAT}

    def test_232_perfiles_ids_unicos_schema2(self):
        self.assertEqual(len(PROF), 232)
        self.assertEqual(len({r["profile_id"] for r in PROF}), 232)
        self.assertEqual({r["schema_version"] for r in PROF}, {"2"})
        self.assertEqual(Counter(r["game"] for r in PROF), {AC: 178, ACC: 54})

    def test_cruce_con_catalogo(self):
        for r in PROF:
            c = self.cat.get((r["game"], r["car_name"]))
            self.assertIsNotNone(c, f"perfil sin coche en catálogo: {r['car_name']}")
            self.assertEqual(r["lock_degrees_total"], c["steering_lock_degrees"])
            self.assertEqual(r["class_category"], c["class_category"])
            self.assertEqual(r["steering_effort_es"], c["steering_effort_es"])
            self.assertEqual(r["relative_ffb_level"], c["relative_ffb_level"])

    def test_angulo_aplicado_ac_capado_acc_900(self):
        for r in PROF:
            lock, applied = int(r["lock_degrees_total"]), int(r["applied_degrees_total"])
            if r["game"] == AC:
                self.assertEqual(applied, min(lock, 900), r["car_name"])
            else:
                self.assertEqual(applied, 900, r["car_name"])  # soft-lock del juego

    def test_angle_send_mode_pending(self):
        # Semántica por lado/total sin validar: nadie debe enviar aún.
        self.assertEqual({r["angle_send_mode"] for r in PROF}, {"pending"})

    def test_moza_ffb_y_par_al_100(self):
        # La dureza se escala una sola vez, en la ganancia del juego.
        self.assertEqual({(r["moza_ffb_pct"], r["moza_torque_pct"]) for r in PROF},
                         {("100", "100")})

    def test_gain_dentro_de_banda(self):
        for r in PROF:
            lo, hi = band(r["relative_ffb_level"])
            self.assertTrue(lo <= int(r["ingame_gain_pct"]) <= hi,
                            f"{r['car_name']}: gain {r['ingame_gain_pct']} fuera de {lo}-{hi}")

    def test_gain_acc_por_clase(self):
        esperado = {"GT3": "80", "GT2": "80", "GTC": "76", "GT4": "70", "TCX": "68"}
        for r in PROF:
            if r["game"] == ACC:
                self.assertEqual(r["ingame_gain_pct"], esperado[r["class_category"]],
                                 r["car_name"])

    def test_ajustes_acc(self):
        for r in PROF:
            if r["game"] == ACC:
                self.assertEqual(r["acc_dynamic_damping_pct"], "100")
                self.assertEqual(r["acc_minimum_force_pct"], "0")
                self.assertEqual(r["ingame_steer_lock_degrees"], "900")

    def test_ajustes_ac_understeer_off(self):
        for r in PROF:
            if r["game"] == AC:
                self.assertEqual(r["ingame_understeer"], "off", r["car_name"])

    def test_rangos_moza(self):
        for r in PROF:
            self.assertTrue(0 <= int(r["natural_inertia"]) <= 500, r["car_name"])
            self.assertTrue(0 <= int(r["damper_pct"]) <= 100, r["car_name"])
            self.assertTrue(0 <= int(r["friction_pct"]) <= 100, r["car_name"])
            self.assertTrue(0 <= int(r["road_sensitivity_0_10"]) <= 10, r["car_name"])
            self.assertTrue(1 <= int(r["effort_level_1_6"]) <= 6, r["car_name"])

    def test_ecualizador_5_bandas(self):
        for r in PROF:
            parts = r["ffb_equalizer_1_5"].split("/")
            self.assertEqual(len(parts), 5, r["car_name"])
            for p in parts:
                self.assertTrue(0 <= int(p) <= 200, r["car_name"])

    def test_brake_gamma_150(self):
        for r in PROF:
            self.assertEqual(float(r["brake_gamma"].replace(",", ".")), 1.50)

    def test_nivel_esfuerzo_gain_monotono(self):
        # A mayor nivel de esfuerzo, gain no menor (bandas por nivel).
        por_nivel = defaultdict(list)
        for r in PROF:
            por_nivel[int(r["effort_level_1_6"])].append(int(r["ingame_gain_pct"]))
        niveles = sorted(por_nivel)
        for a, b in zip(niveles, niveles[1:]):
            self.assertLessEqual(min(por_nivel[a]), min(por_nivel[b]))
            self.assertLessEqual(max(por_nivel[a]), max(por_nivel[b]))

    @unittest.expectedFailure
    def test_confianza_vocabulario_consistente_con_catalogo(self):
        # DEFECTO: 3 ACC dicen "media" en catálogo y "media_corroborada"
        # en perfiles. Un mismo enum debe valer en ambos CSV.
        for r in PROF:
            self.assertEqual(r["lock_confidence"],
                             self.cat[(r["game"], r["car_name"])]["steering_lock_confidence"],
                             r["car_name"])

    @unittest.expectedFailure
    def test_decimales_parseables_sin_normalizar(self):
        # DEFECTO menor: brake_gamma "1,50" y acc_steer_linearity "1,00"
        # no pasan float() directo; el importador debe normalizar coma->punto.
        for r in PROF:
            float(r["brake_gamma"])


class TestAliasV2(unittest.TestCase):
    def test_232_alias_ids_unicos(self):
        self.assertEqual(len(ALI), 232)
        self.assertEqual(len({r["car_id"] for r in ALI}), 232)
        self.assertEqual(len({r["profile_key"] for r in ALI}), 232)
        self.assertEqual(Counter(r["game_short"] for r in ALI), {"AC": 178, "ACC": 54})

    def test_cruce_con_catalogo(self):
        cat_keys = {(r["game"], r["car_name"]) for r in CAT}
        self.assertEqual({(r["game"], r["car_name"]) for r in ALI}, cat_keys)

    def test_canonico_y_corto_sin_digitos(self):
        for r in ALI:
            self.assertFalse(any(c.isdigit() for c in r["canonical_alias_es"]),
                             r["canonical_alias_es"])
            self.assertFalse(any(c.isdigit() for c in r["short_safe_alias_es"]),
                             r["short_safe_alias_es"])

    def test_corto_seguro_unico(self):
        cortos = [norm(r["short_safe_alias_es"]) for r in ALI]
        self.assertEqual(len(cortos), len(set(cortos)))

    def test_canonico_duplicado_solo_parejas_ac_acc_con_prompt(self):
        grupos = defaultdict(list)
        for r in ALI:
            grupos[norm(r["canonical_alias_es"])].append(r)
        dups = {k: v for k, v in grupos.items() if len(v) > 1}
        self.assertEqual(len(dups), 5)  # parejas AC/ACC deliberadas
        for alias, rows in dups.items():
            self.assertEqual({r["game_short"] for r in rows}, {"AC", "ACC"}, alias)
            for r in rows:
                self.assertEqual(r["requires_disambiguation_if_short"], "sí")
                self.assertIn("Competizione", r["disambiguation_prompt_es"])

    def test_requires_implica_prompt_y_confirmacion(self):
        for r in ALI:
            self.assertTrue(r["spoken_confirmation_es"].strip(), r["car_name"])
            if r["requires_disambiguation_if_short"] == "sí":
                self.assertTrue(r["disambiguation_prompt_es"].strip(), r["car_name"])

    @unittest.expectedFailure
    def test_corto_seguro_no_es_canonico_de_otro_coche(self):
        # DEFECTO P0: 3 alias "seguros" son el canónico de otro coche
        # (McLaren 570S GT4 ACC -> "McLaren cinco setenta ese" = AC;
        # Huracán GT3 y Super Trofeo AC -> canónico ACC). Cargarían el
        # juego equivocado en silencio.
        canon = {norm(r["canonical_alias_es"]): r for r in ALI}
        for r in ALI:
            otro = canon.get(norm(r["short_safe_alias_es"]))
            self.assertTrue(otro is None or otro is r,
                            f"{r['car_name']} ({r['game_short']}): corto "
                            f"'{r['short_safe_alias_es']}' es canónico de "
                            f"{otro['car_name']} ({otro['game_short']})" if otro else "")

    @unittest.expectedFailure
    def test_ambiguo_no_es_canonico_ni_corto_de_otro(self):
        # DEFECTO: 21 alias ambiguos coinciden con el canónico/corto
        # seguro de otro coche; sin regla de precedencia escrita, el
        # parser podría cargar directo en vez de preguntar.
        seguros = {norm(r["canonical_alias_es"]) for r in ALI} | \
                  {norm(r["short_safe_alias_es"]) for r in ALI}
        for r in ALI:
            for a in r["ambiguous_aliases_es"].split(";"):
                if a.strip():
                    self.assertNotIn(norm(a), seguros,
                                     f"{r['car_name']}: ambiguo '{a.strip()}'")

    @unittest.expectedFailure
    def test_prompts_cortos_para_voz(self):
        # DEFECTO menor: 15 prompts superan 120 caracteres, largos
        # para leerlos por voz en una desambiguación.
        for r in ALI:
            self.assertLessEqual(len(r["disambiguation_prompt_es"]), 120,
                                 r["car_name"])

    @unittest.expectedFailure
    def test_fallback_distinto_del_prompt(self):
        # DEFECTO menor: en las 159 filas con prompt, fallback_prompt_es
        # es idéntico al prompt; no aporta un segundo intento más corto.
        for r in ALI:
            if r["disambiguation_prompt_es"]:
                self.assertNotEqual(r["fallback_prompt_es"],
                                    r["disambiguation_prompt_es"], r["car_name"])


class TestPresetsApk(unittest.TestCase):
    def test_90_presets_reparto_por_base(self):
        self.assertEqual(len(PRE), 90)
        self.assertEqual(
            Counter(r["base_folder"] for r in PRE),
            {"R3_Base": 14, "R5_Base": 33, "R9_Base": 14,
             "R12_Base": 15, "R16_Base": 8, "R21_Base": 6},
        )

    def test_sin_duplicados_base_fichero(self):
        keys = [(r["base_folder"], r["file"]) for r in PRE]
        self.assertEqual(len(keys), len(set(keys)))

    def test_r3_14_presets_par_100_ffb_alto(self):
        r3 = [r for r in PRE if r["base_folder"] == "R3_Base"]
        self.assertEqual(len(r3), 14)
        for r in r3:
            self.assertEqual(r["maximumTorque"], "100", r["file"])
            self.assertGreaterEqual(int(r["gameForceFeedbackStrength"]), 96, r["file"])

    def test_r3_angulos_por_lado_conocidos(self):
        # Valores de preset en grados por lado (450 = 900 totales en GT).
        r3 = [r for r in PRE if r["base_folder"] == "R3_Base"]
        self.assertLessEqual({r["maximumSteeringAngle"] for r in r3},
                             {"90", "180", "270", "450", "540", "720"})
        gt = [r for r in r3 if r["file"] in ("GT_AC.json", "GT_ACC.json")]
        self.assertEqual({r["maximumSteeringAngle"] for r in gt}, {"450"})

    def test_r3_solo_drift_sin_proteccion_y_solo_rf2_invertido(self):
        r3 = [r for r in PRE if r["base_folder"] == "R3_Base"]
        self.assertEqual([r["file"] for r in r3 if r["safeDrivingEnabled"] != "True"],
                         ["Drift_AC.json"])
        self.assertEqual({r["file"] for r in r3
                          if r["gameForceFeedbackReversal"] == "True"},
                         {"GT_RF2.json", "Performance_RF2.json"})

    def test_r3_filtro_ffb_valores(self):
        r3 = [r for r in PRE if r["base_folder"] == "R3_Base"]
        self.assertLessEqual({r["gameForceFeedbackFilter"] for r in r3},
                             {"30", "42", "46"})

    @unittest.expectedFailure
    def test_cabecera_sin_columnas_vacias(self):
        # DEFECTO menor: apk-presets.csv trae una columna con cabecera
        # vacía (entre "version" y "driftMode"); DictReader la expone
        # como clave "" y puede romper importadores estrictos.
        self.assertNotIn("", PRE_FIELDS)


if __name__ == "__main__":
    unittest.main(verbosity=2)
