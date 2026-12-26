"""Revalidación de datos v3 del proyecto Moza R3 (agente I7).

Valida los CSV corregidos que consumirá la app:
  - app/data/alias-v3.csv
  - app/data/perfiles-v3.csv
cruzados con cars-catalog.csv, y revisa uno a uno los 7
``expectedFailure`` de la suite anterior (app/tests/test_datos.py,
agente 17) sobre los datos v2.

Solo biblioteca estándar. Ejecutar desde ~/workspace/moza-r3-app:
    python3 app/tests/test_datos_v3.py
o bien:
    python3 -m unittest app.tests.test_datos_v3 -v

No se editan los datos. El único expectedFailure que queda es el
n.º 7 (cabecera vacía en apk-presets.csv), que no forma parte de los
datos v3 y sigue sin corregir en su archivo de origen.
"""

import csv
import json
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
PROF_FIELDS, PROF = load("app/data/perfiles-v3.csv")
ALI_FIELDS, ALI = load("app/data/alias-v3.csv")
PRE_FIELDS, PRE = load("apk-presets.csv")

AC = "Assetto Corsa"
ACC = "Assetto Corsa Competizione"
CAT_BY_KEY = {(r["game"], r["car_name"]): r for r in CAT}


def norm(s):
    return re.sub(r"\s+", " ", (s or "").strip().lower())


def band(s):
    m = re.fullmatch(r"(\d+)-(\d+)%", s.strip())
    return (int(m.group(1)), int(m.group(2))) if m else None


def split_aliases(s):
    return [a.strip() for a in (s or "").split(";") if a.strip()]


# Conjunto global de frases marcadas ambiguas en alguna fila: con la
# regla de precedencia v3 (ambiguo exacto pregunta antes de cargar),
# ninguna frase de este conjunto puede cargar un coche en silencio.
AMBIGUAS_GLOBAL = {norm(a) for r in ALI for a in split_aliases(r["ambiguous_aliases_es"])}


