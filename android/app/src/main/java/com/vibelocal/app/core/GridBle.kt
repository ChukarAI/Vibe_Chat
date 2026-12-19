package com.vibelocal.app.core

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.TreeMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Vibe Grid BLE transport: text / command / wake between paired devices.
 *
 * Identity model (deliberate):
 * - Advertising carries ONLY the Vibe Grid service UUID. The phone's
 *   Bluetooth name is never included (`includeDeviceName(false)`) and is
 *   never changed; the in-app display name travels separately as scan
 *   response service data (truncated to fit, see [startAdvertising]).
 * - Connections are on demand only: [sendText] connects, transfers, and
 *   disconnects. Nothing stays connected for battery reasons.
 * - Pairing is an allowlist: a device must be [markPaired] locally before
 *   this device will send to it, and the GATT server disconnects any
 *   connecting device that is not paired locally. Both sides must pair
 *   each other first (confirmation code via [pairingCodeFor]).
 * - Payload policy: at most [GridBle.MAX_BLE_BYTES] (~1 MiB) per message
 *   over BLE. Anything larger belongs on Wi-Fi.
 *
 * Wire format on both characteristics: frames of
 * `[seq:2 bytes BE][total:2 bytes BE][payload]`, reassembled by seq.
 */
object GridBle {
    /** Stable Vibe Grid BLE service UUID. Never change: peers filter on it. */
    const val SERVICE_UUID: String = "e53e0e50-00c4-455d-a994-17f42ccd13af"

    /** Hard payload cap for one BLE message (~1 MiB). Larger goes over Wi-Fi. */
    const val MAX_BLE_BYTES: Int = 1_048_576

    internal val serviceUuid: UUID = UUID.fromString(SERVICE_UUID)
    internal val commandUuid: UUID = UUID.fromString("14581116-3097-4083-97fd-0ff56dff71aa")
    internal val resultUuid: UUID = UUID.fromString("3ffa5818-9de1-4850-9823-37e841a2f6d1")
    internal val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

/** One Vibe Grid device seen in a scan. [displayName] is the in-app name, if it fit. */
data class GridBleDevice(
    val address: String,
    val rssi: Int,
    val displayName: String?,
    /** Short stable Vibe device id from service data; null on old peers. */
    val deviceId: String? = null,
)

class GridBleTransport(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Handler for a complete incoming message: (senderAddress, text) ->
     * result text to notify back. Called on a Bluetooth binder thread, so
     * it must be thread-safe and quick; post heavy work elsewhere. When
     * null, incoming text is answered with an explicit "ERROR: ..."
     * reply — never "OK", so a sender cannot mistake an unhandled
     * message for a delivered one.
     */
    @Volatile
    var onIncomingText: ((address: String, text: String) -> String)? = null

    /** Last asynchronous failure (advertise/scan start), for UI diagnostics. */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * Asynchronous failure listener: invoked (on a Bluetooth binder
     * thread) when scanning or advertising fails after the start call
     * already reported success (onScanFailed / onStartFailure), so the
     * UI can flip its scanning/advertising state off and show the
     * error instead of spinning forever. The failed activity has
     * already been torn down when this fires.
     */
    @Volatile
    var onAsyncError: ((String) -> Unit)? = null

    // ---- permissions ----------------------------------------------------

    /**
     * Runtime permissions the UI must request. API 31+:
     * BLUETOOTH_SCAN/CONNECT/ADVERTISE. API <= 30: legacy
     * BLUETOOTH/BLUETOOTH_ADMIN (install-time) plus fine location, which
     * scanning required before Android 12.
     */
    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }

    fun hasPermissions(): Boolean = requiredPermissions().all { hasPermission(it) }

    /** True when scanning may start (scan permission set only). */
    fun hasScanPermissions(): Boolean = scanPermissions().all { hasPermission(it) }

