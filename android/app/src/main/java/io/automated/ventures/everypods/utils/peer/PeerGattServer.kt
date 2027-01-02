package io.automated.ventures.everypods.utils.peer

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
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
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Peer link over Bluetooth LE, peripheral side (docs/dev/peer-ble-transport.md).
 *
 * Hosts the EveryPods peer GATT service and advertises it, so computers (the Mac
 * today) can reach this phone without RFCOMM channel numbers. Characteristics require
 * encryption, so only a device bonded with this phone can use them, and the central's
 * address is its identity address: the address the peer is configured under.
 *
 * Threading: every GATT callback and all session state live on one HandlerThread;
 * listener calls go out in order on a single-thread executor, so the handover logic
 * never runs on (or blocks) the Bluetooth callback thread.
 */
@SuppressLint("MissingPermission")
object PeerGattServer {
    interface Listener {
        /** True if [address] is a configured, coordination-authorized peer. */
        fun isAllowedPeer(address: String): Boolean
        fun localHello(): PeerGattRecords.Hello
        fun onSessionReady(address: String, hello: PeerGattRecords.Hello)
        /** The central said HELLO again on a ready session: it restarted its side and forgot what we told it. */
        fun onSessionRenewed(address: String) {}
        fun onLegacyPacket(address: String, packet: ByteArray)
        fun onSessionEnded(address: String)
        /** Every [KEEPALIVE_MS] for each ready session (legacy status keep-alive). */
        fun onKeepAliveDue(address: String)
        /**
         * Whether to advertise at low latency, given the ready sessions. Default: until any session is ready.
         * A phone that is the peripheral of another phone still wants a fast relink from a missing computer.
         */
        fun wantsFastAdvertising(readyAddresses: Set<String>): Boolean = readyAddresses.isEmpty()
        /** A record this server does not handle itself (V2, CASE, RELAY, FRAG, …), on a ready session. */
        fun onRecord(address: String, type: Int, payload: ByteArray) {}

        /**
         * A configured peer keeps connecting although this phone no longer holds a bond with it
         * (see [PeerBondLossTracker]); [bonded] false. Called again with true once it is bonded again.
         */
        fun onPeerBondChanged(address: String, name: String?, bonded: Boolean) {}
    }

    private const val TAG = "PeerGatt"
    val SERVICE_UUID: UUID = UUID.fromString("78fc4c78-0bdc-435d-b4a8-7d8b5f0c0a04")
    val RX_UUID: UUID = UUID.fromString("78fc4c78-0bdc-435d-b4a8-7d8b5f0c0a05")
    val TX_UUID: UUID = UUID.fromString("78fc4c78-0bdc-435d-b4a8-7d8b5f0c0a06")
    private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private const val TICK_MS = 1_000L
    private const val NOTIFY_TIMEOUT_MS = 2_000L
    /**
     * A ready central quiet this long is sent a PING (the computers and phones answer with PONG). Usually our own
     * legacy keep-alive ([KEEPALIVE_MS]) draws the central's only traffic, and on a slow phone it runs late: the
     * Xiaomi Pad's came 25-35 s apart and the link was dropped as silent (29 Nov).
     */
    private const val PROBE_AFTER_MS = 25_000L
    /** A ready central that sent nothing this long, PING included, is gone: the link is ended and disconnected. */
    private const val IDLE_UNREADY_MS = 45_000L
    private const val KEEPALIVE_MS = 20_000L
    private const val ADVERTISE_RETRY_BASE_MS = 2_000L
    private const val ADVERTISE_RETRY_MAX_MS = 30_000L
    /**
     * How long to advertise at low latency while a peer is missing. Longer and a sleeping Mac, bonded to this phone,
     * is woken by the adverts every few seconds (~240 dark wakes an hour); after this the rate drops to low power.
     */
    private const val FAST_ADVERTISE_WINDOW_MS = 3 * 60_000L
    private const val NOTIFY_RETRY_MS = 50L
    private const val NOTIFY_MAX_REFUSALS = 40
    /**
     * A configured central that connects but has not finished subscribe + HELLO this long after connecting probably
     * has stale handles: our service moved when the server was reopened (app restart, Bluetooth restart), or another
     * app changed the shared database while it was away, and Android only sends Service Changed to centrals
     * connected at that moment. See [nudgeStaleCentral] and [CentralFreshness].
     * Windows holds a failed link for about 3 s after giving up (its unsubscribe and disconnect waits): on 1 Dec
     * every failed try lasted 6.5-10 s, the nudge at 5 s reached the PC, and its next try linked at once. A
     * shorter wait would nudge slow but healthy first links (the Pixel's first LE discovery can take ~8 s).
     */
    private const val STALE_CHECK_MS = 5_000L
    /** Re-adding the service moves it for every connected central, so never more often than this. */
    private const val NUDGE_MIN_INTERVAL_MS = 30_000L
    /** Room for one fragmented 160 KiB message (PeerLeChannel) on top of normal traffic. */
    private const val QUEUE_LIMIT_BYTES = 256 * 1024