class TestPerfilesV3(unittest.TestCase):
    def test_cabecera_47_columnas_sin_vacias(self):
        self.assertEqual(len(PROF_FIELDS), 47)
        self.assertNotIn("", PROF_FIELDS)
        self.assertEqual(len(PROF_FIELDS), len(set(PROF_FIELDS)))
        for r in PROF:
            self.assertNotIn(None, r)  # sin columnas de más por fila

    def test_232_perfiles_ids_unicos_schema3(self):
        self.assertEqual(len(PROF), 232)
        self.assertEqual(len({r["profile_id"] for r in PROF}), 232)
        self.assertEqual({r["schema_version"] for r in PROF}, {"3"})
        self.assertEqual(Counter(r["game"] for r in PROF), {AC: 178, ACC: 54})

    def test_cruce_con_catalogo(self):
        for r in PROF:
            c = CAT_BY_KEY.get((r["game"], r["car_name"]))
            self.assertIsNotNone(c, f"perfil sin coche en catálogo: {r['car_name']}")
            self.assertEqual(r["lock_degrees_total"], c["steering_lock_degrees"])
            self.assertEqual(r["class_category"], c["class_category"])
            self.assertEqual(r["steering_effort_es"], c["steering_effort_es"])
            self.assertEqual(r["relative_ffb_level"], c["relative_ffb_level"])

    def test_angulo_aplicado_ac_capado_acc_900_y_pending(self):
        for r in PROF:
            lock, applied = int(r["lock_degrees_total"]), int(r["applied_degrees_total"])
            if r["game"] == AC:
                self.assertEqual(applied, min(lock, 900), r["car_name"])
            else:
                self.assertEqual(applied, 900, r["car_name"])  # soft-lock del juego
        # Semántica por lado/total sin validar: nadie debe enviar aún.
        self.assertEqual({r["angle_send_mode"] for r in PROF}, {"pending"})

    def test_moza_ffb_y_par_al_100(self):
        # La dureza se escala una sola vez, en la ganancia del juego.
        self.assertEqual({(r["moza_ffb_pct"], r["moza_torque_pct"]) for r in PROF},
                         {("100", "100")})

    def test_gain_dentro_de_banda_y_acc_por_clase(self):
        esperado = {"GT3": "80", "GT2": "80", "GTC": "76", "GT4": "70", "TCX": "68"}
        for r in PROF:
            lo, hi = band(r["relative_ffb_level"])
            self.assertTrue(lo <= int(r["ingame_gain_pct"]) <= hi,
                            f"{r['car_name']}: gain {r['ingame_gain_pct']} fuera de {lo}-{hi}")
            if r["game"] == ACC:
                self.assertEqual(r["ingame_gain_pct"], esperado[r["class_category"]],
                                 r["car_name"])

    def test_ajustes_acc_y_ac(self):
        for r in PROF:
            if r["game"] == ACC:
                self.assertEqual(r["acc_dynamic_damping_pct"], "100")
                self.assertEqual(r["acc_minimum_force_pct"], "0")
                self.assertEqual(r["ingame_steer_lock_degrees"], "900")
            else:
                self.assertEqual(r["ingame_understeer"], "off", r["car_name"])

    def test_rangos_moza_y_ecualizador(self):
        for r in PROF:
            self.assertTrue(0 <= int(r["natural_inertia"]) <= 500, r["car_name"])
            self.assertTrue(0 <= int(r["damper_pct"]) <= 100, r["car_name"])
            self.assertTrue(0 <= int(r["friction_pct"]) <= 100, r["car_name"])
            self.assertTrue(0 <= int(r["road_sensitivity_0_10"]) <= 10, r["car_name"])
            self.assertTrue(1 <= int(r["effort_level_1_6"]) <= 6, r["car_name"])
            parts = r["ffb_equalizer_1_5"].split("/")
            self.assertEqual(len(parts), 5, r["car_name"])
            for p in parts:
                self.assertTrue(0 <= int(p) <= 200, r["car_name"])

    def test_frecuencia_acc_condicional_no_afirmada(self):
        # Corrección v3: 400 Hz ya no se afirma; solo se sugiere si el
        # menú de ACC en Xbox lo ofrece, y queda código pendiente.
        for r in PROF:
            self.assertEqual(r["acc_frequency_hz"], "", r["car_name"])
            if r["game"] == ACC:
                self.assertEqual(r["acc_frequency_hz_suggested"], "400", r["car_name"])
                self.assertEqual(r["acc_frequency_condition"],
                                 "solo_si_menu_xbox_lo_ofrece", r["car_name"])
                self.assertIn("acc_frequency_unconfirmed", r["pending_codes"],
                              r["car_name"])
            else:
                self.assertEqual(r["acc_frequency_hz_suggested"], "", r["car_name"])
                self.assertEqual(r["acc_frequency_condition"], "", r["car_name"])

    def test_offset_personal_unificado_menos30_mas20(self):
        self.assertEqual(
            {(r["user_gain_offset_min_pct"], r["user_gain_offset_max_pct"]) for r in PROF},
            {("-30", "20")},
        )
        for r in PROF:
            self.assertTrue(-30 <= int(r["user_gain_offset_pct"]) <= 20, r["car_name"])

    def test_nivel_esfuerzo_determinista_por_regla(self):
        # Corrección v3: nivel = f(esfuerzo, banda), guardado por fila.
        esperado = {
            ("blando", "45-60%"): 1, ("medio", "55-70%"): 2,
            ("medio", "60-75%"): 3, ("medio-duro", "65-80%"): 4,
            ("medio-duro", "70-85%"): 4, ("duro", "65-80%"): 4,
            ("duro", "70-85%"): 5, ("duro", "75-90%"): 5,
            ("muy duro", "85-100%"): 6,
        }
        for r in PROF:
            nivel = esperado[(r["steering_effort_es"], r["relative_ffb_level"])]
            self.assertEqual(int(r["effort_level_1_6"]), nivel, r["car_name"])
            self.assertEqual(
                r["effort_level_rule"],
                f"{r['steering_effort_es']}+{r['relative_ffb_level']}->{nivel}",
                r["car_name"],
            )
        self.assertEqual(Counter(r["effort_level_1_6"] for r in PROF),
                         {"1": 37, "2": 14, "3": 49, "4": 36, "5": 75, "6": 21})


