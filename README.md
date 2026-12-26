# Moza R3 Companion (borrador)

App Android **no oficial** para ajustar una base **MOZA R3** por Bluetooth LE y cargar perfiles realistas por coche de **Assetto Corsa** y **Assetto Corsa Competizione** (232 coches), con control manual y copiloto por voz en español.

> **No afiliada a MOZA Racing / Gudsen.** MOZA, Assetto Corsa y demás nombres son marcas de sus propietarios. Proyecto comunitario de interoperabilidad, sin garantía. La app oficial sigue siendo la referencia para calibración, firmware y operaciones delicadas.

## Qué hace

- Conecta por BLE con la base y lee/escribe solo parámetros confirmados, verificando cada escritura por lectura de vuelta (la base no devuelve ack válido).
- Perfiles por coche: ángulo de giro, esfuerzo relativo comprimido a los 3,9 Nm del R3, damper/fricción/inercia/EQ y guía de ajustes dentro del juego.
- Copiloto por voz natural: entiende síntomas («se me va al final de las curvas», «quiero girar más», «que no derrape tanto»), propone un cambio cada vez, recuerda qué no funcionó por coche y no lo repite.
- Modo llamada: escucha, responde por voz y vuelve a escuchar solo.
- Presets oficiales del R3 como referencia y biblioteca local sin cuenta.

## Seguridad FFB ⚠️

Es hardware de force feedback: úsala con el volante quieto, sin partida activa y manos fuera al aplicar cambios.

- Lista blanca estricta de comandos; nada de calibración, reset, firmware, torque unlock ni cambio de modo BLE/USB.
- Snapshot previo, diff en orden seguro, verificación por lectura, rollback y deshacer.
- Parámetros sin comando confirmado: solo lectura o no disponibles, nunca inventados.
- Si el volante se mueve o hace fuerza sin explicación: manos fuera y corta la alimentación.

## Estado

Borrador v1.0 probado en un R3 de Xbox (aro ESX, pedales SR-P Lite + Performance Kit). 291 tests unitarios. Pendientes conocidos: escala del muelle de centrado, comando de Road Sensitivity/filtro FFB, LEDs del aro y salida en vivo de pedales por validar en más hardware.

## Compilar

Requiere JDK 17 y Android SDK 35.

```bash
cd android
./gradlew assembleDebug testDebugUnitTest
```

## Estructura

- `android/` — app Kotlin + Jetpack Compose
- `data/` — perfiles, alias de voz, descripciones y presets (CSV/JSON)
- `tests/` — tests de datos y lógica en Python

## Licencia

Código bajo licencia MIT (ver `LICENSE`). Los datos de perfiles son compilación original del proyecto; los valores de presets oficiales se incluyen como referencia factual de interoperabilidad y siguen siendo de sus respectivos propietarios.
