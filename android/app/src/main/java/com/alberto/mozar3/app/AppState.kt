package com.alberto.mozar3.app

/**
 * Estado central de la app Moza R3, sin dependencias de UI ni de Android.
 *
 * Es la única fuente de verdad en memoria para:
 * - estado de conexión BLE (espejo de `BleManager.State`, sin importarlo
 *   para no acoplar este módulo a la capa Bluetooth),
 * - perfil activo (coche AC/ACC, preset oficial o preset propio),
 * - contexto de juego (para desambiguar la voz y aplicar la capa de gamma
 *   correcta: juego en ACC, curva Moza en AC),
 * - si las escrituras están validadas en esta sesión.
 *
 * Seguridad (hardware FFB):
 * - Solo lectura por defecto: [AppStateSnapshot.writesValidated] nace en
 *   `false`, no se persiste nunca y vuelve a `false` en cuanto la conexión
 *   deja de estar lista. Solo debe activarse tras validar la lectura de
 *   ángulo (y la escritura reversible) en el R3 real, y debe propagarse a
 *   `BleManager.setWritesValidated(...)` y a `SafeApply.Config.writesEnabled`.
 * - Este archivo no envía nada a ningún hardware: solo guarda estado y
 *   emite eventos para que otras capas actúen.
 * - No se guarda MAC, serie ni UUID: como mucho el nombre anunciado
 *   (p. ej. "MOZA R3"), recortado y sin identificadores.
 */

/** Estados de conexión; mismos nombres que `BleManager.State` a propósito. */
enum class ConnectionState {
    IDLE, SCANNING, CONNECTING, DISCOVERING, ENABLING_NOTIFY,
    REQUESTING_MTU, READY, RECONNECTING, DISCONNECTING, ERROR;

    /** Conectado y con notificaciones activas: se puede leer. */
    val isReady: Boolean get() = this == READY

    /** Hay un intento de conexión/escaneo en curso. */
    val isBusy: Boolean
        get() = this == SCANNING || this == CONNECTING || this == DISCOVERING ||
            this == ENABLING_NOTIFY || this == REQUESTING_MTU ||
            this == RECONNECTING || this == DISCONNECTING

    val displayNameEs: String
        get() = when (this) {
            IDLE -> "Sin conectar"
            SCANNING -> "Buscando tu Moza R3…"
            CONNECTING -> "Conectando…"
            DISCOVERING -> "Leyendo servicios…"
            ENABLING_NOTIFY -> "Activando notificaciones…"
            REQUESTING_MTU -> "Negociando tamaño de trama…"
            READY -> "Conectado"
            RECONNECTING -> "Reconectando…"
            DISCONNECTING -> "Desconectando…"
            ERROR -> "Error de conexión"
        }

    /** English twin of [displayNameEs] for English mode (v1.2). */
    val displayNameEn: String
        get() = when (this) {
            IDLE -> "Not connected"
            SCANNING -> "Searching for your Moza R3…"
            CONNECTING -> "Connecting…"
            DISCOVERING -> "Reading services…"
            ENABLING_NOTIFY -> "Enabling notifications…"
            REQUESTING_MTU -> "Negotiating frame size…"
            READY -> "Connected"
            RECONNECTING -> "Reconnecting…"
            DISCONNECTING -> "Disconnecting…"
            ERROR -> "Connection error"
        }
}

/** Juego en el que está Alberto; UNKNOWN hasta que lo diga o cargue un perfil. */
enum class GameContext(val displayNameEs: String) {
    UNKNOWN("Sin juego fijado"),
    ASSETTO_CORSA("Assetto Corsa"),
    ASSETTO_CORSA_COMPETIZIONE("Assetto Corsa Competizione");

    val displayNameEn: String
        get() = when (this) {
            UNKNOWN -> "No game set"
            ASSETTO_CORSA -> "Assetto Corsa"
            ASSETTO_CORSA_COMPETIZIONE -> "Assetto Corsa Competizione"
        }
}

/** De dónde viene el perfil activo. */
enum class ProfileSource { CAR_PROFILE, OFFICIAL_PRESET, CUSTOM_PRESET }