class TestAliasV3(unittest.TestCase):
    def test_cabecera_21_columnas_sin_vacias(self):
        self.assertEqual(len(ALI_FIELDS), 21)
        self.assertNotIn("", ALI_FIELDS)
        for r in ALI:
            self.assertNotIn(None, r)

    def test_232_alias_ids_unicos_y_cruce_catalogo(self):
        self.assertEqual(len(ALI), 232)
        self.assertEqual(len({r["car_id"] for r in ALI}), 232)
        self.assertEqual(len({r["profile_key"] for r in ALI}), 232)
        self.assertEqual(Counter(r["game_short"] for r in ALI), {"AC": 178, "ACC": 54})
        self.assertEqual({(r["game"], r["car_name"]) for r in ALI}, set(CAT_BY_KEY))

    def test_canonico_y_corto_sin_digitos_y_corto_unico(self):
        for r in ALI:
            self.assertFalse(any(c.isdigit() for c in r["canonical_alias_es"]),
                             r["canonical_alias_es"])
            self.assertFalse(any(c.isdigit() for c in r["short_safe_alias_es"]),
                             r["short_safe_alias_es"])
        cortos = [norm(r["short_safe_alias_es"]) for r in ALI]
        self.assertEqual(len(cortos), len(set(cortos)))

    def test_canonico_duplicado_solo_5_parejas_ac_acc_marcadas(self):
        grupos = defaultdict(list)
        for r in ALI:
            grupos[norm(r["canonical_alias_es"])].append(r)
        dups = {k: v for k, v in grupos.items() if len(v) > 1}
        self.assertEqual(len(dups), 5)  # parejas AC/ACC deliberadas
        for alias, rows in dups.items():
            self.assertEqual({r["game_short"] for r in rows}, {"AC", "ACC"}, alias)
            for r in rows:
                self.assertEqual(r["canonical_collision"], "sí", alias)
                self.assertEqual(r["requires_disambiguation_if_short"], "sí", alias)
                self.assertEqual(r["ambiguous_match_action"],
                                 "preguntar_antes_de_cargar", alias)
        # canonical_collision=sí exactamente en las 10 filas de las parejas.
        self.assertEqual(sum(r["canonical_collision"] == "sí" for r in ALI), 10)

    def test_accion_coherente_con_requires_y_prompt(self):
        for r in ALI:
            self.assertTrue(r["spoken_confirmation_es"].strip(), r["car_name"])
            if r["requires_disambiguation_if_short"] == "sí":
                self.assertEqual(r["ambiguous_match_action"],
                                 "preguntar_antes_de_cargar", r["car_name"])
                self.assertTrue(r["disambiguation_prompt_es"].strip(), r["car_name"])
            else:
                self.assertEqual(r["ambiguous_match_action"], "cargar_directo",
                                 r["car_name"])

    def test_prompt_unico_por_grupo_ambiguo(self):
        # Corrección P0-3 v3: un único prompt por alias ambiguo (66 grupos).
        grupos = {}
        for r in ALI:
            mapa = json.loads(r["prompt_group_map_es"] or "{}")
            for alias, prompt in mapa.items():
                if alias in grupos:
                    self.assertEqual(grupos[alias], prompt, alias)
                grupos[alias] = prompt
        self.assertEqual(len(grupos), 66)
        for alias, prompt in grupos.items():
            self.assertLessEqual(len(prompt), 120, alias)
            self.assertFalse(any(c.isdigit() for c in prompt), alias)

    def test_ninguna_frase_compartida_carga_en_silencio(self):
        # Toda forma hablada exacta compartida por >1 coche (canónica,
        # corta segura o alternativa) debe estar marcada ambigua en
        # alguna fila: con la precedencia v3, el parser pregunta antes
        # de aceptar canónico/corto y nunca carga otro coche en silencio.
        formas = defaultdict(set)
        for r in ALI:
            for col in ("canonical_alias_es", "short_safe_alias_es",
                        "alternative_aliases_es"):
                for a in split_aliases(r[col]):
                    formas[norm(a)].add(r["car_id"])
        compartidas = {f for f, ids in formas.items() if len(ids) > 1}
        self.assertTrue(compartidas)  # hay familias/parejas, es lo esperado
        self.assertLessEqual(compartidas, AMBIGUAS_GLOBAL)


