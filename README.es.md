[🇪🇸 Español](README.es.md) | [🇬🇧 English](README.en.md)

# Moza R3 Copilot

¡Hola! Soy Alberto 🙂 Hice esta app para el Moza R3 en Xbox, para poder ajustarlo a mi manera, con perfiles para cada coche y un copiloto por voz que entienda cómo se comporta el coche en pista. Así que me hice esta app y la comparto gratis por si a alguien más le sirve.

Todavía tiene cosas por pulir, pero me hace mucha ilusión compartirla. Si la probáis, me encantaría que me comentarais qué os parece: qué cambios os gustaría ver, qué echáis en falta y qué mejoraríais, en [**Issues**](https://github.com/rasaloba/moza-r3-copilot/issues), en español o en inglés. ¡Gracias por pasaros!

## ⬇️ Descargar la APK

Puedes descargar la versión actual (v1.3) lista para instalar en Android desde **[Releases](https://github.com/rasaloba/moza-r3-copilot/releases/latest)**. Es una APK de depuración, no de Play Store, así que Android te pedirá permitir la instalación desde el navegador. Úsala bajo tu responsabilidad y lee antes el aviso de seguridad de más abajo.

App Android **no oficial** para ajustar una base **MOZA R3** por Bluetooth LE y cargar perfiles realistas por coche de **Assetto Corsa** y **Assetto Corsa Competizione** (232 coches), con control manual y copiloto por voz en español o inglés.

> **No afiliada a MOZA Racing / Gudsen.** MOZA, Assetto Corsa y demás nombres son marcas de sus propietarios. Proyecto comunitario de interoperabilidad, sin garantía. La app oficial sigue siendo la referencia para calibración, firmware y operaciones delicadas.

## 📸 La app en imágenes

| Selector de coches | Detalle de un coche | Copiloto por voz |
|---|---|---|
| ![Selector de coches](docs/screenshots/coches.png) | ![Detalle Ferrari 488 GT3 Evo](docs/screenshots/detalle-coche.png) | ![Copiloto por voz](docs/screenshots/copiloto-voz.png) |

## Qué hace

- Conecta por BLE con la base y lee/escribe solo parámetros confirmados, verificando cada escritura por lectura de vuelta (la base no devuelve ack válido).
- Perfiles por coche: ángulo de giro, esfuerzo relativo comprimido a los 3,9 Nm del R3, damper/fricción/inercia/EQ y guía de ajustes dentro del juego.
- Fotos fotorrealistas de estudio para los 232 coches, en el selector y en la ficha de cada coche.
- Copiloto por voz natural: entiende síntomas («se me va al final de las curvas», «al frenar no me gira», «que no derrape tanto»), propone un cambio cada vez, recuerda qué no funcionó por coche y no lo repite.
- Modo llamada: escucha, responde por voz y vuelve a escuchar solo.
- Presets oficiales del R3 como referencia y biblioteca local sin cuenta.
- **Español / English**: selector de idioma en Ajustes que cambia en caliente toda la app y el sistema de voz.

## 🎙️ Probar el copiloto por voz

> **Di: «se me va al final de las curvas»**
> Si te ha entendido, debe diagnosticar sobreviraje a la salida y proponer un cambio pequeño (amortiguación +5 y fricción -5), esperando tu **«aplícalo»** antes de tocar nada. En inglés igual: «it won't turn under braking» → subviraje a la entrada, fricción -5 y amortiguación -5, esperando «apply it». Si pide repetir o habla de otra cosa, es fallo de reconocimiento de voz, no de la lógica de síntomas.

- **Emparejamiento Bluetooth:** **no** hace falta emparejar el R3 antes en Ajustes de Android. La app lo descubre dentro por Bluetooth LE, sin bonding: abre la app, deja que escanee y conecta con el Moza R3.
- Probada en el Moza R3 en Xbox; aún no probada en otras bases Moza, y los perfiles por coche están escalados para el R3. Úsala bajo tu responsabilidad.

## Seguridad FFB ⚠️

Es hardware de force feedback: úsala con el volante quieto, sin partida activa y manos fuera al aplicar cambios.

- Lista blanca estricta de comandos; nada de calibración, reset, firmware, torque unlock ni cambio de modo BLE/USB.
- Snapshot previo, diff en orden seguro, verificación por lectura, rollback y deshacer.
- Parámetros sin comando confirmado: solo lectura o no disponibles, nunca inventados.
- Si el volante se mueve o hace fuerza sin explicación: manos fuera y corta la alimentación.

## Estado

v1.3 probada en el Moza R3 en Xbox (aro ESX, pedales SR-P Lite + Performance Kit). 321 tests unitarios. Aún no probada en otras bases Moza; los perfiles por coche están escalados para el R3, úsala bajo tu responsabilidad.

### Novedades v1.3 — inglés completo

- Probé la v1.2 en inglés y quedaban muchos restos en español. Esta versión lo arregla en serio: auditoría completa de todo el texto visible, diccionarios de 1028 a 1536 claves, las 232 descripciones de coches en inglés y cinco revisiones hasta que la última salió limpia.

### Novedades v1.2 — English / Español

- Selector de idioma en Ajustes que cambia en caliente **toda la app y el sistema de voz**: interfaz, reconocimiento, respuestas habladas, comandos, síntomas, confirmaciones y descripciones de coches. Por defecto, español.
- Prueba rápida en inglés: cambia a English en Ajustes y dile al copiloto "it won't turn under braking". Si te ha entendido, debe responder con un diagnóstico de subviraje a la entrada y proponer un cambio pequeño (fricción -5 y amortiguación -5), pidiéndote decir «apply it» antes de tocar nada. Y en español igual: dile «se me va al final de las curvas» y debe diagnosticar sobreviraje a la salida y proponer amortiguación +5 y fricción -5, esperando tu «aplícalo». Si pide repetir o habla de otra cosa, es fallo de reconocimiento de voz, no de la lógica de síntomas.

### Novedades v1.1

- Fotos fotorrealistas de estudio para los 232 coches de AC y ACC, en el selector y en la ficha de cada coche.
- 490 imágenes WebP ligeras integradas en la app, sin conexión ni descargas.

Pendientes conocidos: escala del muelle de centrado, comando de Road Sensitivity/filtro FFB, LEDs del aro y salida en vivo de pedales por validar en más hardware.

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

¿La has probado? Cuéntame qué te parece en [**Issues**](https://github.com/rasaloba/moza-r3-copilot/issues/new/choose): qué cambios te gustaría ver, qué echas en falta, qué mejorarías o qué fallo has encontrado. Hay plantillas para ideas y para fallos, en español o en inglés, como prefieras. ¡Gracias!
