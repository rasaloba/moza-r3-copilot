package com.alberto.mozar3.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.UUID

/**
 * Gestor BLE único para la base Moza R3.
 *
 * Seguridad (hardware FFB):
 * - Solo se usa el canal confirmado FFE0/FFE1. FF10/FF11/FF12 no se toca.
 * - Conexión sin bonding: nunca se llama a createBond().
 * - Solo lectura por defecto: las peticiones de lectura se permiten, pero
 *   cualquier escritura de parámetros exige activar antes el flag de
 *   validación con [setWritesValidated]. Sin ese flag, [enqueueWriteCommand]
 *   se rechaza sin enviar nada.
 * - No se envía ningún handshake inventado al conectar.
 * - Cola GATT serializada: una sola operación en vuelo cada vez.
 * - Tras una reconexión nunca se reaplican escrituras pendientes: la cola
 *   se vacía y hay que releer el estado.
 *
 * Sin dependencias externas (ni coroutines ni AndroidX) para que compile
 * tal cual en el esqueleto Android; la UI se engancha por [Listener].
 */
class BleManager(
    context: Context,
    private val listener: Listener? = null,
    private val config: Config = Config(),
) {
    data class Config(
        /** Prefijo de nombre anunciado por la base, p. ej. "MOZA R3-…". */
        val namePrefix: String = "MOZA R3",
        val scanTimeoutMs: Long = 15_000,
        val connectTimeoutMs: Long = 10_000,
        val gattOpTimeoutMs: Long = 5_000,
        /** MTU a pedir tras descubrir servicios; si falla se continúa igual. */
        val requestedMtu: Int = 247,
        /** Tipo de escritura GATT por defecto (sin confirmar en la oficial). */
        val defaultWriteType: Int = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
        val autoReconnect: Boolean = true,
        val maxReconnectAttempts: Int = 5,
    )

    enum class State {
        IDLE, SCANNING, CONNECTING, DISCOVERING, ENABLING_NOTIFY, REQUESTING_MTU,
        READY, RECONNECTING, DISCONNECTING, ERROR,
    }

    data class FoundDevice(val device: BluetoothDevice, val name: String, val rssi: Int)

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onDeviceFound(found: FoundDevice) {}

        /**
         * Bytes crudos de TODA notificación RX recibida, con el UUID
         * de su característica (B6-5, para el log RX crudo). Solo se
         * habilita NOTIFY en FFE1, así que en la práctica todo llega
         * por FFE1; si otra característica notificara igualmente, se
         * entrega aquí para registrarla, y es el oyente quien decide
         * no pasarla al parser de protocolo si no es FFE1.
         */
        fun onNotification(bytes: ByteArray, characteristicUuid: UUID) {}
        fun onError(messageEs: String) {}
        /** Log de diagnóstico sin MAC completa. */
        fun onLog(message: String) {}
    }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
        val CHARACTERISTIC_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val DEFAULT_MTU = 23
        private const val MAX_CHUNK = 62 // indicio APK: no superar 62 B por envío
        private val RECONNECT_BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 10_000)
    }

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile var state: State = State.IDLE
        private set

    /** MTU concedido por la pila; 23 (defecto) hasta que se negocie otro. */
    @Volatile var negotiatedMtu: Int = DEFAULT_MTU
        private set

    /**
     * Flag de validación de escrituras. Falso por defecto: solo debe ponerse
     * a verdadero tras validar la lectura de ángulo en el R3 real.
     */
    @Volatile private var writesValidated: Boolean = false

    val isWriteEnabled: Boolean get() = writesValidated && state == State.READY

    /**
     * Permiso acotado de escritura: solo lo abre la prueba reversible FFB
     * de Diagnóstico tras confirmación explícita y con estado READY, y se
     * cierra al terminar (también si falla). No habilita la vía genérica:
     * [isWriteEnabled] no lo incluye.
     */
    @Volatile private var scopedWritePermit: Boolean = false

    fun beginScopedWritePermit(): Boolean {
        if (state != State.READY) return false
        scopedWritePermit = true
        log("Permiso acotado de escritura abierto (solo prueba FFB reversible).")
        return true
    }

    fun endScopedWritePermit() {
        if (scopedWritePermit) {
            scopedWritePermit = false
            log("Permiso acotado de escritura cerrado.")
        }
    }

    fun setWritesValidated(validated: Boolean) {
        writesValidated = validated
        log("Escrituras de parámetros ${if (validated) "HABILITADAS (validado)" else "deshabilitadas"}")
    }

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var targetDevice: BluetoothDevice? = null
    private var manualDisconnect = false
    private var reconnectAttempt = 0
    private var generation = 0 // invalida callbacks de conexiones viejas

    // ---- Cola GATT serializada: una operación en vuelo ----
    private class GattOp(
        val label: String,
        val timeoutMs: Long,
        val start: () -> Boolean,
        val onDone: (success: Boolean, detail: String) -> Unit,
    )

    private val queue = ArrayDeque<GattOp>()
    private var inFlight: GattOp? = null
    private var inFlightTimeout: Runnable? = null

    private fun enqueue(op: GattOp) {
        synchronized(lock) { queue.addLast(op) }
        pumpQueue()
    }

    private fun pumpQueue() {
        val op: GattOp
        synchronized(lock) {
            if (inFlight != null) return
            op = queue.pollFirst() ?: return
            inFlight = op
        }
        val timeout = Runnable { completeInFlight(false, "timeout en ${op.label}") }
        inFlightTimeout = timeout
        handler.postDelayed(timeout, op.timeoutMs)
        val started = try {
            op.start()
        } catch (e: SecurityException) {
            log("Sin permiso BLE en ${op.label}: ${e.message}")
            false
        }
        if (!started) completeInFlight(false, "no se pudo iniciar ${op.label}")
    }

    /** Completa la operación en vuelo (si coincide) y sigue con la cola. */
    private fun completeInFlight(success: Boolean, detail: String) {
        val op: GattOp
        synchronized(lock) {
            op = inFlight ?: return
            inFlight = null
        }
        inFlightTimeout?.let { handler.removeCallbacks(it) }
        inFlightTimeout = null
        if (!success) log("Operación fallida: ${op.label} ($detail)")
        op.onDone(success, detail)
        pumpQueue()
    }

    /** Falla y descarta todo lo pendiente; nada sobrevive a una desconexión. */
    private fun clearQueue(reason: String) {
        val pending: List<GattOp>
        synchronized(lock) {
            pending = queue.toList()
            queue.clear()
        }
        inFlightTimeout?.let { handler.removeCallbacks(it) }
        inFlightTimeout = null
        val current = synchronized(lock) { val c = inFlight; inFlight = null; c }
        current?.onDone(false, reason)
        pending.forEach { it.onDone(false, reason) }
    }

    // ---- Permisos / adaptador ----
    private fun hasPermission(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun adapter(): BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun checkReadyToScanOrConnect(): String? {
        val adapter = adapter() ?: return "Este móvil no tiene Bluetooth."
        if (!adapter.isEnabled) return "El Bluetooth está apagado. Actívalo para buscar tu Moza R3."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!hasPermission(Manifest.permission.BLUETOOTH_SCAN) ||
                !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
            ) return "Faltan permisos de Bluetooth para buscar y conectar tu Moza R3."
        }
        return null
    }

    // ---- Escaneo ----
    private val foundByAddress = LinkedHashMap<String, FoundDevice>()
    private var scanTimeout: Runnable? = null

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.device.name ?: result.scanRecord?.deviceName ?: return
            if (!name.startsWith(config.namePrefix, ignoreCase = true)) return
            val found = FoundDevice(result.device, name, result.rssi)
            val isNew = synchronized(lock) {
                val previous = foundByAddress.put(result.device.address, found)
                previous == null
            }
            if (isNew) log("Encontrado $name (RSSI ${result.rssi})")
            listener?.onDeviceFound(found)
        }

        override fun onScanFailed(errorCode: Int) {
            // Android limita ~5 arranques/30 s: no reintentar en bucle.
            setState(State.ERROR)
            listener?.onError("La búsqueda Bluetooth falló (código $errorCode). Espera unos segundos y reintenta.")
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        checkReadyToScanOrConnect()?.let {
            setState(State.ERROR); listener?.onError(it); return
        }
        stopScan()
        synchronized(lock) { foundByAddress.clear() }
        val scanner = adapter()?.bluetoothLeScanner ?: run {
            setState(State.ERROR); listener?.onError("Escáner Bluetooth no disponible."); return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()
        // Sin filtro de servicio: no está confirmado que el anuncio traiga FFE0;
        // se filtra en cliente por nombre "MOZA R3".
        scanner.startScan(null, settings, scanCallback)
        setState(State.SCANNING)
        val timeout = Runnable {
            stopScan()
            if (state == State.SCANNING) setState(State.IDLE)
            log("Escaneo terminado por timeout (${config.scanTimeoutMs} ms)")
        }
        scanTimeout = timeout
        handler.postDelayed(timeout, config.scanTimeoutMs)
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanTimeout?.let { handler.removeCallbacks(it) }
        scanTimeout = null
        try {
            adapter()?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (e: SecurityException) {
            log("Sin permiso para detener el escaneo: ${e.message}")
        }
        if (state == State.SCANNING) setState(State.IDLE)
    }

    fun foundDevices(): List<FoundDevice> = synchronized(lock) { foundByAddress.values.toList() }

    // ---- Conexión ----
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        checkReadyToScanOrConnect()?.let {
            setState(State.ERROR); listener?.onError(it); return
        }
        stopScan() // escanear y conectar a la vez degrada en muchos móviles
        manualDisconnect = false
        reconnectAttempt = 0
        targetDevice = device
        openGatt(device)
    }

    @SuppressLint("MissingPermission")
    private fun openGatt(device: BluetoothDevice) {
        closeGattQuietly()
        val gen = ++generation
        negotiatedMtu = DEFAULT_MTU
        characteristic = null
        setState(if (reconnectAttempt > 0) State.RECONNECTING else State.CONNECTING)
        log("Conectando (sin bonding) a ${device.name ?: config.namePrefix}…")
        val callback = GattCallback(gen)
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            @Suppress("DEPRECATION") device.connectGatt(appContext, false, callback)
        }
        if (gatt == null) {
            setState(State.ERROR)
            listener?.onError("No se pudo iniciar la conexión con el Moza R3.")
            return
        }
        handler.postDelayed({
            if (gen == generation && state in setOf(State.CONNECTING, State.RECONNECTING)) {
                log("Timeout de conexión (${config.connectTimeoutMs} ms)")
                handleUnexpectedDisconnect(gen, "timeout de conexión")
            }
        }, config.connectTimeoutMs)
    }

    fun disconnect() {
        manualDisconnect = true
        reconnectAttempt = 0
        clearQueue("desconexión manual")
        val current = gatt
        if (current == null) {
            setState(State.IDLE); return
        }
        setState(State.DISCONNECTING)
        try {
            @SuppressLint("MissingPermission") current.disconnect()
        } catch (e: SecurityException) {
            log("Sin permiso para desconectar: ${e.message}")
        }
        // Si el stack no avisa, cerrar igualmente para no fugar clientes GATT.
        val gen = generation
        handler.postDelayed({
            if (gen == generation && state == State.DISCONNECTING) {
                closeGattQuietly()
                setState(State.IDLE)
            }
        }, config.gattOpTimeoutMs)
    }

    @SuppressLint("MissingPermission")
    private fun closeGattQuietly() {
        try { gatt?.close() } catch (e: SecurityException) { log("close(): ${e.message}") }
        gatt = null
        characteristic = null
    }

    private fun handleUnexpectedDisconnect(gen: Int, reason: String) {
        if (gen != generation) return
        clearQueue("desconexión: $reason") // escrituras pendientes: se descartan, no se reaplican
        closeGattQuietly()
        val device = targetDevice
        if (!manualDisconnect && config.autoReconnect && device != null &&
            reconnectAttempt < config.maxReconnectAttempts
        ) {
            val delay = RECONNECT_BACKOFF_MS[minOf(reconnectAttempt, RECONNECT_BACKOFF_MS.lastIndex)]
            reconnectAttempt++
            setState(State.RECONNECTING)
            log("Desconexión inesperada ($reason). Reintento $reconnectAttempt/${config.maxReconnectAttempts} en $delay ms; sin reaplicar escrituras.")
            handler.postDelayed({
                if (!manualDisconnect && gen == generation) openGatt(device)
            }, delay)
        } else {
            setState(State.ERROR)
            listener?.onError(
                "Se perdió la conexión con el Moza R3 ($reason). " +
                    "Comprueba que la app oficial esté cerrada y que la base esté encendida y cerca."
            )
        }
    }

    // ---- Envío de tramas ----
    /**
     * Envía una petición de SOLO LECTURA (p. ej. leer ángulo). Permitida en
     * modo solo lectura. La respuesta llega por [Listener.onNotification].
     */
    fun enqueueReadCommand(frame: ByteArray, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        enqueueFrame(frame, isParameterWrite = false, onDone)
    }

    /**
     * Envía una ESCRITURA de parámetros. Rechazada sin enviar nada mientras
     * el flag de validación esté apagado (defecto).
     */
    fun enqueueWriteCommand(frame: ByteArray, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        if (!writesValidated && !scopedWritePermit) {
            log("Escritura RECHAZADA: flag de validación apagado (solo lectura).")
            onDone(false, "escrituras deshabilitadas hasta validar la lectura en el R3 real")
            return
        }
        enqueueFrame(frame, isParameterWrite = true, onDone)
    }

    private fun enqueueFrame(
        frame: ByteArray,
        isParameterWrite: Boolean,
        onDone: (Boolean, String) -> Unit,
    ) {
        if (state != State.READY || characteristic == null) {
            onDone(false, "no conectado (estado $state)")
            return
        }
        // Troceado secuencial por la misma cola, sin intercalar otros comandos.
        val chunkSize = minOf(negotiatedMtu - 3, MAX_CHUNK).coerceAtLeast(20)
        val chunks = frame.toList().chunked(chunkSize).map { part ->
            ByteArray(part.size) { part[it] }
        }.ifEmpty { listOf(ByteArray(0)) }
        var remaining = chunks.size
        var failed = false
        chunks.forEachIndexed { index, chunk ->
            enqueue(GattOp(
                label = "${if (isParameterWrite) "escritura" else "lectura"} trozo ${index + 1}/${chunks.size}",
                timeoutMs = config.gattOpTimeoutMs,
                start = {
                    val sent = writeChunk(chunk)
                    if (sent &&
                        config.defaultWriteType ==
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    ) {
                        // Sin ack GATT que esperar: la confirmación real es la
                        // respuesta NOTIFY, que espera la capa de comandos.
                        handler.post { completeInFlight(true, "enviado sin respuesta") }
                    }
                    sent
                },
                onDone = { success, detail ->
                    if (!success) failed = true
                    if (--remaining == 0) {
                        onDone(!failed, if (failed) detail else "trama enviada (${frame.size} B)")
                    }
                },
            ))
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeChunk(chunk: ByteArray): Boolean {
        val currentGatt = gatt ?: return false
        val ch = characteristic ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            currentGatt.writeCharacteristic(ch, chunk, config.defaultWriteType) ==
                BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION") run {
                ch.writeType = config.defaultWriteType
                ch.value = chunk
                currentGatt.writeCharacteristic(ch)
            }
        }
    }

    // ---- Callback GATT ----
    private inner class GattCallback(private val gen: Int) : BluetoothGattCallback() {
        private fun stale(): Boolean = gen != generation

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (stale()) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    log("Conectado (status $status). Descubriendo servicios…")
                    setState(State.DISCOVERING)
                    enqueue(GattOp(
                        label = "descubrir servicios",
                        timeoutMs = config.gattOpTimeoutMs,
                        start = { g.discoverServices() },
                        onDone = { success, detail ->
                            if (!success) handleUnexpectedDisconnect(gen, "descubrimiento: $detail")
                        },
                    ))
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (manualDisconnect) {
                        clearQueue("desconexión manual")
                        closeGattQuietly()
                        setState(State.IDLE)
                    } else {
                        // 8/133 típicos: cerrar y esperar antes de reintentar (backoff).
                        handleUnexpectedDisconnect(gen, "status $status")
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (stale()) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                completeInFlight(false, "status $status")
                return
            }
            val ch = g.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID)
            val props = ch?.properties ?: 0
            val ok = ch != null &&
                (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 &&
                ((props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
            if (!ok) {
                completeInFlight(false, "sin FFE0/FFE1 válido")
                manualDisconnect = true // no reintentar contra algo que no es un R3
                listener?.onError("Este dispositivo no parece un Moza R3 (sin canal FFE0/FFE1).")
                disconnect()
                return
            }
            characteristic = ch
            log("FFE0/FFE1 confirmado. Activando NOTIFY (CCCD)…")
            completeInFlight(true, "servicios descubiertos")
            enableNotify(g, ch)
        }

        @SuppressLint("MissingPermission")
        private fun enableNotify(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            setState(State.ENABLING_NOTIFY)
            enqueue(GattOp(
                label = "activar NOTIFY (CCCD)",
                timeoutMs = config.gattOpTimeoutMs,
                start = {
                    if (!g.setCharacteristicNotification(ch, true)) return@GattOp false
                    val cccd = ch.getDescriptor(CCCD_UUID) ?: return@GattOp false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                            BluetoothGatt.GATT_SUCCESS
                    } else {
                        @Suppress("DEPRECATION") run {
                            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            g.writeDescriptor(cccd)
                        }
                    }
                },
                onDone = { success, detail ->
                    if (success) requestMtuNonBlocking(g)
                    else handleUnexpectedDisconnect(gen, "NOTIFY: $detail")
                },
            ))
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (stale()) return
            completeInFlight(status == BluetoothGatt.GATT_SUCCESS, "descriptor status $status")
        }

        private fun requestMtuNonBlocking(g: BluetoothGatt) {
            setState(State.REQUESTING_MTU)
            enqueue(GattOp(
                label = "pedir MTU ${config.requestedMtu}",
                timeoutMs = config.gattOpTimeoutMs,
                start = {
                    @SuppressLint("MissingPermission") val started = g.requestMtu(config.requestedMtu)
                    if (!started) {
                        // Como la oficial: si el MTU falla, se continúa igual.
                        log("requestMtu devolvió false; se continúa con MTU $negotiatedMtu")
                        handler.post { completeInFlight(true, "MTU omitido, se continúa") }
                    }
                    true // la operación se completa en onMtuChanged o por el post anterior
                },
                onDone = { _, _ ->
                    // Éxito o fallo de MTU: listo igualmente (tramas cortas caben en 23).
                    reconnectAttempt = 0
                    setState(State.READY)
                    log("Listo (solo lectura${if (writesValidated) ", escrituras validadas" else ""}, MTU $negotiatedMtu). Sin handshake inventado.")
                },
            ))
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (stale()) return
            if (status == BluetoothGatt.GATT_SUCCESS) negotiatedMtu = mtu
            log("MTU: concedido $mtu (status $status); en uso $negotiatedMtu")
            completeInFlight(true, "MTU $negotiatedMtu")
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (stale()) return
            // Con WRITE_NO_RESPONSE este callback puede no llegar; en ese caso
            // la operación se completa por timeout corto de la cola. La
            // confirmación real del comando es su respuesta NOTIFY.
            if (config.defaultWriteType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) {
                completeInFlight(status == BluetoothGatt.GATT_SUCCESS, "write status $status")
            }
        }

        // Sin filtro por UUID: toda notificación RX se entrega al
        // oyente para el log crudo (B6-5). El oyente solo pasa al
        // transporte de protocolo las de FFE1. Aquí no se habilita
        // NOTIFY en ninguna característica nueva (FF10/FF11/FF12
        // siguen sin tocarse): esto solo registra lo que ya llegue.
        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            if (stale()) return
            @Suppress("DEPRECATION") val value = ch.value ?: return
            listener?.onNotification(value.copyOf(), ch.uuid)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (stale()) return
            listener?.onNotification(value.copyOf(), ch.uuid)
        }
    }

    private fun setState(newState: State) {
        if (state == newState) return
        state = newState
        listener?.onStateChanged(newState)
    }

    private fun log(message: String) {
        listener?.onLog(message)
    }
}
