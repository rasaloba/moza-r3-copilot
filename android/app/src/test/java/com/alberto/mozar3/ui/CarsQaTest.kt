package com.alberto.mozar3.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QA B7: textos de confianza y filtrado de la lista de 232 coches. */
class CarsQaTest {

    private fun car(
        id: String,
        name: String,
        game: String = "Assetto Corsa",
        carClass: String = "GT3",
        favorite: Boolean = false,
        recent: Boolean = false,
    ) = CarUiItem(
        id = id,
        game = game,
        name = name,
        carClass = carClass,
        lockDegreesTotal = 900,
        appliedDegreesTotal = 900,
        effortLabel = "duro",
        effortLevel1To6 = 4,
        lockConfidence = "media",
        isFavorite = favorite,
        isRecent = recent,
    )

    @Test
    fun `media corroborada no sale cruda en el detalle`() {
        val texto = confidenceText("media_corroborada")
        assertTrue(texto, texto.startsWith("Media corroborada"))
        assertFalse(texto, texto.contains('_'))
        assertEquals(
            "Baja · ángulo estimado por clase; puede necesitar ajuste",
            confidenceText("baja"),
        )
        assertEquals("Sin indicar", confidenceText(""))
    }

    @Test
    fun `busqueda sin acentos y por palabras en cualquier orden`() {
        val cars = listOf(
            car("acc:huracan", "Lamborghini Huracán GT3", "Assetto Corsa Competizione"),
            car("ac:911", "Porsche 911 GT3", "Assetto Corsa"),
        )
        val porNombre = filterCars(cars, "huracan", CarGameFilter.ALL, null, CarSort.NAME)
        assertEquals(listOf("acc:huracan"), porNombre.map { it.id })
        val porJuego = filterCars(
            cars, "competizione huracan", CarGameFilter.ALL, null, CarSort.NAME,
        )
        assertEquals(listOf("acc:huracan"), porJuego.map { it.id })
        val soloAc = filterCars(
            cars, "", CarGameFilter.ASSETTO_CORSA, null, CarSort.NAME,
        )
        assertEquals(listOf("ac:911"), soloAc.map { it.id })
    }

    @Test
    fun `favoritos y recientes vacios no devuelven toda la lista`() {
        val cars = listOf(car("ac:a", "Abarth 500"), car("ac:b", "Alfa Romeo GTA"))
        assertTrue(
            filterCars(cars, "", CarGameFilter.FAVORITES, null, CarSort.NAME).isEmpty(),
        )
        assertTrue(
            filterCars(cars, "", CarGameFilter.RECENT, null, CarSort.NAME).isEmpty(),
        )
        val conFavorito = listOf(
            car("ac:a", "Abarth 500"),
            car("ac:b", "Alfa Romeo GTA", favorite = true),
        )
        assertEquals(
            listOf("ac:b"),
            filterCars(conFavorito, "", CarGameFilter.FAVORITES, null, CarSort.NAME)
                .map { it.id },
        )
    }
}
