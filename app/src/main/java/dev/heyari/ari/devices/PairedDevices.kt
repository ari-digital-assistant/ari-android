package dev.heyari.ari.devices

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.actions.CardActionDispatcher
import dev.heyari.ari.actions.MessageAction
import dev.heyari.ari.data.SecretStore
import dev.heyari.ari.data.card.CardAction
import dev.heyari.ari.data.card.CardStateRepository
import dev.heyari.ari.voice.VoiceEngine
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.ari_ffi.FfiDeviceKind
import uniffi.ari_ffi.FfiDevices
import uniffi.ari_ffi.FfiDevicesException
import uniffi.ari_ffi.FfiDevicesHost
import uniffi.ari_ffi.FfiDraftOutcome
import uniffi.ari_ffi.FfiExchange
import uniffi.ari_ffi.FfiMessageAction
import uniffi.ari_ffi.FfiPairedDevice
import uniffi.ari_ffi.FfiStandbyItem

/**
 * This phone among the user's paired devices: its identity, kept in
 * [SecretStore] since it holds a private key, and the engine's link to the
 * others (ari-devices), on the local network and over Bluetooth
 * ([BluetoothRadio]). Started with the app, and runs for as long as the
 * process does. Once started, the phone's wakes go to the vote with the
 * others in touch, so only one device answers, conversations can be
 * handed between them ([HandedConversations]), the alarms and timers a
 * computer has on standby here move to the phone when it goes ([MovedHere]),
 * and the phone sends a computer's messages ([MessagesToSend]).
 */