/**
 * Perfil activo en la app. Solo identidad y juego: los valores viven en
 * `data/CarProfiles.kt` / `data/PresetStore.kt`, no aquí.
 */
data class ActiveProfile(
    val profileId: String,
    val displayNameEs: String,
    val game: GameContext = GameContext.UNKNOWN,
    val source: ProfileSource = ProfileSource.CAR_PROFILE,
) {
    init {
        require(profileId.isNotBlank()) { "profileId no puede estar vacío" }
        require(displayNameEs.isNotBlank()) { "displayNameEs no puede estar vacío" }
    }
}

/** Foto inmutable del estado; la UI y la voz leen esto, nunca campos sueltos. */
data class AppStateSnapshot(
    val connection: ConnectionState = ConnectionState.IDLE,
    /** Nombre anunciado del dispositivo, sin MAC/serie. Null si no hay. */
    val deviceName: String? = null,
    /** Escrituras validadas en esta sesión y conexión. Nunca persistir. */
    val writesValidated: Boolean = false,
    val activeProfile: ActiveProfile? = null,
    val gameContext: GameContext = GameContext.UNKNOWN,
    /** Último error accionable en español, o null. */
    val lastErrorEs: String? = null,
    val updatedAtMillis: Long = 0L,
) {
    /** Se puede leer del R3 (diagnóstico, parámetros, pedales en vivo). */
    val canRead: Boolean get() = connection.isReady

    /** Se puede escribir: conectado Y validado. En caso contrario, solo lectura. */
    val canWrite: Boolean get() = connection.isReady && writesValidated

    val isReadOnly: Boolean get() = !canWrite

    /** Texto corto de estado para cabeceras, p. ej. "Conectado · Solo lectura". */
    val statusLineEs: String
        get() = connection.displayNameEs +
            if (connection.isReady) {
                if (writesValidated) " · Escritura validada" else " · Solo lectura"
            } else {
                ""
            }

    /** English twin of [statusLineEs] for English mode (v1.2). */
    val statusLineEn: String
        get() = connection.displayNameEn +
            if (connection.isReady) {
                if (writesValidated) " · Writes validated" else " · Read-only"
            } else {
                ""
            }
}

/** Eventos que modifican el estado. Todo cambio pasa por [AppStateStore.dispatch]. */
sealed interface AppEvent {
    data class ConnectionChanged(val connection: ConnectionState) : AppEvent

    /** Nombre anunciado al identificar la base; null para olvidarlo. */
    data class DeviceIdentified(val deviceName: String?) : AppEvent

    /**
     * Marca/desmarca escrituras validadas. Activarlo sin conexión lista
     * no surte efecto (se ignora): la validación es por sesión conectada.
     */
    data class WritesValidationChanged(val validated: Boolean) : AppEvent

    /** Selecciona perfil; si trae juego conocido, fija también el contexto. */
    data class ProfileSelected(val profile: ActiveProfile) : AppEvent

    data object ProfileCleared : AppEvent

    data class GameContextChanged(val game: GameContext) : AppEvent

    data class ErrorReported(val messageEs: String) : AppEvent

    data object ErrorCleared : AppEvent

    /** Vuelve al estado inicial (sin conexión, solo lectura, sin perfil). */
    data object Reset : AppEvent
}

/**
 * Contenedor del estado con notificación a oyentes.
 *
 * - Seguro entre hilos: los callbacks BLE y la UI pueden despachar a la vez.
 * - Los oyentes se llaman fuera del cerrojo, con la foto ya actualizada, y
 *   solo si el estado cambió de verdad (sin ruido para la UI).
 * - Sin dependencias: ni Compose, ni Android, ni coroutines. Quien integre
 *   puede envolverlo en StateFlow si quiere, sin tocar este archivo.
 */