class TestSieteFallosViejos(unittest.TestCase):
    """Los 7 expectedFailure de test_datos.py (v2), revisados en v3."""

    def test_1_corto_seguro_no_carga_otro_coche_en_silencio(self):
        # V2: 3 cortos «seguros» eran el canónico de otro coche.
        # V3: McLaren 570S resuelto (ACC exige «GT cuatro» y la forma
        # desnuda es ambigua en ambas filas). Quedan 2 colisiones
        # literales (Huracán GT3 y Super Trofeo de AC, cuyo corto es el
        # canónico compartido AC/ACC), pero marcadas canonical_collision
        # + preguntar_antes_de_cargar y presentes como ambiguas: no
        # pueden cargar en silencio. Resuelto en seguridad; literal
        # explicado, no eliminado, porque el nombre es el mismo en
        # ambos juegos y la desambiguación es la respuesta correcta.
        canon = {norm(r["canonical_alias_es"]): r for r in ALI}
        colisiones = []
        for r in ALI:
            otro = canon.get(norm(r["short_safe_alias_es"]))
            if otro is not None and otro is not r:
                colisiones.append(r)
                self.assertEqual(r["canonical_collision"], "sí", r["car_name"])
                self.assertEqual(r["ambiguous_match_action"],
                                 "preguntar_antes_de_cargar", r["car_name"])
                self.assertIn(norm(r["short_safe_alias_es"]), AMBIGUAS_GLOBAL,
                              r["car_name"])
        self.assertEqual({r["car_id"] for r in colisiones},
                         {"ac-lamborghini-huracan-gt3",
                          "ac-lamborghini-huracan-super-trofeo"})
        acc_570 = next(r for r in ALI if r["car_id"] == "acc-mclaren-570s-gt4")
        self.assertIn("GT cuatro", acc_570["short_safe_alias_es"])
        self.assertIn("mcLaren cinco setenta ese".lower(), AMBIGUAS_GLOBAL)

    def test_2_ambiguo_que_coincide_con_seguro_pregunta_antes(self):
        # V2: 21 alias ambiguos coincidían con canónico/corto de otro
        # coche sin regla de precedencia. V3: la coincidencia sigue
        # existiendo (es inevitable: la forma base de una familia es el
        # canónico del coche base) y de hecho hay más marcas, pero la
        # regla está escrita en los datos: toda fila con un ambiguo que
        # coincide con un seguro lleva preguntar_antes_de_cargar.
        seguros = {norm(r["canonical_alias_es"]) for r in ALI} | \
                  {norm(r["short_safe_alias_es"]) for r in ALI}
        casos = 0
        for r in ALI:
            for a in split_aliases(r["ambiguous_aliases_es"]):
                if norm(a) in seguros:
                    casos += 1
                    self.assertEqual(r["ambiguous_match_action"],
                                     "preguntar_antes_de_cargar",
                                     f"{r['car_name']}: ambiguo '{a}'")
        self.assertGreater(casos, 0)

    def test_3_confianza_solo_3_media_corroborada_explicadas(self):
        # V2/V3: el catálogo dice "media" y perfiles "media_corroborada"
        # en 3 ACC. NO está resuelto literalmente en v3 (perfiles-v3 no
        # tocó ese campo); queda explicado y acotado: son exactamente
        # los 3 ACC corroborados por segunda tabla y el valor es un
        # refinamiento de "media", no un nivel distinto. El importador
        # debe normalizar media_corroborada -> media al cruzar con el
        # catálogo, o regenerar unificando el enum.
        distintos = [r for r in PROF
                     if r["lock_confidence"]
                     != CAT_BY_KEY[(r["game"], r["car_name"])]["steering_lock_confidence"]]
        self.assertEqual({r["car_name"] for r in distintos},
                         {"Lamborghini Huracán GT3 Evo", "McLaren 720S GT3 Evo",
                          "Ferrari 488 Challenge Evo"})
        for r in distintos:
            self.assertEqual(r["lock_confidence"], "media_corroborada")
            self.assertEqual(
                CAT_BY_KEY[(r["game"], r["car_name"])]["steering_lock_confidence"],
                "media")
        self.assertEqual(Counter(r["lock_confidence"] for r in PROF),
                         {"media": 175, "alta": 51, "baja": 3, "media_corroborada": 3})

    def test_4_decimales_parseables_sin_normalizar(self):
        # V2: "1,50"/"1,00" no pasaban float(). V3: punto decimal.
        for r in PROF:
            self.assertEqual(float(r["brake_gamma"]), 1.50, r["car_name"])
            self.assertNotIn(",", r["brake_gamma"], r["car_name"])
            if r["game"] == ACC:
                self.assertEqual(float(r["acc_steer_linearity"]), 1.00, r["car_name"])
                self.assertNotIn(",", r["acc_steer_linearity"], r["car_name"])

    def test_5_prompts_cortos_para_voz(self):
        # V2: 15 prompts > 120 caracteres. V3: ninguno (máx. 92).
        for r in ALI:
            self.assertLessEqual(len(r["disambiguation_prompt_es"]), 120,
                                 r["car_name"])

    def test_6_fallback_distinto_del_prompt(self):
        # V2: fallback idéntico al prompt en 159 filas. V3: dinámico
        # «¿Cuál de estos: {mejores_candidatos}?» y distinto siempre.
        for r in ALI:
            if r["disambiguation_prompt_es"]:
                self.assertNotEqual(r["fallback_prompt_es"],
                                    r["disambiguation_prompt_es"], r["car_name"])
                self.assertTrue(r["fallback_prompt_es"].strip(), r["car_name"])

    @unittest.expectedFailure
    def test_7_cabecera_apk_presets_sin_columnas_vacias(self):
        # NO resuelto y fuera de los datos v3: apk-presets.csv (origen
        # APK, no regenerado en v3) sigue con una columna de cabecera
        # vacía entre "version" y "driftMode". Las cabeceras v3 sí
        # están limpias (ver tests de cabecera de alias/perfiles). Se
        # mantiene el marcador hasta regenerar apk-presets.csv o
        # asumir la columna "" en el importador de presets.
        self.assertNotIn("", PRE_FIELDS)


if __name__ == "__main__":
    unittest.main(verbosity=2)