    /** True when advertising may start (advertise permission set only). */
    fun hasAdvertisePermissions(): Boolean =
        advertisePermissions().all { hasPermission(it) }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) ==
            PackageManager.PERMISSION_GRANTED

    /** Null when [needed] are all granted, else a failure naming the missing ones. */
    private fun missingPermissionFailure(needed: List<String>): Result<Unit>? {
        val missing = needed.filter { !hasPermission(it) }
        return if (missing.isEmpty()) null
        else Result.failure(
            SecurityException("Missing Bluetooth permission(s): ${missing.joinToString()}")
        )
    }

    /**
     * Runtime permissions scanning needs — and only those. API 31+:
     * BLUETOOTH_SCAN. API <= 30: fine location (legacy BLUETOOTH is
     * install-time). Connecting to a found device is a separate
     * action with its own permission, checked in [sendText].
     */
    fun scanPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private fun connectPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            emptyList() // legacy BLUETOOTH is install-time
        }

    /**
     * Runtime permissions advertising needs — and only those.
     * API 31+: BLUETOOTH_ADVERTISE plus BLUETOOTH_CONNECT (the GATT
     * server opened alongside advertising requires it). API <= 30:
     * none (legacy BLUETOOTH_ADMIN is install-time).
     */
    fun advertisePermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT, // openGattServer needs it
            )
        } else {
            emptyList()
        }

    // ---- adapter ----------------------------------------------------------

    private fun adapter(): BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    /** Failure describing why BLE cannot run right now, or null if ready. */
    private fun adapterFailure(): Result<Unit>? {
        val adapter = adapter()
            ?: return Result.failure(
                IllegalStateException("Bluetooth is not supported on this device")
            )
        if (!adapter.isEnabled) {
            return Result.failure(IllegalStateException("Bluetooth is turned off"))
        }
        return null
    }

    // ---- pairing ----------------------------------------------------------

    /** Own stable device id, generated once and persisted in "grid_ble" prefs. */
    private fun ownDeviceId(): String {
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    /** Short stable id advertised in service data (6 hex chars). */
    fun ownShortId(): String = shortIdOf(ownDeviceId())

    private fun shortIdOf(id: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .take(3).joinToString("") { "%02x".format(java.util.Locale.US, it) }

    /**
     * 6-digit confirmation code shown on BOTH devices: the advertiser
     * shows [ownPairingCode], the scanner derives the same code from the
     * advertised short id via [pairingCodeForDevice]. Same input, same
     * code — the user compares identical codes (spec).
     */
    fun ownPairingCode(): String = pairingCodeForDevice(ownShortId())

    fun pairingCodeForDevice(shortId: String): String {
        val material = "vibe-grid-pair|" + shortId.lowercase()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        val value = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        val code = (value.toLong() and 0xFFFF_FFFFL) % 1_000_000L
        return code.toString().padStart(6, '0')
    }

    /** Fallback for peers that advertise no short id. */
    fun pairingCodeFor(address: String): String =
        pairingCodeForDevice(address.replace(":", "").lowercase().takeLast(6))

    fun isPaired(address: String): Boolean =
        prefs.getBoolean(KEY_PAIRED_PREFIX + address.uppercase(), false)

    /** All locally paired addresses, restored from prefs after process death. */
    fun listPaired(): Set<String> =
        prefs.all.entries
            .filter { it.key.startsWith(KEY_PAIRED_PREFIX) && it.value == true }
            .map { it.key.removePrefix(KEY_PAIRED_PREFIX) }
            .toSet()

    /**
     * Marks [address] as paired and generates+persist a per-device key for
     * it (kept in "grid_ble" prefs). The key is stored for a future
     * authenticated handshake; today's enforcement is the paired-address
     * allowlist on both the client and the GATT server.
     */
    fun markPaired(address: String) {
        val normalized = address.uppercase()
        val editor = prefs.edit().putBoolean(KEY_PAIRED_PREFIX + normalized, true)
        if (prefs.getString(KEY_DEVICE_KEY_PREFIX + normalized, null) == null) {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            editor.putString(
                KEY_DEVICE_KEY_PREFIX + normalized,
                Base64.encodeToString(key, Base64.NO_WRAP),
            )
        }
        editor.apply()
    }

    // ---- framing ------------------------------------------------------------

    /** Reassembles `[seq][total][payload]` frames; throws on malformed input. */
    private class FrameAssembler {
        private var total: Int = -1
        private val chunks = TreeMap<Int, ByteArray>()
        private var receivedBytes: Int = 0

        /** Returns the complete message once every frame arrived, else null. */
        fun add(frame: ByteArray): ByteArray? {
            require(frame.size >= HEADER_BYTES) { "BLE frame too short (${frame.size} bytes)" }
            val seq = ((frame[0].toInt() and 0xFF) shl 8) or (frame[1].toInt() and 0xFF)
            val frameTotal = ((frame[2].toInt() and 0xFF) shl 8) or (frame[3].toInt() and 0xFF)
            require(frameTotal in 1..MAX_FRAMES) { "BLE frame total out of range: $frameTotal" }
            require(seq < frameTotal) { "BLE frame seq $seq >= total $frameTotal" }
            if (total == -1) total = frameTotal
            require(frameTotal == total) { "BLE frame total changed mid-message" }
            val payload = frame.copyOfRange(HEADER_BYTES, frame.size)
            // A duplicate seq is a protocol violation (writes are
            // acknowledged, nothing retransmits): reject the whole
            // message instead of silently overwriting the chunk and
            // corrupting the receivedBytes accounting.
            require(seq !in chunks) { "BLE duplicate frame seq $seq" }
            require(receivedBytes + payload.size <= GridBle.MAX_BLE_BYTES) {
                "BLE message exceeds ${GridBle.MAX_BLE_BYTES} bytes"
            }
            chunks[seq] = payload
            receivedBytes += payload.size
            if (chunks.size < total) return null
            val out = ByteArray(receivedBytes)
            var offset = 0
            for (chunk in chunks.values) {
                chunk.copyInto(out, offset)
                offset += chunk.size
            }
            return out
        }
    }

    private fun frameMessage(data: ByteArray, payloadPerFrame: Int): List<ByteArray> {
        require(payloadPerFrame > 0) { "BLE payload per frame must be positive" }
        val total = maxOf(1, (data.size + payloadPerFrame - 1) / payloadPerFrame)
        require(total <= MAX_FRAMES) {
            "Message needs $total BLE frames at this MTU (max $MAX_FRAMES); " +
                "a larger MTU is required"
        }
        return (0 until total).map { seq ->
            val start = seq * payloadPerFrame
            val end = minOf(start + payloadPerFrame, data.size)
            val frame = ByteArray(HEADER_BYTES + (end - start))
            frame[0] = (seq shr 8).toByte()
            frame[1] = seq.toByte()
            frame[2] = (total shr 8).toByte()
            frame[3] = total.toByte()
            data.copyInto(frame, HEADER_BYTES, start, end)
            frame
        }
    }

    // ---- advertising + GATT server -----------------------------------------

    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private var advertiseGeneration: Int = 0

    /** Per-connected-device server state, keyed by address. */
    private val serverAssemblers = ConcurrentHashMap<String, FrameAssembler>()
    private val serverMtus = ConcurrentHashMap<String, Int>()
    private val notifyEnabled = ConcurrentHashMap.newKeySet<String>()
    private val lastResults = ConcurrentHashMap<String, ByteArray>()

    /** Result frames still being notified to a device, keyed by address. */
    private class PendingResult(
        val device: BluetoothDevice,
        val address: String,
        val frames: List<ByteArray>,
    ) {
        var index: Int = 0
    }

    /**
     * Per-device queue of results awaiting notification. A second
     * result for a device whose first is still notifying is queued
     * behind it (bounded), never swapped in mid-stream — swapping
     * used to skip the new result's frame 0 (the in-flight
     * onNotificationSent advanced the new pending past it) and
     * interleave two messages' frames. Guarded by [pendingLock];
     * notifications themselves are sent outside the lock.
     */
    private val pendingResults =
        ConcurrentHashMap<String, java.util.ArrayDeque<PendingResult>>()
    private val pendingLock = Any()

    /**
     * Starts connectable advertising of the Vibe Grid service UUID plus a
     * GATT server (command write + result notify/read). The advertisement
     * contains the service UUID only — never the phone Bluetooth name.
     * [displayName] rides in the scan response as service data when it
     * fits (a 128-bit UUID leaves ~12 bytes, so long names are truncated
     * on a character boundary; an empty name is omitted).
     *
     * Success means advertising was requested; the platform confirms
     * asynchronously, and a later failure lands in [lastError].
     */
    @SuppressLint("MissingPermission")
    fun startAdvertising(displayName: String): Result<Unit> {
        missingPermissionFailure(advertisePermissions())?.let { return it }
        adapterFailure()?.let { return it }
        val adapter = adapter()!!
        if (!adapter.isMultipleAdvertisementSupported) {
            return Result.failure(
                IllegalStateException("BLE advertising is not supported on this device")
            )
        }
        val leAdvertiser = adapter.bluetoothLeAdvertiser
            ?: return Result.failure(
                IllegalStateException("BLE advertising is not supported on this device")
            )
        stopAdvertising()
        val generation = ++advertiseGeneration

        val manager = appContext.getSystemService(BluetoothManager::class.java)
            ?: return Result.failure(
                IllegalStateException("Bluetooth is not supported on this device")
            )
        val server = try {
            manager.openGattServer(appContext, gattServerCallback)
        } catch (e: SecurityException) {
            return Result.failure(e)
        } ?: return Result.failure(IllegalStateException("Could not open GATT server"))

        val service = BluetoothGattService(
            GridBle.serviceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val command = BluetoothGattCharacteristic(
            GridBle.commandUuid,
            BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        val result = BluetoothGattCharacteristic(
            GridBle.resultUuid,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        result.addDescriptor(
            BluetoothGattDescriptor(
                GridBle.cccdUuid,
                BluetoothGattDescriptor.PERMISSION_READ or
                    BluetoothGattDescriptor.PERMISSION_WRITE,
            )
        )
        service.addCharacteristic(command)
        service.addCharacteristic(result)
        if (!server.addService(service)) {
            server.close()
            return Result.failure(IllegalStateException("Could not register GATT service"))
        }
        gattServer = server
        advertiser = leAdvertiser

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(GridBle.serviceUuid))
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .apply {
                addServiceData(
                    ParcelUuid(GridBle.serviceUuid),
                    serviceDataBytes(displayName),
                )
            }
            .build()
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                if (generation == advertiseGeneration) lastError = null
            }

            override fun onStartFailure(errorCode: Int) {
                val message = "BLE advertising failed (error $errorCode)"
                Log.w(TAG, message)
                if (generation == advertiseGeneration) {
                    lastError = message
                    // Not advertising after all: close the GATT
                    // server too, so nothing accepts connections
                    // while the UI shows advertising off.
                    stopAdvertising()
                    onAsyncError?.invoke(message)
                }
            }
        }
        advertiseCallback = callback
        return try {
            leAdvertiser.startAdvertising(settings, data, scanResponse, callback)
            Result.success(Unit)
        } catch (e: SecurityException) {
            stopAdvertising()
            Result.failure(e)
        } catch (e: IllegalStateException) {
            stopAdvertising()
            Result.failure(e)
        }
    }

    /** Service data: "<shortId>|<name>" truncated to fit beside the UUID. */
    private fun serviceDataBytes(displayName: String): ByteArray {
        val prefix = ownShortId() + "|"
        var name = displayName.trim()
        while (name.isNotEmpty() &&
            (prefix + name).toByteArray(Charsets.UTF_8).size > MAX_SERVICE_DATA_BYTES
        ) {
            name = name.dropLast(1)
        }
        return (prefix + name).toByteArray(Charsets.UTF_8)
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising() {
        advertiseGeneration++
        val callback = advertiseCallback
        if (callback != null) {
            try {
                advertiser?.stopAdvertising(callback)
            } catch (e: SecurityException) {
                Log.w(TAG, "stopAdvertising without permission", e)
            }
        }
        advertiseCallback = null
        advertiser = null
        try {
            gattServer?.close()
        } catch (e: SecurityException) {
            Log.w(TAG, "GATT server close without permission", e)
        }
        gattServer = null
        serverAssemblers.clear()
        serverMtus.clear()
        notifyEnabled.clear()
        synchronized(pendingLock) { pendingResults.clear() }
        lastResults.clear()
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val address = device.address ?: return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!isPaired(address)) {
                    // Strangers must not connect: only paired devices stay.
                    Log.w(TAG, "Rejecting unpaired BLE device $address")
                    try {
                        gattServer?.cancelConnection(device)
                    } catch (e: SecurityException) {
                        Log.w(TAG, "cancelConnection without permission", e)
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                serverAssemblers.remove(address)
                serverMtus.remove(address)
                notifyEnabled.remove(address)
                synchronized(pendingLock) { pendingResults.remove(address) }
                lastResults.remove(address)
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            device.address?.let { serverMtus[it] = mtu }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val server = gattServer ?: return
            val address = device.address ?: return
            fun respond(status: Int) {
                if (responseNeeded) {
                    try {
                        server.sendResponse(device, requestId, status, 0, null)
                    } catch (e: SecurityException) {
                        Log.w(TAG, "sendResponse without permission", e)
                    }
                }
            }
            if (characteristic.uuid != GridBle.commandUuid || value == null) {
                respond(BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED)
                return
            }
            if (!isPaired(address)) {
                respond(BluetoothGatt.GATT_INSUFFICIENT_AUTHORIZATION)
                return
            }
            val assembler = serverAssemblers.getOrPut(address) { FrameAssembler() }
            val complete = try {
                assembler.add(value)
            } catch (e: Exception) {
                // Broad on purpose: nothing may escape a GATT
                // callback — a malformed/duplicate frame must drop
                // the message, never crash the process.
                Log.w(TAG, "Dropping malformed BLE message from $address", e)
                serverAssemblers.remove(address)
                respond(BluetoothGatt.GATT_FAILURE)
                return
            }
            respond(BluetoothGatt.GATT_SUCCESS)
            if (complete != null) {
                serverAssemblers.remove(address)
                val text = String(complete, Charsets.UTF_8)
                val resultText = try {
                    onIncomingText?.invoke(address, text)
                        ?: "ERROR: no handler for incoming BLE text on this device"
                } catch (e: Exception) {
                    Log.w(TAG, "onIncomingText handler failed", e)
                    "ERROR: ${e.message ?: e.javaClass.simpleName}"
                }
                sendResult(device, resultText)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val server = gattServer ?: return
            val address = device.address ?: return
            if (characteristic.uuid != GridBle.resultUuid || !isPaired(address)) {
                try {
                    server.sendResponse(
                        device, requestId,
                        BluetoothGatt.GATT_INSUFFICIENT_AUTHORIZATION, 0, null,
                    )
                } catch (e: SecurityException) {
                    Log.w(TAG, "sendResponse without permission", e)
                }
                return
            }
            val value = lastResults[address] ?: ByteArray(0)
            val slice = if (offset in 0..value.size) {
                value.copyOfRange(offset, value.size)
            } else {
                ByteArray(0)
            }
            try {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            } catch (e: SecurityException) {
                Log.w(TAG, "sendResponse without permission", e)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val server = gattServer ?: return
            val address = device.address ?: return
            if (descriptor.uuid == GridBle.cccdUuid && value != null) {
                val enabled = value.contentEquals(
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                )
                if (enabled) notifyEnabled.add(address) else notifyEnabled.remove(address)
            }
            if (responseNeeded) {
                try {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                } catch (e: SecurityException) {
                    Log.w(TAG, "sendResponse without permission", e)
                }
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            val address = device.address ?: return
            var next: PendingResult? = null
            synchronized(pendingLock) {
                val queue = pendingResults[address] ?: return
                val pending = queue.peekFirst() ?: return
                pending.index++
                if (status != BluetoothGatt.GATT_SUCCESS ||
                    pending.index >= pending.frames.size
                ) {
                    queue.pollFirst()
                    if (queue.isEmpty()) pendingResults.remove(address)
                    next = queue.peekFirst()
                } else {
                    next = pending
                }
            }
            next?.let { notifyNextResultFrame(it) }
        }
    }

    /** Stores [resultText] for reads and notifies it in frames, if subscribed. */
    private fun sendResult(device: BluetoothDevice, resultText: String) {
        val address = device.address ?: return
        var bytes = resultText.toByteArray(Charsets.UTF_8)
        if (bytes.size > GridBle.MAX_BLE_BYTES) {
            bytes = bytes.copyOf(GridBle.MAX_BLE_BYTES)
        }
        lastResults[address] = bytes
        if (address !in notifyEnabled) return
        val mtu = serverMtus[address] ?: DEFAULT_MTU
        val frames = try {
            frameMessage(bytes, mtu - ATT_HEADER_BYTES - HEADER_BYTES)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Result too large to notify at MTU $mtu", e)
            return
        }
        val pending = PendingResult(device, address, frames)
        val startNow = synchronized(pendingLock) {
            val queue = pendingResults.getOrPut(address) { java.util.ArrayDeque() }
            if (queue.size >= MAX_PENDING_RESULTS) {
                Log.w(TAG, "Dropping BLE result for $address: notify queue full")
                false
            } else {
                queue.addLast(pending)
                queue.size == 1
            }
        }
        // Queued behind an in-flight result: onNotificationSent
        // starts it when the head finishes, frame 0 first.
        if (startNow) notifyNextResultFrame(pending)
    }

    /** Drops [finished] from its queue head and starts the next result. */
    private fun advancePendingResult(finished: PendingResult) {
        var next: PendingResult? = null
        synchronized(pendingLock) {
            val queue = pendingResults[finished.address] ?: return
            // Only the head is ever being notified. If [finished]
            // is no longer the head (disconnect/stop cleared the
            // queue, a new result took its place), do not start
            // whatever is queued now — it has its own start.
            if (queue.peekFirst() !== finished) {
                queue.remove(finished)
                return
            }
            queue.pollFirst()
            if (queue.isEmpty()) pendingResults.remove(finished.address)
            next = queue.peekFirst()
        }
        next?.let { notifyNextResultFrame(it) }
    }

    @SuppressLint("MissingPermission")
    private fun notifyNextResultFrame(pending: PendingResult) {
        val server = gattServer
        val characteristic = server?.getService(GridBle.serviceUuid)
            ?.getCharacteristic(GridBle.resultUuid)
        if (server == null || characteristic == null ||
            pending.index !in pending.frames.indices
        ) {
            // Nothing can be notified; drop this result and let
            // the queue move on instead of sticking forever.
            advancePendingResult(pending)
            return
        }
        val frame = pending.frames[pending.index]
        try {
            val sent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(pending.device, characteristic, false, frame) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = frame
                @Suppress("DEPRECATION")
                server.notifyCharacteristicChanged(pending.device, characteristic, false)
            }
            if (!sent) {
                Log.w(TAG, "Result notification was not queued")
                advancePendingResult(pending)
            }
        } catch (e: Exception) {
            Log.w(TAG, "notifyCharacteristicChanged failed", e)
            advancePendingResult(pending)
        }
    }

    // ---- scanning -----------------------------------------------------------

    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null

    /**
     * Scans for the Vibe Grid service UUID only. [onFound] fires for every
     * advertisement seen (including repeats, so RSSI stays fresh) on a
     * Bluetooth binder thread. Success means the scan was requested; an
     * asynchronous scan failure lands in [lastError].
     */
    @SuppressLint("MissingPermission")
    fun startScan(onFound: (GridBleDevice) -> Unit): Result<Unit> {
        missingPermissionFailure(scanPermissions())?.let { return it }
        adapterFailure()?.let { return it }
        val leScanner = adapter()!!.bluetoothLeScanner
            ?: return Result.failure(
                IllegalStateException("BLE scanning is not supported on this device")
            )
        stopScan()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val address = result.device?.address ?: return
                val nameBytes = result.scanRecord?.serviceData
                    ?.get(ParcelUuid(GridBle.serviceUuid))
                val raw = nameBytes?.let { String(it, Charsets.UTF_8) }
                val sep = raw?.indexOf('|') ?: -1
                val deviceId = if (sep > 0) raw!!.substring(0, sep) else null
                val displayName = (if (sep >= 0) raw!!.substring(sep + 1) else raw)
                    ?.trim()?.takeIf { it.isNotEmpty() }
                onFound(GridBleDevice(address, result.rssi, displayName, deviceId))
            }

            override fun onScanFailed(errorCode: Int) {
                val message = "BLE scan failed (error $errorCode)"
                Log.w(TAG, message)
                if (scanCallback === this) {
                    scanCallback = null
                    scanner = null
                }
                lastError = message
                onAsyncError?.invoke(message)
            }
        }
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(GridBle.serviceUuid))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setReportDelay(0)
            .build()
        return try {
            leScanner.startScan(listOf(filter), settings, callback)
            scanner = leScanner
            scanCallback = callback
            Result.success(Unit)
        } catch (e: SecurityException) {
            Result.failure(e)
        } catch (e: IllegalStateException) {
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val callback = scanCallback ?: return
        try {
            scanner?.stopScan(callback)
        } catch (e: SecurityException) {
            Log.w(TAG, "stopScan without permission", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "stopScan on a stopped adapter", e)
        }
        scanCallback = null
        scanner = null
    }

    // ---- sending --------------------------------------------------------------

    /**
     * Sends [text] to a paired device: connects on demand, requests a
     * 512-byte MTU, writes the message in sequenced frames to the command
     * characteristic, waits for the framed result notification, then
     * disconnects. [onResult] is invoked exactly once, on the main thread.
     *
     * Fails immediately (via [onResult]) when [address] is not paired,
     * the UTF-8 payload exceeds [GridBle.MAX_BLE_BYTES], permission is
     * missing, or Bluetooth is off/unsupported.
     */
    @SuppressLint("MissingPermission")
    fun sendText(address: String, text: String, onResult: (Result<String>) -> Unit) {
        fun fail(error: Throwable) {
            mainHandler.post { onResult(Result.failure(error)) }
        }
        if (!isPaired(address)) {
            fail(
                SecurityException(
                    "Device $address is not paired; pair it before sending over BLE"
                )
            )
            return
        }
        val data = text.toByteArray(Charsets.UTF_8)
        if (data.size > GridBle.MAX_BLE_BYTES) {
            fail(
                IllegalArgumentException(
                    "Payload is ${data.size} bytes; BLE limit is " +
                        "${GridBle.MAX_BLE_BYTES} bytes (~1 MiB). Use Wi-Fi for larger payloads."
                )
            )
            return
        }
        missingPermissionFailure(connectPermissions())?.let {
            fail(it.exceptionOrNull()!!)
            return
        }
        adapterFailure()?.let {
            fail(it.exceptionOrNull()!!)
            return
        }
        val device = try {
            adapter()!!.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            fail(IllegalArgumentException("Invalid Bluetooth address: $address", e))
            return
        }
        val session = SendSession(data, onResult)
        try {
            val gatt = device.connectGatt(
                appContext, false, session.callback, BluetoothDevice.TRANSPORT_LE
            )
            if (gatt == null) {
                fail(IllegalStateException("Could not start BLE connection to $address"))
                return
            }
            session.attach(gatt)
        } catch (e: SecurityException) {
            fail(e)
        }
    }

    /** One connect -> write frames -> await result -> disconnect exchange. */
    private inner class SendSession(
        private val data: ByteArray,
        private val onResult: (Result<String>) -> Unit,
    ) {
        private val finished = AtomicBoolean(false)
        private var gatt: BluetoothGatt? = null
        private var commandCharacteristic: BluetoothGattCharacteristic? = null
        private var mtu: Int = DEFAULT_MTU
        private var frames: List<ByteArray> = emptyList()
        private var frameIndex: Int = 0
        private var writingStarted: Boolean = false
        private val resultAssembler = FrameAssembler()

        private val timeout = Runnable {
            finish(
                Result.failure(
                    IllegalStateException(
                        "BLE send timed out after ${SEND_TIMEOUT_MS / 1000}s"
                    )
                )
            )
        }

        fun attach(gatt: BluetoothGatt) {
            this.gatt = gatt
            mainHandler.postDelayed(timeout, SEND_TIMEOUT_MS)
        }

        @SuppressLint("MissingPermission")
        private fun finish(result: Result<String>) {
            if (!finished.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(timeout)
            val current = gatt
            gatt = null
            if (current != null) {
                try {
                    current.disconnect()
                } catch (e: SecurityException) {
                    Log.w(TAG, "disconnect without permission", e)
                }
                current.close()
            }
            mainHandler.post { onResult(result) }
        }

        private fun fail(message: String) = finish(Result.failure(IllegalStateException(message)))

        @SuppressLint("MissingPermission")
        private fun writeNextFrame() {
            val current = gatt ?: return
            val characteristic = commandCharacteristic ?: return
            if (frameIndex >= frames.size) return // all written; awaiting result
            val frame = frames[frameIndex]
            try {
                val queued = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    current.writeCharacteristic(
                        characteristic, frame,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                    ) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.value = frame
                    characteristic.writeType =
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    current.writeCharacteristic(characteristic)
                }
                if (!queued) fail("BLE write was not queued (frame $frameIndex)")
            } catch (e: SecurityException) {
                finish(Result.failure(e))
            }
        }

        private fun beginWriting() {
            if (writingStarted || finished.get()) return
            writingStarted = true
            frames = try {
                frameMessage(data, mtu - ATT_HEADER_BYTES - HEADER_BYTES)
            } catch (e: IllegalArgumentException) {
                finish(Result.failure(e))
                return
            }
            frameIndex = 0
            writeNextFrame()
        }

        private fun onResultFrame(frame: ByteArray) {
            val complete = try {
                resultAssembler.add(frame)
            } catch (e: Exception) {
                finish(Result.failure(e))
                return
            }
            if (complete != null) {
                finish(Result.success(String(complete, Charsets.UTF_8)))
            }
        }

        val callback = object : BluetoothGattCallback() {

            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                when {
                    newState == BluetoothProfile.STATE_CONNECTED &&
                        status == BluetoothGatt.GATT_SUCCESS -> {
                        if (!gatt.discoverServices()) {
                            fail("BLE service discovery could not start")
                        }
                    }
                    newState == BluetoothProfile.STATE_DISCONNECTED -> {
                        // Also fires after our own disconnect in finish();
                        // the finished flag makes that a no-op.
                        fail("BLE device disconnected (status $status) before replying")
                    }
                    status != BluetoothGatt.GATT_SUCCESS -> {
                        fail("BLE connection failed (status $status)")
                    }
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("BLE service discovery failed (status $status)")
                    return
                }
                val service = gatt.getService(GridBle.serviceUuid)
                val command = service?.getCharacteristic(GridBle.commandUuid)
                val result = service?.getCharacteristic(GridBle.resultUuid)
                if (service == null || command == null || result == null) {
                    fail("Peer does not expose the Vibe Grid BLE service")
                    return
                }
                commandCharacteristic = command
                if (!gatt.setCharacteristicNotification(result, true)) {
                    fail("Could not enable BLE result notifications")
                    return
                }
                val cccd = result.getDescriptor(GridBle.cccdUuid)
                if (cccd == null) {
                    fail("Peer result characteristic has no notification descriptor")
                    return
                }
                try {
                    val queued =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(
                                cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            ) == BluetoothStatusCodes.SUCCESS
                        } else {
                            @Suppress("DEPRECATION")
                            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(cccd)
                        }
                    if (!queued) fail("BLE notification subscription was not queued")
                } catch (e: SecurityException) {
                    finish(Result.failure(e))
                }
            }

            @SuppressLint("MissingPermission")
            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (descriptor.uuid != GridBle.cccdUuid) return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("BLE notification subscription failed (status $status)")
                    return
                }
                if (!gatt.requestMtu(REQUESTED_MTU)) {
                    // Keep the default MTU; beginWriting fails honestly if
                    // the message cannot be framed at that size.
                    beginWriting()
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && mtu > DEFAULT_MTU) {
                    this@SendSession.mtu = mtu
                }
                beginWriting()
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (characteristic.uuid != GridBle.commandUuid) return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("BLE write failed at frame $frameIndex (status $status)")
                    return
                }
                frameIndex++
                writeNextFrame()
            }

            // API 33+ notification delivery.
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == GridBle.resultUuid) onResultFrame(value)
            }

            // Pre-API 33 notification delivery.
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (characteristic.uuid == GridBle.resultUuid) {
                    @Suppress("DEPRECATION")
                    characteristic.value?.let { onResultFrame(it) }
                }
            }
        }
    }

    private companion object {
        const val TAG = "GridBle"
        const val PREFS_NAME = "grid_ble"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_PAIRED_PREFIX = "paired_"
        const val KEY_DEVICE_KEY_PREFIX = "key_"

        /** Frame header: seq (2 bytes) + total (2 bytes), big-endian. */
        const val HEADER_BYTES = 4
        const val MAX_FRAMES = 0xFFFF

        /** ATT write/notification header bytes taken out of the MTU. */
        const val ATT_HEADER_BYTES = 3
        const val DEFAULT_MTU = 23
        const val REQUESTED_MTU = 512

        /** Scan response budget beside a 128-bit service UUID. */
        const val MAX_SERVICE_DATA_BYTES = 12

        const val SEND_TIMEOUT_MS = 120_000L

        /** Results queued per device while notifications drain. */
        const val MAX_PENDING_RESULTS = 4
    }
}
