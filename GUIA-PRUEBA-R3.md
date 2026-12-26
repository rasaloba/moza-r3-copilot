# Guía de primera prueba con tu Moza R3

Alberto, esta guía es para la **primera lectura real** con la app propia. Objetivo único: comprobar que la app puede **leer el ángulo** de tu R3 y si ese valor es giro total o grados por lado.

**Regla de oro:** leer antes que escribir. En esta sesión no se cambia ningún ajuste.

## Antes de empezar

Ten a mano el móvil con la app instalada. Si aún no la has instalado, sigue primero la sección «Instalar la APK» del [README](README.md).

### Prepara el volante

- [ ] Base bien fijada, aro ESX encajado y pedales conectados.
- [ ] Base en **modo Xbox**, sin tocar S1+S2.
- [ ] Xbox sin partida con force feedback activo. Mejor en el dashboard o con el juego cerrado.
- [ ] Volante centrado de forma natural, quieto, y manos fuera durante la lectura.
- [ ] Pies fuera de los pedales: en Xbox actúan como LT/RT y pueden mover menús.
- [ ] Acceso fácil a cortar la alimentación de la base, por si acaso.

### Anota el estado inicial con la app oficial

1. Abre la **app oficial de Moza** y conecta con tu R3.
2. Anota en privado, solo para ti:
   - Preset activo.
   - **Ángulo** que muestra.
   - **FFB / fuerza** y **par máximo**, si se ven.
3. No cambies nada y no actualices firmware.
4. **Cierra la app oficial por completo** (también de recientes). Solo una app debe estar conectada al R3.
5. Asegúrate de que ningún otro móvil, tablet o PC está conectado al volante, y de que nRF Connect está cerrado.

No sigas si no sabes el ángulo que muestra la app oficial: sin ese dato no podremos interpretar la lectura.

## Permisos al conectar

Al pulsar conectar, Android pedirá permiso de **Dispositivos cercanos / Bluetooth**. Concédelo: sin él la app no puede buscar ni conectar con el R3.

- En **Android 12 o superior** no debería pedir ubicación.
- En **Android 11 o anterior** puede pedir **Ubicación**, porque el sistema lo exigía para buscar Bluetooth LE.
- El **micrófono** solo se pide si activas la voz; para esta prueba no hace falta.

## Primera lectura de ángulo, paso a paso

1. Abre **Moza R3 de Alberto**.
2. En **Inicio**, pulsa **Conectar** (o el botón de buscar/conectar que veas).
3. Concede el permiso Bluetooth si Android lo pide.
4. En la lista, elige tu dispositivo **`MOZA R3-…`**. No compartas el nombre completo si lleva un identificador: para reportar basta decir «mi R3».
5. Espera a que la app diga que está conectado y en **solo lectura**.
6. Ve a **Diagnóstico**.
7. Comprueba otra vez: volante quieto, manos fuera, pies fuera de los pedales, sin partida activa.
8. Pulsa **Leer ángulo** una sola vez.
9. Espera unos segundos sin pulsar nada más y sin mover el volante.
10. Anota exactamente lo que responda la app:
    - Valor leído, si lo hay.
    - Mensaje de error completo, si falla.
    - Si no responde nada, cuánto esperaste.

«Leer ángulo» es **solo lectura**: pide el ángulo actual y no cambia ningún ajuste.

## Cómo interpretamos el resultado

Compara el valor leído con el ángulo anotado de la app oficial:

| Resultado | Significado probable | Qué hacemos |
|---|---|---|
| Valor igual al de la app oficial | El valor en cable es **giro total** | Buena noticia: lectura validada, siguiente paso lecturas secundarias |
| Valor igual a la mitad | El valor es **grados por lado** | También válido: la app convertirá al enviar |
| Otro valor | Algo no cuadra | No escribir nada; me pasas el dato y lo revisamos |
| Sin respuesta o error | Handshake, tipo de escritura o conexión por revisar | Paramos; no improvisar comandos |

Ejemplos: si la oficial muestra 900° y leemos 900, es giro total; si leemos 450, es por lado. Si la oficial muestra 450° y leemos 450, es giro total; si leemos 225, es por lado.

## Si no responde

Haz solo esto, en orden, y para:

1. Comprueba que la app oficial y nRF Connect están cerrados.
2. Desconecta en la app, vuelve a conectar una vez y pulsa **Leer ángulo** una vez más.
3. Si sigue sin responder, **para la sesión** y repórtame el resultado tal cual.

No pruebes otros botones de ajuste, no apliques presets y no intentes comandos por tu cuenta. Si la lectura directa no funciona, el siguiente paso lo decidimos juntos, por ejemplo capturar el tráfico de la app oficial en tu propio móvil.

## Criterios de parada inmediata

Para la prueba, manos fuera y desconecta si pasa cualquiera de estas cosas:

- El volante se mueve, vibra, da un tirón o hace fuerza sin explicación.
- La app se desconecta repetidamente.
- El valor leído es imposible o no se parece ni al total ni a la mitad del de la oficial.
- El centro del volante queda desplazado o el force feedback se comporta raro después.
- Te surge cualquier duda sobre el estado en el que ha quedado la base.

Ante la duda, cerrar sin tocar nada más. La lectura no cambia ajustes, así que parar es siempre seguro.

## Qué no tocar en esta sesión

- **S1+S2**: cambia de modo Xbox/PC y reinicia la base.
- Calibración de base, volante o pedales, y recentrado.
- Reset, actualización de firmware o torque unlock.
- Aplicar presets o perfiles de coche.
- Cambiar ángulo, FFB, par o cualquier slider «para probar».
- Conectar a la vez app oficial, nRF Connect y esta app.
- Compartir capturas o logs con dirección Bluetooth, serie o cuenta.

Todo eso, si hace falta, será en otra sesión y con decisión expresa.

## Al terminar

1. Desconecta desde la app.
2. Abre la app oficial y confirma que el ángulo y el preset siguen igual que al principio.
3. Repórtame el resultado con la plantilla siguiente.

## Cómo reportar el resultado sin datos sensibles

Copia esta plantilla y rellénala. **No incluyas dirección Bluetooth (MAC), número de serie, UUID, nombre completo del dispositivo ni capturas donde se vean.** Si haces una captura, tapa esos datos antes de enviarla.

```text
Primera lectura R3
Fecha y hora:
Ángulo en app oficial:
Preset en app oficial:
FFB / par en app oficial (si se veían):
¿Conectó la app propia? sí/no
Valor leído en Diagnóstico:
Mensaje de error (si hubo):
¿El volante se movió o vibró? no / sí (describe):
¿Al volver a la app oficial todo seguía igual? sí/no
Observaciones:
```

Con eso sabré si la lectura está validada y cuál es el siguiente paso seguro: lecturas secundarias de solo lectura y, solo después, una primera escritura pequeña y reversible contigo presente.
