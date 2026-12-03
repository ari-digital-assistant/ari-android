package dev.heyari.ari.devices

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
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.UUID
import uniffi.ari_ffi.FfiDevices

/**
 * The Bluetooth radio for paired devices: Ari's advertisement, its GATT
 * service for other devices to connect to, scanning, and connecting to
 * theirs. The engine decides what to do (the `bluetooth*` calls on
 * [uniffi.ari_ffi.FfiDevicesHost]); this runs the radio and tells the
 * engine what happens.
 *
 * Each connection is a pair of byte streams: the device that connects
 * writes to one characteristic and hears notifications on the other. The
 * engine's bytes go out in pieces that fit the connection's MTU, one at a
 * time, each waiting for the radio to take the last.
 *
 * Everything runs on one thread, [handler]'s, in the order it happened.
 */
@SuppressLint("MissingPermission") // each use checks its permission first
class BluetoothRadio(
    private val context: Context,
    private val engine: () -> FfiDevices?,
) {
    private val thread = HandlerThread("AriBluetooth").apply { start() }
    private val handler = Handler(thread.looper)
    private val manager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter

    /** What the engine last asked for, kept to apply again once the radio can. */
    private var advert: ByteArray? = null
    private var scanning = false

    private var advertising: AdvertiseCallback? = null
    private var scan: ScanCallback? = null
    private var server: BluetoothGattServer? = null
    private var notifying: BluetoothGattCharacteristic? = null

    private val links = HashMap<ULong, Link>()
    /** The link open with each device connected to this phone, by address. */
    private val incoming = HashMap<String, ULong>()
    /** Each connected device's MTU, by address. */
    private val mtus = HashMap<String, Int>()
    /** The device behind each address heard, to connect to it as heard. */
    private val heard = HashMap<String, BluetoothDevice>()
    private val connecting = HashMap<String, Connecting>()
    private var nextLink: ULong = 1u

    private sealed class Link {
        /** Pieces waiting to go, and whether one is on its way. */
        val queue = ArrayDeque<ByteArray>()
        var sending = false
    }

    private class Incoming(val device: BluetoothDevice) : Link()

    private class Outgoing(
        val gatt: BluetoothGatt,
        val writing: BluetoothGattCharacteristic,
        val mtu: Int,
    ) : Link()

    private class Connecting(val gatt: BluetoothGatt, val giveUp: Runnable) {
        var mtu = DEFAULT_MTU
    }

    /** Follow the radio being turned on and off. */
    fun start() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val now = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                handler.post {
                    when (now) {
                        BluetoothAdapter.STATE_ON -> applyAgain()
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> radioOff()
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Apply what the engine asked for again: the radio, or permission to use it, has come back. */
    fun applyAgain() {
        handler.post {
            applyAdvert()
            applyScan()
        }
    }

    fun advertise(data: ByteArray?) {
        handler.post {
            advert = data
            applyAdvert()
        }
    }

    fun scan(on: Boolean) {
        handler.post {
            scanning = on
            applyScan()
        }
    }

    fun connect(device: String) {
        handler.post { open(device) }
    }

    fun send(link: ULong, bytes: ByteArray) {
        handler.post {
            val open = links[link] ?: return@post
            val size = when (open) {
                is Incoming -> (mtus[open.device.address] ?: DEFAULT_MTU) - ATT_HEADER
                is Outgoing -> open.mtu - ATT_HEADER
            }
            val piece = size.coerceAtLeast(MIN_PIECE)
            for (start in bytes.indices step piece) {
                open.queue.add(bytes.copyOfRange(start, minOf(start + piece, bytes.size)))
            }
            pump(link)
        }
    }

    fun close(link: ULong) {
        handler.post {
            when (val open = ended(link)) {
                is Outgoing -> {
                    open.gatt.disconnect()
                    open.gatt.close()
                }
                is Incoming -> if (allowed(CONNECT)) server?.cancelConnection(open.device)
                null -> {}
            }
        }
    }

    // --- Advertising and the GATT service ---------------------------------

    private fun applyAdvert() {
        val advertiser = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
        advertising?.let { running ->
            if (allowed(ADVERTISE)) runCatching { advertiser?.stopAdvertising(running) }
            advertising = null
        }
        val data = advert ?: return
        if (advertiser == null || !allowed(ADVERTISE) || !allowed(CONNECT)) return
        if (!openServer()) return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        // The service UUID goes in the service data alone: a 128-bit UUID in
        // the service list as well wouldn't leave room in the 31 bytes.
        val content = AdvertiseData.Builder()
            .addServiceData(ParcelUuid(SERVICE), data)
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "Bluetooth advertising didn't start: $errorCode")
            }
        }
        try {
            advertiser.startAdvertising(settings, content, callback)
            advertising = callback
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth advertising isn't allowed", e)
        }
    }

    /** Ari's GATT service, open for other devices to connect to. */
    private fun openServer(): Boolean {
        if (server != null) return true
        val opened = try {
            manager?.openGattServer(context, serverCallback)
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth connections aren't allowed", e)
            null
        } ?: return false
        val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                TO_PERIPHERAL,
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        val toCentral = BluetoothGattCharacteristic(
            TO_CENTRAL,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0,
        )
        toCentral.addDescriptor(
            BluetoothGattDescriptor(
                CLIENT_CONFIG,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        service.addCharacteristic(toCentral)
        opened.addService(service)
        server = opened
        notifying = toCentral
        return true
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState != BluetoothProfile.STATE_DISCONNECTED) return
            handler.post {
                mtus.remove(device.address)
                incoming[device.address]?.let { ended(it) }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            handler.post { mtus[device.address] = mtu }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            handler.post {
                val ours = characteristic.uuid == TO_PERIPHERAL && !preparedWrite && offset == 0
                if (ours && value != null) {
                    val link = linkFor(device)
                    engine()?.bluetoothReceived(link, value)
                }
                if (responseNeeded) respond(device, requestId, ours, null)
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            handler.post {
                val ours = descriptor.uuid == CLIENT_CONFIG &&
                    descriptor.characteristic?.uuid == TO_CENTRAL
                // Hearing notifications comes before writing, so the link
                // is open by the time the device says anything.
                if (ours && value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                    linkFor(device)
                }
                if (responseNeeded) respond(device, requestId, ours, null)
            }
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor,
        ) {
            handler.post {
                val value = if (incoming.containsKey(device.address)) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                }
                respond(device, requestId, descriptor.uuid == CLIENT_CONFIG, value)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            handler.post {
                val link = incoming[device.address] ?: return@post
                links[link]?.sending = false
                pump(link)
            }
        }
    }

    private fun respond(device: BluetoothDevice, requestId: Int, ok: Boolean, value: ByteArray?) {
        if (!allowed(CONNECT)) return
        val status = if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
        server?.sendResponse(device, requestId, status, 0, value)
    }

    /** The link for [device], which has connected to this phone, opened the first time. */
    private fun linkFor(device: BluetoothDevice): ULong {
        incoming[device.address]?.let { return it }
        val link = nextLink++
        links[link] = Incoming(device)
        incoming[device.address] = link
        engine()?.bluetoothOpened(link, device.address, false)
        return link
    }

    // --- Scanning -----------------------------------------------------------

    private fun applyScan() {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        scan?.let { running ->
            if (allowed(SCAN)) runCatching { scanner?.stopScan(running) }
            scan = null
        }
        if (!scanning || scanner == null || !allowed(SCAN)) return
        // A filter is what lets scanning go on with the screen off. The mask
        // takes any first byte: it asks only that there is Ari service data.
        val filter = ScanFilter.Builder()
            .setServiceData(ParcelUuid(SERVICE), byteArrayOf(0), byteArrayOf(0))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handler.post { hear(result) }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                handler.post { results.forEach(::hear) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Bluetooth scanning failed: $errorCode")
            }
        }
        try {
            scanner.startScan(listOf(filter), settings, callback)
            scan = callback
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth scanning isn't allowed", e)
        }
    }

    private fun hear(result: ScanResult) {
        val data = result.scanRecord?.getServiceData(ParcelUuid(SERVICE)) ?: return
        heard[result.device.address] = result.device
        engine()?.bluetoothHeard(result.device.address, data)
    }

    // --- Connecting to another device ----------------------------------------

    private fun open(address: String) {
        if (connecting.containsKey(address)) return
        val device = heard[address]
            ?: runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        if (device == null || !allowed(CONNECT) || adapter?.isEnabled != true) {
            engine()?.bluetoothFailed(address)
            return
        }
        val giveUp = Runnable { failed(address, "timed out") }
        val gatt = try {
            device.connectGatt(
                context,
                false,
                clientCallback(address),
                BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK,
                handler,
            )
        } catch (e: SecurityException) {
            null
        }
        if (gatt == null) {
            engine()?.bluetoothFailed(address)
            return
        }
        connecting[address] = Connecting(gatt, giveUp)
        handler.postDelayed(giveUp, CONNECT_WAIT_MS)
    }

    /** Connecting to [address] didn't work: give up on it and say so. */
    private fun failed(address: String, why: String) {
        val attempt = connecting.remove(address) ?: return
        handler.removeCallbacks(attempt.giveUp)
        Log.i(TAG, "a Bluetooth connection didn't open: $why")
        attempt.gatt.disconnect()
        attempt.gatt.close()
        engine()?.bluetoothFailed(address)
    }

    /**
     * Connect, ask for a bigger MTU, find Ari's service, and turn on its
     * notifications: then the link is open. Runs on [handler].
     */
    private fun clientCallback(address: String) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when {
                newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS ->
                    if (!gatt.requestMtu(WANTED_MTU)) gatt.discoverServices()
                newState == BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connecting.containsKey(address)) {
                        failed(address, "disconnected ($status)")
                        return
                    }
                    val link = links.entries.firstOrNull { (it.value as? Outgoing)?.gatt == gatt }?.key
                    link?.let { ended(it) }
                    gatt.close()
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) connecting[address]?.mtu = mtu
            if (!gatt.discoverServices()) failed(address, "couldn't look for services")
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE)
            val hearing = service?.getCharacteristic(TO_CENTRAL)
            val config = hearing?.getDescriptor(CLIENT_CONFIG)
            if (service?.getCharacteristic(TO_PERIPHERAL) == null || config == null) {
                failed(address, "no Ari service")
                return
            }
            gatt.setCharacteristicNotification(hearing, true)
            val asked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(config, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                config.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(config)
            }
            if (!asked) failed(address, "couldn't turn on notifications")
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            val attempt = connecting[address] ?: return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failed(address, "notifications refused ($status)")
                return
            }
            connecting.remove(address)
            handler.removeCallbacks(attempt.giveUp)
            val writing = gatt.getService(SERVICE).getCharacteristic(TO_PERIPHERAL)
            val link = nextLink++
            links[link] = Outgoing(gatt, writing, attempt.mtu)
            engine()?.bluetoothOpened(link, address, true)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val link = linkOf(gatt) ?: return
            links[link]?.sending = false
            if (status == BluetoothGatt.GATT_SUCCESS) pump(link) else close(link)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid != TO_CENTRAL) return
            val link = linkOf(gatt) ?: return
            engine()?.bluetoothReceived(link, value)
        }

        /** Before Android 13, the only one called. Since, both are. */
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            onCharacteristicChanged(gatt, characteristic, characteristic.value ?: return)
        }
    }

    private fun linkOf(gatt: BluetoothGatt): ULong? =
        links.entries.firstOrNull { (it.value as? Outgoing)?.gatt == gatt }?.key

    // --- Sending --------------------------------------------------------------

    /** Send the next piece waiting on [link], if the last has gone. */
    private fun pump(link: ULong) {
        val open = links[link] ?: return
        if (open.sending) return
        val piece = open.queue.firstOrNull() ?: return
        val sent = when (open) {
            is Incoming -> notify(open.device, piece)
            is Outgoing -> write(open, piece)
        }
        if (sent) {
            open.queue.removeFirst()
            open.sending = true
        } else {
            // The radio is busy: try again shortly.
            handler.postDelayed({ pump(link) }, BUSY_RETRY_MS)
        }
    }

    private fun notify(device: BluetoothDevice, piece: ByteArray): Boolean {
        val server = server ?: return false
        val characteristic = notifying ?: return false
        if (!allowed(CONNECT)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            server.notifyCharacteristicChanged(device, characteristic, false, piece) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = piece
            @Suppress("DEPRECATION")
            server.notifyCharacteristicChanged(device, characteristic, false)
        }
    }

    private fun write(open: Outgoing, piece: ByteArray): Boolean {
        if (!allowed(CONNECT)) return false
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            open.gatt.writeCharacteristic(open.writing, piece, type) == BluetoothStatusCodes.SUCCESS
        } else {
            open.writing.writeType = type
            @Suppress("DEPRECATION")
            open.writing.value = piece
            @Suppress("DEPRECATION")
            open.gatt.writeCharacteristic(open.writing)
        }
    }

    // --- Ending -------------------------------------------------------------------

    /** Connection [link] is over: forgotten, and the engine told. */
    private fun ended(link: ULong): Link? {
        val open = links.remove(link) ?: return null
        incoming.values.remove(link)
        engine()?.bluetoothClosed(link)
        return open
    }

    /** Bluetooth went off: everything on it is gone, to be set up again when it's back. */
    private fun radioOff() {
        advertising = null
        scan = null
        server?.let { runCatching { if (allowed(CONNECT)) it.close() } }
        server = null
        notifying = null
        connecting.keys.toList().forEach { failed(it, "Bluetooth turned off") }
        links.keys.toList().forEach { link ->
            (ended(link) as? Outgoing)?.gatt?.let { runCatching { it.close() } }
        }
        mtus.clear()
        heard.clear()
    }

    private fun allowed(permission: String): Boolean {
        // Before Android 12 the Bluetooth permissions are granted with the
        // app; scanning needs location instead, which Android checks itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val TAG = "BluetoothRadio"

        /** The same service and characteristics as ari-desktop's, in the ari-devices design. */
        private val SERVICE: UUID = UUID.fromString("05bce408-8241-45b7-af46-511c64943d6f")
        private val TO_PERIPHERAL: UUID = UUID.fromString("030259dc-5c92-4891-a0ff-a1d045ed3cb7")
        private val TO_CENTRAL: UUID = UUID.fromString("4c0291e1-14a0-48b2-a9a0-f4cf2b9b2388")
        private val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val DEFAULT_MTU = 23
        private const val WANTED_MTU = 517
        private const val ATT_HEADER = 3
        private const val MIN_PIECE = 20
        private const val CONNECT_WAIT_MS = 15_000L
        private const val BUSY_RETRY_MS = 20L

        private const val SCAN = Manifest.permission.BLUETOOTH_SCAN
        private const val ADVERTISE = Manifest.permission.BLUETOOTH_ADVERTISE
        private const val CONNECT = Manifest.permission.BLUETOOTH_CONNECT

        /** The runtime permissions the radio needs: Android's "Nearby devices". */
        val PERMISSIONS: Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(SCAN, ADVERTISE, CONNECT) else emptyArray()

        fun allowed(context: Context): Boolean = PERMISSIONS.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}
