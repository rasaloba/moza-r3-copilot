# Moza R3 Copilot (borrador)

¡Hola! Soy Alberto y esta es **mi primera aplicación** 🙂 La he hecho porque juego en Xbox con un Moza R3 y me apetecía poder ajustar el volante a mi manera, con perfiles para cada coche y un copiloto por voz que entienda cómo se comporta el coche en pista.

Todavía es un borrador y seguro que tiene cosas por pulir, pero me hace mucha ilusión compartirlo. Espero de corazón que os guste y que os resulte útil. Si lo probáis, me encantaría que me comentarais qué os parece: qué cambios os gustaría ver, qué cosas echáis en falta y qué mejoraríais. Toda idea, crítica constructiva o reporte de fallo es bienvenido en la pestaña [**Issues**](../../issues). ¡Gracias por pasaros!

## ⬇️ Descargar la APK

Puedes descargar la versión actual (v1.2) lista para instalar en Android desde la sección **[Releases](../../releases/latest)** de este repositorio. Es una APK de depuración sin firmar para la Play Store, así que Android te pedirá permitir la instalación desde el navegador. Úsala bajo tu responsabilidad y lee antes el aviso de seguridad de más abajo.

App Android **no oficial** para ajustar una base **MOZA R3** por Bluetooth LE y cargar perfiles realistas por coche de **Assetto Corsa** y **Assetto Corsa Competizione** (232 coches), con control manual y copiloto por voz en español o inglés.

> **No afiliada a MOZA Racing / Gudsen.** MOZA, Assetto Corsa y demás nombres son marcas de sus propietarios. Proyecto comunitario de interoperabilidad, sin garantía. La app oficial sigue siendo la referencia para calibración, firmware y operaciones delicadas.


## 📸 La app en imágenes

| Selector de coches | Detalle de un coche | Copiloto por voz |
|---|---|---|
| ![Selector de coches](docs/screenshots/coches.png) | ![Detalle Ferrari 488 GT3 Evo](docs/screenshots/detalle-coche.png) | ![Copiloto por voz](docs/screenshots/copiloto-voz.png) |

## Qué hace

- Conecta por BLE con la base y lee/escribe solo parámetros confirmados, verificando cada escritura por lectura de vuelta (la base no devuelve ack válido).
- Perfiles por coche: ángulo de giro, esfuerzo relativo comprimido a los 3,9 Nm del R3, damper/fricción/inercia/EQ y guía de ajustes dentro del juego.
- Copiloto por voz natural: entiende síntomas («se me va al final de las curvas», «quiero girar más», «que no derrape tanto» / "it won't turn under braking", "the rear steps out on exit"), propone un cambio cada vez, recuerda qué no funcionó por coche y no lo repite.
- Modo llamada: escucha, responde por voz y vuelve a escuchar solo.
- Presets oficiales del R3 como referencia y biblioteca local sin cuenta.

## Seguridad FFB ⚠️

Es hardware de force feedback: úsala con el volante quieto, sin partida activa y manos fuera al aplicar cambios.

- Lista blanca estricta de comandos; nada de calibración, reset, firmware, torque unlock ni cambio de modo BLE/USB.
- Snapshot previo, diff en orden seguro, verificación por lectura, rollback y deshacer.
- Parámetros sin comando confirmado: solo lectura o no disponibles, nunca inventados.
- Si el volante se mueve o hace fuerza sin explicación: manos fuera y corta la alimentación.

## Estado

Borrador v1.2 probado en un R3 de Xbox (aro ESX, pedales SR-P Lite + Performance Kit). 314 tests unitarios.

### Novedades v1.2

- **English / Español**: selector de idioma en Ajustes que cambia en caliente toda la app y el sistema de voz (reconocimiento, respuestas habladas, comandos, síntomas, confirmaciones y descripciones de coches). Por defecto, español.
- Prueba rápida en inglés: cambia a English en Ajustes y dile al copiloto "it won't turn under braking".

### Novedades v1.1

- Fotos fotorrealistas de estudio para los 232 coches de AC y ACC, en el selector y en la ficha de cada coche, sustituyendo las miniaturas vectoriales.
- 490 imágenes WebP ligeras (miniatura + ficha, incluidas variantes Step/Stage) integradas en la app, sin conexión ni descargas. Pendientes conocidos: escala del muelle de centrado, comando de Road Sensitivity/filtro FFB, LEDs del aro y salida en vivo de pedales por validar en más hardware.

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


## 💬 Comentarios, ideas y fallos

¿Lo has probado? Cuéntame qué te parece en [**Issues**](../../issues/new/choose): qué cambios te gustaría ver, qué echas en falta, qué mejorarías o qué fallo has encontrado. Hay plantillas para ideas y para fallos, en español o en inglés, como prefieras. ¡Gracias!
