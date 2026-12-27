package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.t

/**
 * Mapeo perfil → foto fotorrealista de estudio (assets `carphotos/`).
 *
 * Las fotos son imágenes generadas (estudio, fondo negro, tres cuartos
 * delantera, sin logotipos) empaquetadas en la app: la app sigue siendo
 * 100 % offline y no descarga nada. Hay dos tamaños por foto:
 * `<clave>-mini.webp` (≈480 px, lista) y `<clave>-ficha.webp` (≈1024 px,
 * detalle); [CarThumbnail] elige según su parámetro `large`.
 *
 * Resolución de un perfil a su foto, en orden:
 * 1. Foto propia del modelo: la clave es el id del perfil sin el prefijo
 *    de juego y con «:» → «_» (p. ej. `acc:ferrari-296-gt3` →
 *    `acc_ferrari-296-gt3`). Para añadir la foto de un modelo concreto en
 *    el futuro basta soltar sus dos WebP en `assets/carphotos/` con esa
 *    clave: no hace falta tocar código.
 * 2. Variante del mismo modelo base: se quitan sufijos de versión de los
 *    datos (« Step 1», « Stage 3», « Drift», « Tuned»…) del id y se
 *    reutiliza la foto del modelo base (un M3 E30 Drift se ve como un
 *    M3 E30; es el mismo coche).
 * 3. Foto de un modelo hermano de la misma familia (p. ej. los Porsche
 *    911 GT3 R de ACC comparten foto entre generaciones 991/992 cuando
 *    falta la suya): tabla [FAMILY_ALIAS].
 * 4. Fallback fotorrealista por clase (+ distinciones por nombre dentro
 *    de la clase: época en F1/prototipos, carrocería en calle…): tabla
 *    [CLASS_FALLBACK]. NUNCA se vuelve al antiguo dibujo vectorial: si
 *    todo fallara, la última red es `fallback_gt3` / `fallback_calle`.
 *
 * Cobertura: los 232 perfiles tienen foto propia (las variantes
 * Step/Stage/Evo/PDK muy cercanas comparten la del modelo base, ver
 * photoreal/REGISTRO.md); los pasos (2), (3) y (4) quedan como red de
 * seguridad por si un perfil futuro aún no tiene foto. Originales y
 * registro en photoreal/ en la raíz del repo.
 */
internal object CarPhoto {

    /** Candidatas en orden de preferencia (sin extensión ni tamaño). */
    fun candidatesFor(game: String, classCategory: String, carName: String, profileKey: String?): List<String> =
        buildList {
            if (!profileKey.isNullOrBlank()) {
                add(profileKey)
                val base = baseKey(profileKey)
                if (base != null && base != profileKey) add(base)
                FAMILY_ALIAS[profileKey]?.let { add(it) }
                if (base != null) FAMILY_ALIAS[base]?.let { add(it) }
            }
            add(classFallbackKey(game, classCategory, carName))
            add(if (isRaceClass(classCategory)) "fallback_gt3" else "fallback_calle")
            add("fallback_gt3")
        }.distinct()

    fun fileName(key: String, large: Boolean): String =
        "carphotos/$key-${if (large) "ficha" else "mini"}.webp"

    /** «ac:bmw-m3-e92-step-1» → «ac_bmw-m3-e92»; variantes drift/tuned → base. */
    fun baseKey(profileKey: String): String? {
        var k = profileKey
        val before = k
        k = k.replace(Regex("-(step|stage|st)-?\\d+$"), "")
        k = k.replace(Regex("-(drift|tuned)$"), "")
        return if (k != before) k else null
    }

