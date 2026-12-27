package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t
import com.alberto.mozar3.voice.VoiceLanguage
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Auditoría i18n v1.3: en modo English no debe quedar español visible
 * en textos representativos de todas las pantallas, incluidos los
 * dinámicos ya interpolados (los que antes caían sin traducir).
 */
class I18nCompletenessTest {

    @Before fun english() { UiLanguage.current = VoiceLanguage.EN }
    @After fun restore() { UiLanguage.current = VoiceLanguage.ES }

    private val spanishMarkers = Regex(
        "[áéíóúñ¡¿]|\\b(el|la|los|las|de|del|para|con|sin|que|por|" +
            "una|uno|este|esta|tu|tus|se|al|en|coches|volante|ajuste|" +
            "ajustes|curva|curvas|freno|conecta|conectado|guardado)\\b",
    )

    private fun assertEnglish(spanish: String) {
        val out = t(spanish)
        assertFalse("«$spanish» -> «$out» still looks Spanish",
            spanishMarkers.containsMatchIn(out))
    }

    @Test fun navigationAndSections() {
        listOf(
            "Inicio", "Volante", "Pedales", "Coches", "Voz",
            "Diagnóstico", "Ajustes",
        ).forEach(::assertEnglish)
    }

    @Test fun dynamicTextsWithValues() {
        listOf(
            "Aplicado y verificado por lectura (3 cambio(s)).",
            "Ya estaba así; no se ha escrito nada.",
            "Sin conexión Bluetooth con el R3.",
            "Preset «GT3» guardado en tu móvil.",
            "No he podido leer tu ajuste actual",
            "Foto de",
            "clase",
        ).forEach(::assertEnglish)
    }

    @Test fun spanishModeUntouched() {
        UiLanguage.current = VoiceLanguage.ES
        assertTrue(t("Coches") == "Coches")
        assertTrue(t("Sin conexión Bluetooth con el R3.") ==
            "Sin conexión Bluetooth con el R3.")
    }
}