    /**
     * Handles a setup request (`SETUP_REQ`) from a bonded central that may not be a configured peer yet, and
     * returns the reply payload for `SETUP_ACK` (or null to send none). Called on the delivery thread. Set by
     * [io.automated.ventures.everypods.relay.BtHandoverSync], which owns the setup merge.
     */
    @Volatile var setupHandler: ((address: String, request: ByteArray) -> ByteArray?)? = null

    private class Session(val address: String) {
        val outbox = PeerGattOutbox(QUEUE_LIMIT_BYTES)
        val decoder = PeerGattRecords.Decoder()
        var subscribed = false
        var hello: PeerGattRecords.Hello? = null
        var ready = false
        var lastHeardMs = SystemClock.elapsedRealtime()
        var lastKeepAliveMs = SystemClock.elapsedRealtime()
        /** When we last sent a silence probe; 0 = none since we last heard from the central. */
        var lastProbeMs = 0L
        var probeSequence = 0
        var refusedNotifies = 0
    }

    // Daemon threads: they must never keep a process alive on their own.
    @Volatile private var threadStarted = false
    private val thread by lazy { threadStarted = true; HandlerThread("PeerGatt").apply { isDaemon = true; start() } }
    private val handler by lazy { Handler(thread.looper) }
    private val delivery by lazy {
        Executors.newSingleThreadExecutor { Thread(it, "PeerGattDelivery").apply { isDaemon = true } }
    }

    // Owned by [handler]'s thread.
    private var context: Context? = null
    private var listener: Listener? = null
    private var server: BluetoothGattServer? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var service: BluetoothGattService? = null
    /** Which centrals have current handles, and which may be nudged (see [CentralFreshness]). */
    private val freshness = CentralFreshness()
    private var lastNudgeMs = 0L
    /** True while a nudge's re-add is pending: onServiceAdded must not restart advertising. */
    private var readding = false
    private var running = false
    private var advertising = false
    private var advertisingLowPower = false
    /** When low latency was first wanted in the current stretch; null while low power is wanted. */
    private var fastWantedSinceMs: Long? = null
    private var advertiseRetries = 0
    private var advertiseGivenUp = false
    private val sessions = HashMap<String, Session>()

    // Read from any thread.
    private val readyAddresses = ConcurrentHashMap.newKeySet<String>()
    /** Mirror of [Session.subscribed] for answering CCCD reads on the Binder thread. */
    private val sessionSubscribed = ConcurrentHashMap<String, Boolean>()

    fun isReady(address: String): Boolean = address.uppercase() in readyAddresses
    fun hasReadySession(): Boolean = readyAddresses.isNotEmpty()

    /** Starts (or keeps) the server. Safe to call repeatedly, e.g. from every CrossDevice.init. */
    fun start(context: Context, listener: Listener) {
        val app = context.applicationContext
        handler.post {
            this.context = app
            this.listener = listener
            if (running) return@post
            openServer()
        }
    }

    /** Closes the server and drops every session (Bluetooth off, coordination off, service stop). */
    fun stop(reason: String) {
        if (!threadStarted) return  // never started: nothing to close (and no thread to create)
        handler.post { close(reason) }
    }

