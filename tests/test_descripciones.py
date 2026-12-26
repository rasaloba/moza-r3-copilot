#!/usr/bin/env python3
"""Tests de descripciones-v1.csv (232 coches) y del contrato Kotlin.

Sin compilar Android: el .kt se comprueba por su contrato textual.
Ejecutar: python3 -B app/tests/test_descripciones.py
"""
import csv
import pathlib
import re
import unittest
from collections import Counter

APP = pathlib.Path(__file__).resolve().parents[1]
ROOT = APP.parent
CSV_DATA = APP / "data/descripciones-v1.csv"
CSV_ASSETS = APP / "android/app/src/main/assets/descripciones-v1.csv"
PERFILES = APP / "android/app/src/main/assets/perfiles-v3.csv"
CATALOGO = ROOT / "cars-catalog.csv"
KOTLIN = (APP / "android/app/src/main/java/com/alberto/mozar3/data"
          / "CarDescriptions.kt")


def leer(path):
    with open(path, encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


class TestDescripciones(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rows = leer(CSV_DATA)
        cls.perfiles = leer(PERFILES)
        cls.catalogo = {(r["game"], r["car_name"]): r for r in leer(CATALOGO)}
        cls.perfil_por_id = {r["profile_id"]: r for r in cls.perfiles}

    def test_copias_identicas(self):
        self.assertEqual(CSV_DATA.read_bytes(), CSV_ASSETS.read_bytes())

    def test_cabecera_y_232_ids_exactos(self):
        with open(CSV_DATA, encoding="utf-8", newline="") as f:
            self.assertEqual(next(csv.reader(f)),
                             ["profile_id", "dificultad", "descripcion"])
        self.assertEqual(len(self.rows), 232)
        self.assertEqual([r["profile_id"] for r in self.rows],
                         [r["profile_id"] for r in self.perfiles])
        juegos = Counter(self.perfil_por_id[r["profile_id"]]["game"]
                         for r in self.rows)
        self.assertEqual(juegos["Assetto Corsa"], 178)
        self.assertEqual(juegos["Assetto Corsa Competizione"], 54)

    def test_dificultad_valida(self):
        for r in self.rows:
            self.assertIn(r["dificultad"], {"fácil", "media", "difícil"}, r)
        reparto = Counter(r["dificultad"] for r in self.rows)
        self.assertTrue(all(reparto[d] > 0 for d in reparto), reparto)

    def test_descripcion_forma(self):
        textos = [r["descripcion"] for r in self.rows]
        self.assertEqual(len(set(textos)), 232, "descripciones no únicas")
        for r in self.rows:
            texto = r["descripcion"].strip()
            self.assertTrue(texto, r["profile_id"])
            self.assertTrue(200 <= len(texto) <= 400,
                            (r["profile_id"], len(texto)))
            frases = len(re.findall(r"[.!?](?:\s|$)", texto))
            self.assertTrue(2 <= frases <= 3, (r["profile_id"], frases, texto))
            self.assertTrue(texto.endswith("."), r["profile_id"])

    def test_menciona_el_coche(self):
        for r in self.rows:
            nombre = (self.perfil_por_id[r["profile_id"]]["car_name"]
                      .replace("Gr.A", "Grupo A").replace("GT4.R", "GT4 R"))
            self.assertIn(nombre, r["descripcion"], r["profile_id"])

    def test_sin_cifras_dudosas(self):
        for r in self.rows:
            perfil = self.perfil_por_id[r["profile_id"]]
            texto = r["descripcion"]
            self.assertNotRegex(texto, r"\bCV\b|caballos|km/h")
            permitidos = set(re.findall(r"\d+", perfil["car_name"]))
            permitidos.add(perfil["lock_degrees_total"])
            permitidos.add("911")  # familia del 991/992, no una cifra
            # Configuración/clase (V8, GT3, Fórmula 1) no es cifra dudosa.
            limpio = re.sub(r"\b(?:V|GT)\d+\b|Fórmula 1|Grupo \d", "", texto)
            for numero in re.findall(r"\d+", limpio):
                self.assertIn(numero, permitidos,
                              (r["profile_id"], numero, texto))

    def test_dificultad_por_clase(self):
        for r in self.rows:
            perfil = self.perfil_por_id[r["profile_id"]]
            clase = perfil["class_category"]
            dif = r["dificultad"]
            if clase in ("F1/monoplaza", "prototipo", "drift"):
                self.assertEqual(dif, "difícil", r["profile_id"])
            if clase in ("GT4", "copa monomarca", "calle/deportivo"):
                self.assertIn(dif, {"fácil", "media"}, r["profile_id"])
            if clase == "GT3":
                self.assertIn(dif, {"media", "difícil"}, r["profile_id"])
            if clase == "clásico":
                servo = self.catalogo[(perfil["game"],
                                        perfil["car_name"])]["power_steering"]
                if servo == "sin asistencia":
                    self.assertEqual(dif, "difícil", r["profile_id"])

    def test_contrato_kotlin(self):
        kt = KOTLIN.read_text(encoding="utf-8")
        self.assertIn("package com.alberto.mozar3.data", kt)
        self.assertIn("data class CarDescription(", kt)
        for campo in ("val profileId: String", "val dificultad: String",
                      "val descripcion: String"):
            self.assertIn(campo, kt)
        self.assertIn("object CarDescriptions", kt)
        self.assertIn(
            "fun parse(csv: String): Map<String, CarDescription>", kt)
        self.assertIn(
            "fun load(context: Context): Map<String, CarDescription>", kt)
        self.assertIn('"descripciones-v1.csv"', kt)


if __name__ == "__main__":
    unittest.main(verbosity=2)