    /**
     * Hermanos de familia: mismo coche en otra generación/versión cuando
     * aún no tiene foto propia. Solo se apunta a claves con foto real.
     */
    private val FAMILY_ALIAS: Map<String, String> = mapOf(
        // ACC: generaciones del mismo GT3/GT4/GTC.
        "acc_porsche-991-gt3-r" to "acc_porsche-992-gt3-r",
        "acc_porsche-991-ii-gt3-r" to "acc_porsche-992-gt3-r",
        "acc_mclaren-720s-gt3" to "acc_mclaren-720s-gt3-evo",
        "acc_ferrari-488-gt3" to "acc_ferrari-296-gt3",
        "acc_ferrari-488-gt3-evo" to "acc_ferrari-296-gt3",
        "acc_mercedes-amg-gt3" to "acc_mercedes-amg-gt3-evo",
        "acc_audi-r8-lms-gt3" to "acc_audi-r8-lms-evo-ii-gt3",
        "acc_audi-r8-lms-evo-gt3" to "acc_audi-r8-lms-evo-ii-gt3",
        "acc_lamborghini-huracan-gt3" to "acc_lamborghini-huracan-gt3-evo2",
        "acc_lamborghini-huracan-gt3-evo" to "acc_lamborghini-huracan-gt3-evo2",
        "acc_honda-nsx-gt3" to "acc_honda-nsx-gt3-evo",
        "acc_nissan-gt-r-nismo-gt3-2015" to "acc_nissan-gt-r-nismo-gt3-2018",
        "acc_bentley-continental-gt3-2015" to "acc_bentley-continental-gt3-2018",
        "acc_aston-martin-v12-vantage-gt3" to "acc_aston-martin-v8-vantage-gt3",
        "acc_porsche-991-ii-gt3-cup" to "acc_porsche-992-gt3-cup",
        "acc_lamborghini-huracan-super-trofeo" to "acc_lamborghini-huracan-super-trofeo-evo2",
        "acc_ktm-x-bow-gt2" to "acc_ktm-x-bow-gt4",
        // AC: mismo modelo en otra clase/versión.
        "ac_audi-r8-lms-ultra" to "ac_audi-r8-lms-2016",
        "ac_ferrari-488-gt3" to "acc_ferrari-296-gt3",
        "ac_lamborghini-huracan-gt3" to "acc_lamborghini-huracan-gt3-evo2",
        "ac_mclaren-650s-gt3" to "acc_mclaren-720s-gt3-evo",
        "ac_mclaren-mp4-12c-gt3" to "acc_mclaren-720s-gt3-evo",
        "ac_mercedes-benz-sls-amg-gt3" to "acc_mercedes-amg-gt3-evo",
        "ac_mercedes-benz-amg-gt3" to "acc_mercedes-amg-gt3-evo",
        "ac_nissan-gt-r-nismo-gt3" to "acc_nissan-gt-r-nismo-gt3-2018",
        "ac_bmw-z4-gt3" to "acc_bmw-m4-gt3",
        "ac_porsche-911-gt3-r-2016" to "acc_porsche-992-gt3-r",
        "ac_scuderia-glickenhaus-scg-003" to "fallback_gt3",
        "ac_porsche-911-gt3-cup-2017" to "acc_porsche-992-gt3-cup",
        "ac_lamborghini-huracan-super-trofeo" to "acc_lamborghini-huracan-super-trofeo-evo2",
        "ac_maserati-granturismo-mc-gt4" to "acc_maserati-mc20-gt2",
        "ac_porsche-cayman-gt4-clubsport" to "acc_porsche-718-cayman-gt4-clubsport",
        "ac_lotus-2-eleven-gt4" to "ac_lotus-2-eleven",
        "ac_chevrolet-corvette-c7r" to "fallback_gt2",
        "ac_ferrari-458-gt2" to "fallback_gt2",
        "ac_bmw-m3-gt2" to "fallback_gt2",
        "ac_lotus-evora-gtc" to "fallback_gt2",
        "ac_lotus-evora-gte" to "fallback_gt2",
        "ac_lotus-evora-gte-carbon" to "fallback_gt2",
        "ac_lotus-evora-gx" to "fallback_gt2",
        "ac_porsche-911-rsr-2017" to "fallback_gt2",
        "ac_scuderia-glickenhaus-p4-5-competizione" to "fallback_gt2",
        "ac_mclaren-f1-gtr" to "fallback_gt1",
        "ac_maserati-mc12-gt1" to "fallback_gt1",
        "ac_porsche-911-gt1" to "fallback_gt1",
        "ac_porsche-935-78-moby-dick" to "acc_porsche-935",
    )