class AppStateStore(
    initial: AppStateSnapshot = AppStateSnapshot(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    fun interface Listener {
        fun onStateChanged(previous: AppStateSnapshot, current: AppStateSnapshot, event: AppEvent)
    }

    private val lock = Any()
    private val listeners = LinkedHashSet<Listener>()

    @Volatile
    var snapshot: AppStateSnapshot = sanitize(initial)
        private set

    /** Suscribe un oyente; devuelve la función para desuscribirse. */
    fun subscribe(listener: Listener): () -> Unit {
        synchronized(lock) { listeners.add(listener) }
        return { synchronized(lock) { listeners.remove(listener) } }
    }

    /** Aplica un evento y devuelve la foto resultante. */
    fun dispatch(event: AppEvent): AppStateSnapshot {
        val previous: AppStateSnapshot
        val current: AppStateSnapshot
        val toNotify: List<Listener>
        synchronized(lock) {
            previous = snapshot
            current = sanitize(reduce(previous, event))
                .copy(updatedAtMillis = clockMillis())
            if (current.copy(updatedAtMillis = previous.updatedAtMillis) == previous) {
                return previous // sin cambio real: no notificar
            }
            snapshot = current
            toNotify = listeners.toList()
        }
        toNotify.forEach { it.onStateChanged(previous, current, event) }
        return current
    }

    // Atajos legibles para las capas BLE/UI/voz; todos pasan por dispatch().

    fun onConnectionChanged(connection: ConnectionState) =
        dispatch(AppEvent.ConnectionChanged(connection))

    fun onDeviceIdentified(deviceName: String?) =
        dispatch(AppEvent.DeviceIdentified(deviceName))

    fun setWritesValidated(validated: Boolean) =
        dispatch(AppEvent.WritesValidationChanged(validated))

    fun selectProfile(profile: ActiveProfile) =
        dispatch(AppEvent.ProfileSelected(profile))

    fun clearProfile() = dispatch(AppEvent.ProfileCleared)

    fun setGameContext(game: GameContext) =
        dispatch(AppEvent.GameContextChanged(game))

    fun reportError(messageEs: String) = dispatch(AppEvent.ErrorReported(messageEs))

    fun clearError() = dispatch(AppEvent.ErrorCleared)

    fun reset() = dispatch(AppEvent.Reset)

    private fun reduce(state: AppStateSnapshot, event: AppEvent): AppStateSnapshot =
        when (event) {
            is AppEvent.ConnectionChanged -> state.copy(
                connection = event.connection,
                // Al salir de READY se pierde la validación de escritura y,
                // si se vuelve a reposo/error, también el nombre del aparato.
                writesValidated = state.writesValidated && event.connection.isReady,
                deviceName = if (event.connection == ConnectionState.IDLE ||
                    event.connection == ConnectionState.ERROR
                ) {
                    null
                } else {
                    state.deviceName
                },
                // Reconectar bien limpia el error anterior.
                lastErrorEs = if (event.connection.isReady) null else state.lastErrorEs,
            )

            is AppEvent.DeviceIdentified ->
                state.copy(deviceName = event.deviceName)

            is AppEvent.WritesValidationChanged -> state.copy(
                // Nunca validar escrituras sin conexión lista.
                writesValidated = event.validated && state.connection.isReady,
            )

            is AppEvent.ProfileSelected -> state.copy(
                activeProfile = event.profile,
                gameContext = if (event.profile.game != GameContext.UNKNOWN) {
                    event.profile.game
                } else {
                    state.gameContext
                },
            )

            AppEvent.ProfileCleared -> state.copy(activeProfile = null)

            is AppEvent.GameContextChanged -> state.copy(gameContext = event.game)

            is AppEvent.ErrorReported -> state.copy(lastErrorEs = event.messageEs)

            AppEvent.ErrorCleared -> state.copy(lastErrorEs = null)

            AppEvent.Reset -> AppStateSnapshot()
        }

    /** Invariantes que ninguna foto puede violar, venga de donde venga. */
    private fun sanitize(state: AppStateSnapshot): AppStateSnapshot = state.copy(
        writesValidated = state.writesValidated && state.connection.isReady,
        deviceName = state.deviceName
            ?.trim()
            ?.take(MAX_DEVICE_NAME_CHARS)
            ?.takeIf { it.isNotEmpty() },
        lastErrorEs = state.lastErrorEs?.trim()?.takeIf { it.isNotEmpty() },
    )

    private companion object {
        const val MAX_DEVICE_NAME_CHARS = 40
    }
}