@Singleton
class PairedDevices @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val secrets: SecretStore,
    private val voiceEngine: VoiceEngine,
    private val handed: HandedConversations,
    private val moved: MovedHere,
    private val messages: MessagesToSend,
    private val cards: CardStateRepository,
    private val cardActions: CardActionDispatcher,
) {
    data class State(
        /** False until the link has started. */
        val ready: Boolean = false,
        val name: String = "",
        val paired: List<FfiPairedDevice> = emptyList(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    private var devices: FfiDevices? = null

    /**
     * Held only while the engine says it's looking (for a paired device out
     * of touch, in short bursts, or for a computer showing a short code):
     * DNS-SD arrives by multicast, which Wi-Fi drops for apps that don't hold
     * one, and receiving it costs battery.
     */
    private val multicast: WifiManager.MulticastLock? =
        context.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("ari-devices")
            ?.apply { setReferenceCounted(false) }

    private val radio = BluetoothRadio(context) { devices }

    /**
     * The engine calls these on its own threads. None calls back into the
     * engine there: a change is read again on [scope], so a callback never
     * runs inside another.
     */
    private val host = object : FfiDevicesHost {
        override fun keep(state: String) = secrets.setDeviceState(state)

        override fun changed() {
            scope.launch { refresh() }
        }

        override fun log(message: String) {
            Log.i(TAG, message)
        }

        override fun discovering(on: Boolean) {
            multicast?.let { lock ->
                if (on && !lock.isHeld) lock.acquire()
                if (!on && lock.isHeld) lock.release()
            }
        }

        override fun bluetoothAdvertise(data: ByteArray?) = radio.advertise(data)

        override fun bluetoothScan(on: Boolean) = radio.scan(on)

        override fun bluetoothConnect(device: String) = radio.connect(device)

        override fun bluetoothSend(link: ULong, bytes: ByteArray) = radio.send(link, bytes)

        override fun bluetoothClose(link: ULong) = radio.close(link)

        override fun handedOff(from: FfiPairedDevice, exchanges: List<FfiExchange>) =
            handed.show(from.name, exchanges)

        override fun sendMessage(from: FfiPairedDevice, message: FfiMessageAction): FfiDraftOutcome =
            messages.send(
                from.name,
                MessageAction(
                    message.text,
                    message.service,
                    message.recipientId,
                    message.recipientLabel,
                    message.delivery,
                ),
            )

        override fun standbyWake(at: Long?) = StandbyCheckReceiver.schedule(context, at)

        override fun takeOver(from: FfiPairedDevice, items: List<FfiStandbyItem>) =
            moved.takeOver(from.name, items)

        override fun cancelCard(id: String) {
            scope.launch { pressCancel(id) }
        }
    }

    /** Start the link, off the main thread. */
    fun start() {
        radio.start()
        scope.launch {
            devices = try {
                FfiDevices.start(secrets.deviceState(), defaultName(), FfiDeviceKind.PHONE, host)
            } catch (e: FfiDevicesException) {
                Log.e(TAG, "Paired devices won't start", e)
                return@launch
            }.also { voiceEngine.pipeline.attachDevices(it) }
            refresh()
        }
        scope.launch { followCards() }
    }

    /**
     * When [StandbyCheckReceiver] wakes the phone: check with each computer
     * that what's due soon is still in hand there, taking over what one that
     * doesn't answer has on standby here. Waits for the link to start, should
     * the alarm have started the process. [done] once it's over.
     */
    fun checkStandby(done: () -> Unit) {
        scope.launch {
            try {
                withTimeoutOrNull(START_WAIT_MS) { state.first { it.ready } }
                devices?.checkStandby()
            } finally {
                done()
            }
        }
    }

    /**
     * Tell the engine of each card taken away before it was due, by its
     * Cancel or by voice: a timer that moved here from a computer is then
     * cancelled there too. The engine passes over the rest.
     */
    private suspend fun followCards() {
        cards.awaitReady()
        var before = cards.state.value
        cards.state.collect { now ->
            val kept = now.mapTo(HashSet()) { it.id }
            val time = System.currentTimeMillis()
            for (card in before) {
                val due = card.countdownToTsMs ?: continue
                if (card.id !in kept && due > time) devices?.cardCancelled(card.id)
            }
            before = now
        }
    }

    /**
     * The computer cancelled a timer that moved here: press its card's
     * Cancel, quietly, so its skill here hears of it as from a tap.
     */
    private suspend fun pressCancel(id: String) {
        val card = cards.state.value.firstOrNull { it.id == id } ?: return
        val cancel = card.actions.firstOrNull { it.id == CANCEL }
            ?: CardAction(id = CANCEL, label = "", utterance = null, speak = null, style = CardAction.Style.DEFAULT)
        cardActions.dispatch(id, cancel)
    }

    /** Pair with the computer whose QR code read [scanned]. */
    suspend fun pair(scanned: String): FfiPairedDevice = onLink { it.pair(scanned) }

    /** Pair with the computer on the network showing the short code [typed]. */
    suspend fun pairByCode(typed: String): FfiPairedDevice = onLink { it.pairByCode(typed) }

    /** The user has just allowed Nearby devices: the radio can do what it was asked. */
    fun bluetoothAllowed() = radio.applyAgain()

    suspend fun remove(id: String) = onLink { it.remove(id) }

    suspend fun rename(name: String) = onLink { it.rename(name) }

    /** [call] on the link, off the main thread: pairing waits on the network. */
    private suspend fun <T> onLink(call: (FfiDevices) -> T): T = withContext(Dispatchers.IO) {
        val devices = devices ?: throw FfiDevicesException.Failed("paired devices haven't started")
        call(devices).also { refresh() }
    }

    private fun refresh() {
        val devices = devices ?: return
        val paired = devices.paired().sortedBy { it.name.lowercase() }
        _state.value = State(ready = true, name = devices.name(), paired = paired)
    }

    /** The name the user gave this phone in Android's settings, or its model. */
    private fun defaultName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    private companion object {
        const val TAG = "PairedDevices"
        const val CANCEL = "cancel"
        /** How long a standby check waits for the link to start. */
        const val START_WAIT_MS = 20_000L
    }
}