    private fun isRaceClass(classCategory: String): Boolean {
        val c = classCategory.lowercase()
        return c.contains("gt") || c.contains("proto") || c.contains("f1") ||
            c.contains("copa") || c.contains("touring") || c.contains("track") ||
            c.contains("rally") || c.contains("drift") || c.contains("tcx") || c.contains("gtc")
    }

    /** Fallback fotorrealista por clase (claves `fallback_*` en assets). */
    fun classFallbackKey(game: String, classCategory: String, carName: String): String {
        val c = classCategory.lowercase()
        val n = carName.lowercase()
        return when {
            "gt3" in c -> "fallback_gt3"
            "gt4" in c -> "fallback_gt4"
            "gt2" in c || "gte" in c -> "fallback_gt2"
            "gt1" in c -> "fallback_gt1"
            "gtc" in c -> "fallback_gtc"
            "tcx" in c -> "fallback_tcx"
            "copa" in c || "cup" in c || "challenge" in c || "trofeo" in c -> "fallback_gtc"
            "touring" in c || "tcr" in c || "turismo" in c -> "fallback_touring"
            "track" in c -> "fallback_trackday"
            "drift" in c -> "fallback_drift"
            "rally" in c -> "fallback_rally"
            "prototipo" in c || "lmp" in c -> when {
                "spyder" in n || "spider" in n || "barchetta" in n -> "fallback_proto_open"
                "787" in n || "962" in n || "917" in n || "908" in n || "c9" in n ||
                    "gt40" in n || "330" in n -> "fallback_proto_classic"
                else -> "fallback_proto_modern"
            }
            "f1" in c || "monoplaza" in c || "formula" in c -> when {
                "250f" in n || "type 25" in n || "type 49" in n || "312/67" in n || "312 67" in n ->
                    "fallback_f1_vintage"
                "312t" in n || "type 72" in n || "98t" in n -> "fallback_f1_seventies"
                "fa01" in n || "tatuus" in n -> "fallback_formula_junior"
                else -> "fallback_f1_modern"
            }
            "clásico" in c || "clasico" in c || "historico" in c -> when {
                "cobra" in n -> "fallback_classic_roadster"
                "250 gto" in n || "miura" in n || "stradale" in n || "33 stradale" in n ->
                    "fallback_classic_sleek"
                "595" in n || "500" in n -> "fallback_classic_city"
                else -> "fallback_classic_boxy"
            }
            "supercoche" in c || "superdeportivo" in c || "hyper" in c -> "fallback_supercar"
            else -> when {
                isSuv(n) -> "fallback_suv"
                isHatch(n) -> "fallback_hatch"
                isSedan(n) -> "fallback_sedan"
                isRoadster(n) -> "fallback_roadster"
                else -> "fallback_calle"
            }
        }
    }

    private fun isSuv(n: String): Boolean = listOf(
        "cayenne", "macan", "levante", "urus", "suv",
    ).any { it in n }

    private fun isHatch(n: String): Boolean = listOf(
        "abarth 500", "abarth 595", "mito", "giulietta", "audi s1", "golf",
        "hatch", "a45", "civic", "megane", "clio", "polo", "fiesta",
    ).any { it in n }

    private fun isSedan(n: String): Boolean = listOf(
        "panamera", "quattroporte", "giulia", "avant", "wagon", "estate",
        "sedan", "berlina", "m5", "rs6", "c63", "e63", "alfieri",
    ).any { it in n }

    private fun isRoadster(n: String): Boolean = listOf(
        "boxster", "roadster", "spyder", "mx-5", "miata", "cabrio",
        "convertible", "z4", "s2000",
    ).any { it in n }
}