    /**
     * A peer was removed from the configuration: its link stops carrying peer traffic, but stays open "for setup
     * only", as for any central that is not a peer. Ending it here would drop the SETUP_ACK when the removal
     * comes from a computer's setup request on this very link: the computer then never learns the removal, and
     * this phone shows "removal pending" for ever (seen with Windows over Bluetooth LE, 28 Nov).
     */
    fun forget(address: String) {
        if (!threadStarted) return
        handler.post { sessions[address.uppercase()]?.let { unready(it, "peer removed") } }
    }

    /** Drops our GATT connection from [address] (handler thread), so a central we gave up on learns it at once. */
    private fun disconnect(address: String) {
        val s = server ?: return
        val device = context?.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address) ?: return
        try {
            s.cancelConnection(device)
        } catch (e: Exception) {
            Log.w(TAG, "[$address] disconnect failed: ${e.message}")
        }
    }

    /** Queues one legacy packet to [address]; false if no ready session reaches it. */
    fun send(address: String, packet: ByteArray): Boolean {
        val key = address.uppercase()
        if (key !in readyAddresses || packet.isEmpty() || packet.size > PeerGattRecords.MAX_PAYLOAD) return false
        val record = PeerGattRecords.encode(PeerGattRecords.LEGACY, packet)
        handler.post { sessions[key]?.takeIf { it.ready }?.let { enqueue(it, record) } }
        return true
    }

    /** Queues one record of any type (e.g. V2) to [address]; false if no ready session reaches it. */
    fun sendRecord(address: String, type: Int, payload: ByteArray): Boolean {
        val key = address.uppercase()
        if (key !in readyAddresses || payload.size > PeerGattRecords.MAX_PAYLOAD) return false
        val record = PeerGattRecords.encode(type, payload)
        handler.post { sessions[key]?.takeIf { it.ready }?.let { enqueue(it, record) } }
        return true
    }

    // --- server lifecycle (handler thread) ---

    private fun hasPermissions(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE).all {
            ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun openServer() {
        val ctx = context ?: return
        if (!hasPermissions(ctx)) {
            Log.w(TAG, "not starting: Bluetooth connect/advertise permission missing")
            return
        }
        val manager = ctx.getSystemService(BluetoothManager::class.java) ?: return
        val adapter = manager.adapter ?: return
        if (!adapter.isEnabled) return
        if (!adapter.isMultipleAdvertisementSupported) {
            Log.w(TAG, "not starting: this device cannot advertise (no LE peripheral role)")
            return
        }
        val s = try { manager.openGattServer(ctx, callback) } catch (e: SecurityException) {
            Log.w(TAG, "openGattServer denied: ${e.message}")
            null
        } ?: run {
            Log.w(TAG, "openGattServer failed")
            return
        }
        val (svc, txChar) = buildService()
        server = s
        service = svc
        tx = txChar
        running = true
        advertiseRetries = 0
        advertiseGivenUp = false
        freshness.reset()
        readding = false
        if (!s.addService(svc)) {
            Log.w(TAG, "addService refused")
            close("addService refused")
            return
        }
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
        // Advertising starts from onServiceAdded.
    }

    private fun buildService(): Pair<BluetoothGattService, BluetoothGattCharacteristic> {
        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rx = BluetoothGattCharacteristic(
            RX_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
        )
        val txChar = BluetoothGattCharacteristic(
            TX_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0,
        )
        txChar.addDescriptor(BluetoothGattDescriptor(
            CCCD_UUID,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED,
        ))
        service.addCharacteristic(rx)
        service.addCharacteristic(txChar)
        return service to txChar
    }

    /**
     * Gives a central with stale handles a Service Changed. Android's GATT database is shared by every app, so our
     * service lands at new handles each time the server is reopened. Android indicates Service Changed only to
     * centrals connected at that moment; a bonded central that reconnects later keeps its cached handles (the Mac
     * then writes HELLO into another app's attributes; Windows fails discovery with 0x80070016). Removing and
     * re-adding the service while this central is connected makes the stack indicate Service Changed to it, and it
     * rediscovers. Once per central per re-add, or again when a nudge missed ([CentralFreshness]), at most every
     * [NUDGE_MIN_INTERVAL_MS].
     */
    private fun nudgeStaleCentral(address: String, session: Session) {
        if (!running || sessions[address] !== session || session.ready) return
        if (!freshness.mayNudge(address) || !allowed(address)) return
        // This phone is the central on links it dials itself (to another phone); that peer never subscribes here.
        if (PeerGattClient.isTarget(address)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastNudgeMs < NUDGE_MIN_INTERVAL_MS) {
            handler.postDelayed({ nudgeStaleCentral(address, session) }, NUDGE_MIN_INTERVAL_MS - (now - lastNudgeMs))
            return
        }
        val s = server ?: return
        val old = service ?: return
        lastNudgeMs = now
        // Every central's handles move. One that gets the Service Changed rediscovers and subscribes again (fresh);
        // one that misses it (away, or dropping right now) is nudged when it next connects without subscribing.
        freshness.nudging(address)
        Log.d(TAG, "[$address] connected ${STALE_CHECK_MS / 1000} s without subscribing (stale handles?); " +
            "re-adding the service so it gets Service Changed")
        val (svc, txChar) = buildService()
        runCatching { s.removeService(old) }
        service = svc
        tx = txChar
        readding = true
        if (!s.addService(svc)) {
            Log.w(TAG, "re-addService refused")
            close("re-addService refused")
            start(context ?: return, listener ?: return)
        }
    }

    private fun close(reason: String) {
        if (!running && server == null) return
        Log.d(TAG, "closing ($reason)")
        running = false
        handler.removeCallbacks(tick)
        handler.removeCallbacks(restartAdvertising)
        handler.removeCallbacks(fastWindowEnded)
        fastWantedSinceMs = null  // a restart (e.g. Bluetooth back on) gets a fresh fast window
        stopAdvertising()
        sessions.values.toList().forEach { endSession(it, reason) }
        sessions.clear()
        server?.runCatching { close() }
        server = null
        tx = null
        service = null
        readding = false
    }

    // --- advertising ---

    private fun startAdvertising() {
        if (!running || advertiseGivenUp) return
        val ctx = context ?: return
        val advertiser = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser ?: run {
            scheduleAdvertiseRestart("no advertiser")
            return
        }
        val lowPower = !wantsFast()
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(if (lowPower) AdvertiseSettings.ADVERTISE_MODE_LOW_POWER else AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()
        try {
            advertiser.startAdvertising(settings, data, advertiseCallback)
            advertisingLowPower = lowPower
        } catch (e: SecurityException) {
            Log.w(TAG, "startAdvertising denied: ${e.message}")
        } catch (e: IllegalStateException) {
            scheduleAdvertiseRestart("adapter not ready")
        }
    }

    private fun stopAdvertising() {
        val advertiser = context?.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        advertising = false
    }

    private fun wantsFast(): Boolean {
        val ready = sessions.values.filter { it.ready }.mapTo(mutableSetOf()) { it.address }
        val wanted = runCatching { listener?.wantsFastAdvertising(ready) }.getOrNull() ?: ready.isEmpty()
        if (!wanted) {
            fastWantedSinceMs = null
            handler.removeCallbacks(fastWindowEnded)
            return false
        }
        val now = SystemClock.elapsedRealtime()
        val since = fastWantedSinceMs ?: now.also {
            fastWantedSinceMs = it
            handler.removeCallbacks(fastWindowEnded)
            handler.postDelayed(fastWindowEnded, FAST_ADVERTISE_WINDOW_MS)
        }
        return now - since < FAST_ADVERTISE_WINDOW_MS
    }

    private val fastWindowEnded = Runnable { updateAdvertisingRate() }

    /** Re-evaluates the advertising rate (e.g. after the peer configuration changed). */
    fun refreshAdvertisingRate() {
        if (threadStarted) handler.post { updateAdvertisingRate() }
    }

    /** Low latency while an expected computer is missing (fast relink), low power otherwise. */
    private fun updateAdvertisingRate() {
        if (!running || !advertising) return
        val wantLowPower = !wantsFast()
        if (wantLowPower == advertisingLowPower) return
        stopAdvertising()
        startAdvertising()
    }

    private val restartAdvertising = Runnable {
        stopAdvertising()
        startAdvertising()
    }

    private fun scheduleAdvertiseRestart(reason: String) {
        advertiseRetries++
        val delay = (ADVERTISE_RETRY_BASE_MS * advertiseRetries).coerceAtMost(ADVERTISE_RETRY_MAX_MS)
        Log.w(TAG, "advertising restart in ${delay} ms ($reason, attempt $advertiseRetries)")
        handler.removeCallbacks(restartAdvertising)
        handler.postDelayed(restartAdvertising, delay)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            handler.post {
                advertising = true
                advertiseRetries = 0
                Log.d(TAG, "advertising (${if (advertisingLowPower) "low power" else "low latency"})")
            }
        }

        override fun onStartFailure(errorCode: Int) {
            handler.post {
                advertising = false
                when (errorCode) {
                    ADVERTISE_FAILED_ALREADY_STARTED -> advertising = true
                    ADVERTISE_FAILED_DATA_TOO_LARGE, ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> {
                        advertiseGivenUp = true
                        Log.w(TAG, "advertising unavailable (error $errorCode); computers will use RFCOMM")
                    }
                    else -> scheduleAdvertiseRestart("error $errorCode")
                }
            }
        }
    }

    // --- sessions ---

    private fun allowed(address: String): Boolean = listener?.isAllowedPeer(address) == true

    private val bondLoss = PeerBondLossTracker()

    /** Runs on [handler] for each connect of a configured peer. */
    private fun checkBond(device: BluetoothDevice, key: String) {
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
        if (bonded(device)) {
            if (bondLoss.bonded(key)) {
                Log.d(TAG, "[$key] bonded again")
                deliver { onPeerBondChanged(key, name, bonded = true) }
            }
            return
        }
        Log.w(TAG, "[$key] configured peer connected but this phone holds no bond with it")
        if (bondLoss.unbondedConnect(key, SystemClock.elapsedRealtime())) {
            Log.w(TAG, "[$key] keeps connecting without a bond: its pairing with this phone is lost")
            deliver { onPeerBondChanged(key, name, bonded = false) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun bonded(device: BluetoothDevice): Boolean =
        runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

    /** Re-evaluates a session after the peer was authorized (or removed), without reconnecting. */
    fun recheck(address: String) {
        if (!threadStarted) return
        handler.post {
            val session = sessions[address.uppercase()] ?: return@post
            if (allowed(session.address)) maybeReady(session) else unready(session, "no longer authorized")
        }
    }

    private fun sessionFor(device: BluetoothDevice): Session =
        sessions.getOrPut(device.address.uppercase()) { Session(device.address.uppercase()) }

    private fun deliver(block: Listener.() -> Unit) {
        val l = listener ?: return
        delivery.execute { runCatching { l.block() }.onFailure { Log.w(TAG, "listener failed", it) } }
    }

    private fun endSession(session: Session, reason: String) {
        session.outbox.clear()
        session.decoder.reset()
        session.subscribed = false
        sessionSubscribed.remove(session.address)
        session.hello = null
        unready(session, reason)
    }

    private fun unready(session: Session, reason: String) {
        if (!session.ready) return
        session.ready = false
        readyAddresses.remove(session.address)
        Log.d(TAG, "[${session.address}] link down ($reason)")
        deliver { onSessionEnded(session.address) }
        updateAdvertisingRate()
    }

    private fun maybeReady(session: Session) {
        val hello = session.hello ?: return
        if (session.ready || !session.subscribed) return
        if (!allowed(session.address)) {
            Log.d(TAG, "[${session.address}] '${hello.name}' linked for setup only (not an authorized peer)")
            return
        }
        session.ready = true
        session.lastKeepAliveMs = SystemClock.elapsedRealtime()
        readyAddresses.add(session.address)
        Log.d(TAG, "[${session.address}] link ready with '${hello.name}' (${hello.installationId.take(8)})")
        deliver { onSessionReady(session.address, hello) }
        updateAdvertisingRate()
    }

    private fun enqueue(session: Session, record: ByteArray) {
        if (!session.outbox.enqueue(record)) {
            Log.w(TAG, "[${session.address}] send queue full; dropping link state")
            endSession(session, "send queue full")
            return
        }
        pump(session)
    }

    private fun pump(session: Session) {
        val s = server ?: return
        val c = tx ?: return
        if (!session.subscribed) return
        val chunk = session.outbox.next(SystemClock.elapsedRealtime()) ?: return
        val device = context?.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(session.address) ?: return
        val accepted = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                s.notifyCharacteristicChanged(device, c, false, chunk) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.value = chunk
                @Suppress("DEPRECATION")
                s.notifyCharacteristicChanged(device, c, false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "[${session.address}] notify failed: ${e.message}")
            false
        }
        if (accepted) {
            session.refusedNotifies = 0
            return
        }
        session.outbox.onRefused()
        if (++session.refusedNotifies >= NOTIFY_MAX_REFUSALS) {
            Log.w(TAG, "[${session.address}] notifications refused for 2 s; resetting the session")
            session.refusedNotifies = 0
            endSession(session, "notify refused")
            return
        }
        handler.postDelayed({ if (sessions[session.address] === session) pump(session) }, NOTIFY_RETRY_MS)
    }

    private fun onRecords(session: Session, bytes: ByteArray) {
        val records = try { session.decoder.feed(bytes) } catch (e: PeerGattRecords.ProtocolException) {
            Log.w(TAG, "[${session.address}] bad stream (${e.message}); resetting the session")
            endSession(session, "bad stream")
            return
        }
        session.lastHeardMs = SystemClock.elapsedRealtime()
        session.lastProbeMs = 0L
        for (record in records) when (record.type) {
            PeerGattRecords.HELLO -> {
                val hello = try { PeerGattRecords.parseHello(record.payload) } catch (e: PeerGattRecords.ProtocolException) {
                    Log.w(TAG, "[${session.address}] bad HELLO (${e.message})")
                    endSession(session, "bad hello")
                    return
                }
                session.hello = hello
                if (session.ready) deliver { onSessionRenewed(session.address) } else maybeReady(session)
            }
            PeerGattRecords.LEGACY -> if (session.ready) {
                val packet = record.payload
                deliver { onLegacyPacket(session.address, packet) }
            }
            PeerGattRecords.PING -> enqueue(session, PeerGattRecords.encode(PeerGattRecords.PONG, record.payload))
            PeerGattRecords.SETUP_REQ -> if (session.hello != null) onSetupRequest(session, record.payload)
            PeerGattRecords.PONG -> Unit
            else -> if (session.ready) {
                val type = record.type
                val payload = record.payload
                deliver { onRecord(session.address, type, payload) }
            }
        }
    }

    private fun onSetupRequest(session: Session, request: ByteArray) {
        val handle = setupHandler ?: run { Log.w(TAG, "[${session.address}] setup request ignored: no handler"); return }
        val address = session.address
        delivery.execute {
            val reply = runCatching { handle(address, request) }
                .onFailure { Log.w(TAG, "[$address] setup request failed: ${it.message}") }.getOrNull()
            handler.post {
                if (sessions[address] !== session) return@post
                if (reply != null) enqueue(session, PeerGattRecords.encode(PeerGattRecords.SETUP_ACK, reply))
                if (allowed(address)) maybeReady(session)
            }
        }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            for (session in sessions.values.toList()) {
                if (session.outbox.expireInFlight(now, NOTIFY_TIMEOUT_MS)) pump(session)
                if (session.ready && now - session.lastHeardMs > IDLE_UNREADY_MS) {
                    unready(session, "silent for ${IDLE_UNREADY_MS / 1000} s")
                    // Say so: kept connected, the central keeps writing into a link we ignore until its own
                    // probes fail (~45 s on Windows). Disconnected, it reconnects within seconds.
                    disconnect(session.address)
                    continue
                }
                if (session.ready && session.lastProbeMs == 0L && now - session.lastHeardMs >= PROBE_AFTER_MS) {
                    session.lastProbeMs = now
                    session.probeSequence += 1
                    val seq = ByteBuffer.allocate(4).putInt(session.probeSequence).array()
                    enqueue(session, PeerGattRecords.encode(PeerGattRecords.PING, seq))
                }
                if (session.ready && now - session.lastKeepAliveMs >= KEEPALIVE_MS) {
                    session.lastKeepAliveMs = now
                    deliver { onKeepAliveDue(session.address) }
                }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            handler.post {
                if (!running) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (readding) readding = false else startAdvertising()
                } else {
                    Log.w(TAG, "service not added (status $status)")
                    close("service not added")
                }
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            handler.post {
                val key = device.address.uppercase()
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    freshness.connected(key)
                    if (allowed(key)) checkBond(device, key)
                    if (allowed(key)) {
                        val session = sessionFor(device)
                        if (freshness.mayNudge(key)) {
                            handler.postDelayed({ nudgeStaleCentral(key, session) }, STALE_CHECK_MS)
                        }
                    }
                } else {
                    sessions.remove(key)?.let { endSession(it, "disconnected") }
                    if (freshness.disconnected(key) && allowed(key) && !PeerGattClient.isTarget(key)) {
                        Log.d(TAG, "[$key] left without subscribing (stale handles?); " +
                            "nudging it on its next link if it does not subscribe")
                    }
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            handler.post { sessions[device.address.uppercase()]?.outbox?.mtu = mtu }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val key = device.address.uppercase()
            // A bonded central that is not a configured peer yet may subscribe and run setup; handover packets
            // still need [allowed] (see maybeReady). Encryption is enforced by the characteristic permissions.
            val ok = descriptor.uuid == CCCD_UUID && (allowed(key) || bonded(device))
            if (responseNeeded) {
                server?.sendResponse(device, requestId,
                    if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_INSUFFICIENT_AUTHORIZATION, 0, null)
            }
            if (!ok) return
            val enable = value?.getOrNull(0)?.toInt()?.and(0x01) == 1
            handler.post {
                val session = sessionFor(device)
                if (enable) {
                    // A (re)subscribe starts a fresh stream: the central rediscovered or reconnected.
                    session.outbox.clear()
                    session.decoder.reset()
                    session.subscribed = true
                    sessionSubscribed[session.address] = true
                    freshness.subscribed(session.address)
                    session.lastHeardMs = SystemClock.elapsedRealtime()
                    listener?.let { enqueue(session, PeerGattRecords.encodeHello(it.localHello())) }
                    maybeReady(session)
                } else {
                    endSession(session, "unsubscribed")
                }
            }
        }

        // Android hands every read of an app-hosted descriptor to the app; an unanswered read stalls the central's
        // ATT bearer until its 30 s timeout. Windows reads the CCCD after a full (uncached) discovery.
        override fun onDescriptorReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor,
        ) {
            val key = device.address.uppercase()
            val ok = descriptor.uuid == CCCD_UUID && (allowed(key) || bonded(device))
            if (!ok) {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
            val subscribed = sessionSubscribed[key] == true
            val value = if (subscribed) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            if (offset > value.size) {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
                return
            }
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value.copyOfRange(offset, value.size))
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) {
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
        }

        // Prepared (long) writes are refused at the request; still answer the execute so the central's bearer moves on.
        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) {
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val key = device.address.uppercase()
            val ok = characteristic.uuid == RX_UUID && !preparedWrite && offset == 0 && (allowed(key) || bonded(device))
            if (responseNeeded) {
                server?.sendResponse(device, requestId,
                    if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_INSUFFICIENT_AUTHORIZATION, 0, null)
            }
            if (!ok || value == null) return
            val bytes = value.copyOf()
            handler.post { sessions[key]?.let { onRecords(it, bytes) } }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            handler.post {
                val session = sessions[device.address.uppercase()] ?: return@post
                session.outbox.onSent()
                pump(session)
            }
        }
    }
}
