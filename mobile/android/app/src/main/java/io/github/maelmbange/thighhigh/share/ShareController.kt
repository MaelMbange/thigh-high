package io.github.maelmbange.thighhigh.share

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.download.DownloadStatus
import io.github.maelmbange.thighhigh.download.Downloader
import io.github.maelmbange.thighhigh.library.FAVORITES_ID
import io.github.maelmbange.thighhigh.library.PlaylistStore
import io.github.maelmbange.thighhigh.library.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

/** A device paired for sharing (both sides remember each other). */
data class ShareDevice(val id: String, val name: String, val os: String, val autoAccept: Boolean) {
    /** What it announces as `id` on the network. */
    val shortId: String get() = id.take(16)
}

/** A device that can receive tracks, seen on the network. */
data class NearbyDevice(
    /** The service name, unique on the network. */
    val key: String,
    val name: String,
    val hosts: String,
    val port: Int,
    val id: String,
    val os: String,
    /** In pairing mode: a code will be asked. */
    val pairing: Boolean,
    val relay: Boolean,
    val compatible: Boolean,
)

/** What is about to be sent: one track, a selection, or a playlist (only that one sends its name). */
data class SendRequest(
    val tracks: List<Track>,
    /** The playlist's name, sent with it ("Envoyer la playlist"). */
    val playlist: String? = null,
    /** Several tracks picked by hand. */
    val selection: Boolean = false,
) {
    val bytes: Long by lazy { tracks.sumOf { t -> t.path?.let { File(it).length() } ?: 0L } }
}

/** Where a transfer stands, on either side. */
data class TransferProgress(
    val index: Int,
    val filesDone: Int,
    val files: Int,
    val bytesDone: Long,
    val bytes: Long,
    val title: String,
)

sealed interface SendUi {
    val request: SendRequest

    /**
     * The "Envoyer vers…" sheet; [error] under its header after a failed try.
     * [fromSwipe]: opened by a swipe with no default device (the one picked becomes it).
     */
    data class Picking(override val request: SendRequest, val error: String? = null, val fromSwipe: Boolean = false) : SendUi
    data class Connecting(override val request: SendRequest, val device: NearbyDevice) : SendUi
    /** [progress] is null while the other device's owner hasn't answered. */
    data class Sending(override val request: SendRequest, val device: String, val progress: TransferProgress? = null) : SendUi
    data class Sent(override val request: SendRequest, val device: String, val sent: Int, val already: Int, val failed: Int) : SendUi
}

/** A track of an incoming offer. */
data class IncomingTrack(
    val title: String,
    val artist: String,
    val album: String,
    val size: Long,
    val durationMs: Long,
    /** Already in the library: won't be sent. */
    val have: Boolean,
)

/** An offer from a paired device, waiting for an answer (or auto-accepted). */
data class Incoming(
    val id: Long,
    val from: ShareDevice,
    val playlist: String?,
    val tracks: List<IncomingTrack>,
    val bytes: Long,
    val needsAnswer: Boolean,
    /** When the prompt gives up (elapsedRealtime-free: wall clock ms). */
    val deadline: Long,
    /** Covers of the first tracks, as sent. */
    val covers: List<Bitmap?> = emptyList(),
) {
    val toReceive: Int get() = tracks.count { !it.have }
    val already: Int get() = tracks.count { it.have }
}

/** "<Nom> te demande de télécharger <url>". */
data class RelayPrompt(val id: Long, val from: ShareDevice, val url: String, val deadline: Long)

sealed interface ReceiveUi {
    data class Receiving(val offer: Incoming, val progress: TransferProgress? = null) : ReceiveUi
    data class Received(
        val from: String,
        val received: Int,
        val already: Int,
        val failed: Int,
        val cancelled: Boolean,
        val error: String?,
        val playlist: String?,
        val playlistId: String?,
        val trackIds: List<Long>,
    ) : ReceiveUi
}

/** Pairing mode, on this phone: the code to show and the time left. */
data class PairingUi(val code: String, val secondsLeft: Int)

/** "<Nom> veut s'associer à cet appareil": the code both screens show. */
data class PairRequest(val id: Long, val name: String, val os: String, val code: String, val deadline: Long)

/** Pairing with a nearby device, from Appareils (this phone asks). */
sealed interface PairUi {
    val device: NearbyDevice

    /** "Envoyer une demande" or "J'ai un code". */
    data class Ways(override val device: NearbyDevice) : PairUi
    data class Connecting(override val device: NearbyDevice) : PairUi
    /** "Vérifie que <Nom> affiche ce code" [Annuler] [Confirmer]. */
    data class Compare(override val device: NearbyDevice, val code: String, val deadline: Long) : PairUi
    /** Confirmed here; the other owner hasn't answered yet. */
    data class Waiting(override val device: NearbyDevice, val code: String, val deadline: Long) : PairUi
    /** The code shown on the other device (pairing mode). */
    data class Code(override val device: NearbyDevice, val error: String? = null) : PairUi
    data class Failed(override val device: NearbyDevice, val message: String) : PairUi
}

/** A short note above the mini player (never modal): sending by swipe, receiving. */
data class ShareSnack(
    val text: String,
    val lead: Lead,
    val action: Action? = null,
    /** A track whose cover leads it ([Lead.Thumb]). */
    val thumb: Long? = null,
) {
    enum class Lead { Spinner, Check, Error, Thumb }
    enum class Action { CancelSend, CancelReceive, See }
}

/**
 * Sharing tracks with paired devices (docs/share.md): receiving while the
 * app process lives, sending from a track, a selection or a playlist,
 * pairing, and downloading links for an iPhone (relais). The Rust core does
 * the protocol; this class announces and finds devices with NsdManager and
 * files received tracks in Music/thigh-high through MediaStore.
 */
class ShareController(
    context: Context,
    private val scope: CoroutineScope,
    private val downloader: Downloader,
    private val playlists: PlaylistStore,
    /** The name other devices see (the same as for the broadcast). */
    val deviceName: String,
) {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    /** Same key and folder as the broadcast: one identity per device. */
    private val dir = File(app.filesDir, "cast").apply { mkdirs() }.path
    /** Received files wait here until they are filed in Music/thigh-high. */
    private val inbox = File(app.filesDir, "share-inbox").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("share", Context.MODE_PRIVATE)
    private val notifier = ShareNotifier(app)

    /** Set by the activity: prompts show as a notification when it isn't on screen. */
    @Volatile var foreground = false
        set(value) {
            field = value
            if (value) {
                notifier.cancelPrompt()
                // Devices are looked for while the app is on screen: the swipe
                // needs to know at once whether the default device is there.
                startBrowsing()
            } else {
                stopBrowsing()
                _prompt.value?.let(notifier::showPrompt)
                _pairRequest.value?.let(notifier::showPairRequest)
                _relayPrompt.value?.let(notifier::showRelayPrompt)
            }
        }

    /** The library, for the paths of tracks already here and duplicates. */
    @Volatile private var library: List<Track> = emptyList()

    private var host = 0L
    private val hostLock = Any()

    private val _receiving = MutableStateFlow(prefs.getBoolean(RECEIVE_KEY, true))
    /** "Recevoir des morceaux": Mes appareils (true) or Désactivé. */
    val receiving: StateFlow<Boolean> = _receiving.asStateFlow()

    private val _devices = MutableStateFlow<List<ShareDevice>>(emptyList())
    val devices: StateFlow<List<ShareDevice>> = _devices.asStateFlow()

    private val _nearby = MutableStateFlow<List<NearbyDevice>>(emptyList())
    /** Devices seen on the Wi-Fi, while the app is on screen. */
    val nearby: StateFlow<List<NearbyDevice>> = _nearby.asStateFlow()

    private val _send = MutableStateFlow<SendUi?>(null)
    val send: StateFlow<SendUi?> = _send.asStateFlow()

    private val _prompt = MutableStateFlow<Incoming?>(null)
    val prompt: StateFlow<Incoming?> = _prompt.asStateFlow()

    private val _relayPrompt = MutableStateFlow<RelayPrompt?>(null)
    val relayPrompt: StateFlow<RelayPrompt?> = _relayPrompt.asStateFlow()

    private val _receive = MutableStateFlow<ReceiveUi?>(null)
    val receive: StateFlow<ReceiveUi?> = _receive.asStateFlow()

    private val _pairing = MutableStateFlow<PairingUi?>(null)
    val pairing: StateFlow<PairingUi?> = _pairing.asStateFlow()

    private val _pairRequest = MutableStateFlow<PairRequest?>(null)
    /** A device asks to pair with this phone. */
    val pairRequest: StateFlow<PairRequest?> = _pairRequest.asStateFlow()

    private val _pair = MutableStateFlow<PairUi?>(null)
    /** This phone asks a nearby device to pair (Appareils). */
    val pair: StateFlow<PairUi?> = _pair.asStateFlow()

    private val _defaultDevice = MutableStateFlow(prefs.getString(DEFAULT_KEY, null))
    /** The default device's short id: the last one sent to, or the one starred. */
    val defaultDevice: StateFlow<String?> = _defaultDevice.asStateFlow()

    private val _snack = MutableStateFlow<ShareSnack?>(null)
    val snack: StateFlow<ShareSnack?> = _snack.asStateFlow()
    private var snackJob: Job? = null

    /** Tracks sent by a swipe, one after the other. */
    private val quick = kotlinx.coroutines.channels.Channel<Track>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    init {
        ShareActionReceiver.onAnswer = { id, accept -> answer(id, accept, false) }
        scope.launch { for (track in quick) quickSend(track) }
    }

    /** Starts receiving; called once the app opens. */
    fun start() {
        if (host != 0L) return
        scope.launch(Dispatchers.IO) {
            val handle = runCatching { ShareNative.hostStart(dir, deviceName, inbox.path, true) }
                .onFailure { Log.e(TAG, "share host failed to start", it) }
                .getOrNull() ?: return@launch
            synchronized(hostLock) { host = handle }
            ShareNative.hostSetEnabled(handle, _receiving.value)
            pushKnown()
            refreshDevices()
            withContext(Dispatchers.Main) { announce() }
            events(handle)
        }
    }

    fun setLibrary(tracks: List<Track>) {
        library = tracks
        scope.launch(Dispatchers.IO) { pushKnown() }
    }

    private fun pushKnown() {
        val handle = host.takeIf { it != 0L } ?: return
        val lines = library.mapNotNull { t ->
            val path = t.path ?: return@mapNotNull null
            listOf(path, (t.duration?.inWholeMilliseconds ?: 0L).toString(), t.title, t.artist.orEmpty())
                .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
        }.joinToString("\n")
        ShareNative.hostSetKnown(handle, lines)
    }

    // -------------------------------------------------------------- Appareils

    fun setReceiving(on: Boolean) {
        _receiving.value = on
        prefs.edit().putBoolean(RECEIVE_KEY, on).apply()
        host.takeIf { it != 0L }?.let { ShareNative.hostSetEnabled(it, on) }
        announce()
    }

    fun setAutoAccept(device: ShareDevice, on: Boolean) {
        val handle = host.takeIf { it != 0L } ?: return
        runCatching { ShareNative.hostSetAutoAccept(handle, device.id, on) }
        refreshDevices()
    }

    fun forget(device: ShareDevice) {
        val handle = host.takeIf { it != 0L } ?: return
        runCatching { ShareNative.hostForget(handle, device.id) }
        if (_defaultDevice.value == device.shortId) setDefault(null)
        refreshDevices()
    }

    /** "Appareil par défaut" (the star), or the device just sent to. */
    fun setDefault(shortId: String?) {
        _defaultDevice.value = shortId
        prefs.edit().putString(DEFAULT_KEY, shortId).apply()
    }

    private fun refreshDevices() {
        val handle = host.takeIf { it != 0L } ?: return
        _devices.value = parseDevices(ShareNative.hostDevices(handle))
    }

    private var pairingJob: Job? = null

    /** "Associer un appareil": shows the code for 2 minutes, announced with pair=1. */
    fun openPairing() {
        val handle = host.takeIf { it != 0L } ?: return
        val code = ShareNative.hostOpenPairing(handle)
        _pairing.value = PairingUi(code, PAIRING_SECONDS)
        announce()
        pairingJob?.cancel()
        pairingJob = scope.launch {
            while (isActive) {
                delay(1000)
                val state = ShareNative.hostPairing(handle)
                if (state == null) {
                    closePairingUi()
                    break
                }
                val (c, left) = state.split('\t').let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
                _pairing.value = PairingUi(c, left)
            }
        }
    }

    fun closePairing() {
        host.takeIf { it != 0L }?.let { ShareNative.hostClosePairing(it) }
        closePairingUi()
    }

    private fun closePairingUi() {
        pairingJob?.cancel()
        pairingJob = null
        if (_pairing.value != null) {
            _pairing.value = null
            announce()
        }
    }

    // ---------------------------------------------------------- Announcing

    private var registration: NsdManager.RegistrationListener? = null

    /** Announced while receiving is on; pair=1 while pairing mode is open. */
    private fun announce() {
        unannounce()
        val handle = host.takeIf { it != 0L } ?: return
        // Désactivé: nobody sees this phone (docs/share.md).
        if (!_receiving.value) return
        val info = NsdServiceInfo().apply {
            serviceName = deviceName
            serviceType = ShareNative.SERVICE_TYPE
            port = ShareNative.hostPort(handle)
            setAttribute("v", ShareNative.protocol().toString())
            setAttribute("id", ShareNative.hostId(handle))
            setAttribute("os", "android")
            setAttribute("pair", if (_pairing.value != null) "1" else "0")
            setAttribute("relay", "1")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {
                Log.w(TAG, "share announce failed: $error")
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun unannounce() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
    }

    // ------------------------------------------------------------- Finding

    private var discovery: NsdManager.DiscoveryListener? = null
    private val found = LinkedHashMap<String, NearbyDevice>()
    private val toResolve = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var ownId: String? = null

    private fun startBrowsing() {
        stopBrowsing()
        found.clear()
        _nearby.value = emptyList()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) = scope.launch { queueResolve(info) }.let {}
            override fun onServiceLost(info: NsdServiceInfo) = scope.launch {
                found.remove(info.serviceName)
                publishFound()
            }.let {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discovery = listener
        runCatching { nsd.discoverServices(ShareNative.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun stopBrowsing() {
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        toResolve.clear()
    }

    private fun queueResolve(info: NsdServiceInfo) {
        toResolve.addLast(info)
        if (!resolving) resolveNext()
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = toResolve.removeFirstOrNull()
        if (next == null || discovery == null) {
            resolving = false
            return
        }
        resolving = true
        val listener = object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) = scope.launch {
                resolved(info)
                resolveNext()
            }.let {}
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = scope.launch { resolveNext() }.let {}
        }
        runCatching { nsd.resolveService(next, listener) }.onFailure { resolveNext() }
    }

    @Suppress("DEPRECATION")
    private fun resolved(info: NsdServiceInfo) {
        if (discovery == null) return
        fun attr(key: String) = info.attributes[key]?.toString(Charsets.UTF_8)
        val id = attr("id").orEmpty()
        if (ownId == null) ownId = host.takeIf { it != 0L }?.let { ShareNative.hostId(it) }
        // This phone's own announcement.
        if (id.isNotEmpty() && id == ownId) return
        // Every IPv4 address it announced, tried in turn.
        val all = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.filterIsInstance<Inet4Address>() else emptyList()
        val hosts = all.mapNotNull { it.hostAddress }.ifEmpty { listOfNotNull(info.host?.hostAddress) }
            .joinToString(",").ifEmpty { return }
        found[info.serviceName] = NearbyDevice(
            key = info.serviceName,
            name = info.serviceName,
            hosts = hosts,
            port = info.port,
            id = id,
            os = attr("os") ?: "pc",
            pairing = attr("pair") == "1",
            relay = attr("relay") == "1",
            compatible = attr("v") == ShareNative.protocol().toString(),
        )
        publishFound()
    }

    private fun publishFound() {
        _nearby.value = found.values.sortedBy { it.name.lowercase() }
    }

    // -------------------------------------------------------------- Sending

    /** The connection waiting for its code; a running call owns its handle and frees it itself. */
    private var outgoing = 0L
    /** Bumped by every new try or Annuler: a call that comes back from another try just cleans up. */
    private var attempt = 0
    /** A blocking call (connect, pairing, transfer) is running. */
    private var busy = false

    /** Opens the "Envoyer vers…" sheet. */
    fun pick(request: SendRequest, fromSwipe: Boolean = false) {
        if (request.tracks.isEmpty()) return
        cancelSend()
        refreshDevices()
        _send.value = SendUi.Picking(request, fromSwipe = fromSwipe)
    }

    /** Paired devices seen now (the only ones Envoyer vers… lists). */
    fun pairedNearby(nearby: List<NearbyDevice> = _nearby.value, devices: List<ShareDevice> = _devices.value): List<NearbyDevice> {
        val paired = devices.mapTo(HashSet()) { it.shortId }
        return nearby.filter { it.id in paired }
    }

    fun sendTo(device: NearbyDevice) {
        val request = _send.value?.request ?: return
        if (busy) return
        if (!device.compatible) {
            _send.value = SendUi.Picking(request, errorText("protocol", device.name))
            return
        }
        // Any way of sending makes it the default device (docs/share.md, Envoi rapide).
        setDefault(device.id)
        val mine = ++attempt
        _send.value = SendUi.Connecting(request, device)
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName, ShareNative.INTENT_SEND) }
            }
            busy = false
            val handle = result.getOrElse { err ->
                if (attempt == mine) {
                    _send.value = SendUi.Picking(request, errorText(ShareNative.errorKind(err.message), device.name, ShareNative.errorMessage(err.message)))
                }
                return@launch
            }
            if (attempt != mine) {
                closeOutgoing(handle)
                return@launch
            }
            if (ShareNative.sendStage(handle) != ShareNative.STAGE_READY) {
                // It forgot this phone: pairing happens on Appareils only (v1.3).
                closeOutgoing(handle)
                _send.value = SendUi.Picking(request, errorText("not_paired", device.name))
            } else {
                transfer(handle, request, device.name, mine)
            }
        }
    }

    private suspend fun transfer(handle: Long, request: SendRequest, name: String, mine: Int) {
        _send.value = SendUi.Sending(request, name)
        outgoing = handle
        busy = true
        val (lines, covers) = withContext(Dispatchers.IO) { offerOf(request) }
        val poll = scope.launch {
            while (isActive) {
                delay(250)
                val text = ShareNative.sendProgress(handle) ?: continue
                val progress = parseProgress(text.split('\t')) ?: continue
                if (attempt == mine) _send.update { if (it is SendUi.Sending) it.copy(progress = progress) else it }
            }
        }
        val result = withContext(Dispatchers.IO) {
            runCatching { ShareNative.sendTracks(handle, request.playlist, lines, covers) }
        }
        poll.cancel()
        busy = false
        if (outgoing == handle) outgoing = 0L
        closeOutgoing(handle)
        if (attempt != mine) return
        result.onSuccess { text ->
            val f = text.split('\t')
            _send.value = SendUi.Sent(request, name, f[0].toIntOrNull() ?: 0, f.getOrNull(1)?.toIntOrNull() ?: 0, f.getOrNull(2)?.toIntOrNull() ?: 0)
        }.onFailure { err ->
            val kind = ShareNative.errorKind(err.message)
            _send.value = SendUi.Picking(request, errorText(kind, name, ShareNative.errorMessage(err.message)))
        }
    }

    /** The tracks as the core takes them (one per line) and the first covers. */
    private fun offerOf(request: SendRequest): Pair<String, Array<ByteArray?>> {
        val lines = request.tracks.joinToString("\n") { t ->
            listOf(t.path.orEmpty(), (t.duration?.inWholeMilliseconds ?: 0L).toString(), t.title, t.artist.orEmpty(), t.album.orEmpty())
                .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
        }
        val covers = request.tracks.mapIndexed { i, t -> if (i < COVERS_SENT) coverOf(t) else null }.toTypedArray()
        return lines to covers
    }

    /** Annuler, or the sheet closed: stops whatever runs. */
    fun cancelSend() {
        attempt++
        val handle = outgoing
        outgoing = 0L
        if (handle != 0L) {
            // Unblocks a running transfer, which then frees its handle itself.
            ShareNative.sendClose(handle)
            if (!busy) closeOutgoing(handle)
        }
        _send.value = null
    }

    // ---------------------------------------------------------- Envoi rapide

    /** The connection of the swipe being sent, to cut it with Annuler. */
    @Volatile private var quickHandle = 0L

    /**
     * A track swiped to the right: sent at once to the default device, with
     * a snackbar; with no default device here, Envoyer vers… opens.
     */
    fun swipeSend(track: Track) {
        val device = defaultNearby()
        if (device == null) {
            pick(SendRequest(listOf(track)), fromSwipe = true)
            return
        }
        quick.trySend(track)
    }

    /** The default device, if it's on the Wi-Fi now. */
    fun defaultNearby(): NearbyDevice? {
        val id = _defaultDevice.value ?: return null
        return pairedNearby().firstOrNull { it.id == id && it.compatible }
    }

    private suspend fun quickSend(track: Track) {
        val device = defaultNearby()
        if (device == null) {
            withContext(Dispatchers.Main) { pick(SendRequest(listOf(track)), fromSwipe = true) }
            return
        }
        val name = device.name
        showSnack(ShareSnack(app.getString(R.string.share_snack_sending, name), ShareSnack.Lead.Spinner, ShareSnack.Action.CancelSend), sticky = true)
        val handle = withContext(Dispatchers.IO) {
            runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName, ShareNative.INTENT_SEND) }
        }.getOrElse { err ->
            showSnack(ShareSnack(errorText(ShareNative.errorKind(err.message), name, ShareNative.errorMessage(err.message)), ShareSnack.Lead.Error))
            return
        }
        if (ShareNative.sendStage(handle) != ShareNative.STAGE_READY) {
            closeOutgoing(handle)
            showSnack(ShareSnack(errorText("not_paired", name), ShareSnack.Lead.Error))
            return
        }
        quickHandle = handle
        val request = SendRequest(listOf(track))
        val (lines, covers) = withContext(Dispatchers.IO) { offerOf(request) }
        // No progress yet a moment after the offer: the other owner is asked.
        val poll = scope.launch {
            var waited = 0
            var waiting = false
            while (isActive) {
                delay(250)
                waited += 250
                val started = ShareNative.sendProgress(handle) != null
                if (!started && !waiting && waited >= 1500) {
                    waiting = true
                    showSnack(ShareSnack(app.getString(R.string.share_snack_waiting, name), ShareSnack.Lead.Spinner, ShareSnack.Action.CancelSend), sticky = true)
                } else if (started && waiting) {
                    waiting = false
                    showSnack(ShareSnack(app.getString(R.string.share_snack_sending, name), ShareSnack.Lead.Spinner, ShareSnack.Action.CancelSend), sticky = true)
                }
            }
        }
        val result = withContext(Dispatchers.IO) { runCatching { ShareNative.sendTracks(handle, null, lines, covers) } }
        poll.cancel()
        quickHandle = 0L
        closeOutgoing(handle)
        result.onSuccess { text ->
            val f = text.split('\t')
            val sent = f[0].toIntOrNull() ?: 0
            val already = f.getOrNull(1)?.toIntOrNull() ?: 0
            val failed = f.getOrNull(2)?.toIntOrNull() ?: 0
            when {
                sent > 0 -> showSnack(ShareSnack(app.getString(R.string.share_snack_sent, track.title, name), ShareSnack.Lead.Check))
                already > 0 -> showSnack(ShareSnack(app.getString(R.string.share_snack_already, name), ShareSnack.Lead.Check))
                failed > 0 -> showSnack(ShareSnack(errorText("io", name), ShareSnack.Lead.Error))
                else -> showSnack(ShareSnack(errorText("cancelled", name), ShareSnack.Lead.Error))
            }
        }.onFailure { err ->
            showSnack(ShareSnack(errorText(ShareNative.errorKind(err.message), name, ShareNative.errorMessage(err.message)), ShareSnack.Lead.Error))
        }
    }

    /** Annuler on the swipe's snackbar. */
    fun cancelQuickSend() {
        quickHandle.takeIf { it != 0L }?.let { ShareNative.sendClose(it) }
    }

    /** Shows [snack]; one that isn't [sticky] goes after a few seconds. */
    private fun showSnack(snack: ShareSnack?, sticky: Boolean = false) {
        snackJob?.cancel()
        _snack.value = snack
        if (snack != null && !sticky) {
            snackJob = scope.launch {
                delay(SNACK_MS)
                if (_snack.value === snack) _snack.value = null
            }
        }
    }

    fun dismissSnack() = showSnack(null)

    // ------------------------------------------------------- Associer (Appareils)

    /** The connection of the pairing under way; a running call owns it and frees it itself. */
    private var pairHandle = 0L
    private var pairAttempt = 0
    private var pairBusy = false

    /** "Associer" on a nearby device: the two ways. */
    fun pairWays(device: NearbyDevice) {
        cancelPair()
        _pair.value = if (device.compatible) PairUi.Ways(device) else PairUi.Failed(device, errorText("protocol", device.name))
    }

    /** "Envoyer une demande": both screens show the same code. */
    fun requestPairing() = connectForPairing(ShareNative.INTENT_PAIR)

    /**
     * "J'ai un code": the other device shows its code (pairing mode). Also
     * a Pair connection: the core answers NeedCode then, else Compare.
     */
    fun pairWithCode() = connectForPairing(ShareNative.INTENT_PAIR)

    private fun connectForPairing(intent: Int) {
        val device = _pair.value?.device ?: return
        if (pairBusy) return
        val mine = ++pairAttempt
        _pair.value = PairUi.Connecting(device)
        pairBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName, intent) }
            }
            pairBusy = false
            val handle = result.getOrElse { err ->
                if (pairAttempt == mine) _pair.value = PairUi.Failed(device, errorText(ShareNative.errorKind(err.message), device.name))
                return@launch
            }
            if (pairAttempt != mine) {
                closeOutgoing(handle)
                return@launch
            }
            when (ShareNative.sendStage(handle)) {
                ShareNative.STAGE_COMPARE -> {
                    pairHandle = handle
                    val code = ShareNative.sendCompareCode(handle).orEmpty()
                    _pair.value = PairUi.Compare(device, code, System.currentTimeMillis() + CONSENT_MS)
                    watchComparison(handle, mine, device)
                }
                ShareNative.STAGE_CODE -> {
                    pairHandle = handle
                    _pair.value = PairUi.Code(device)
                }
                else -> {
                    // Already paired both ways.
                    closeOutgoing(handle)
                    pairedWith(device)
                }
            }
        }
    }

    /** While the code is shown: a refusal (or a departure) shows at once. */
    private fun watchComparison(handle: Long, mine: Int, device: NearbyDevice) = scope.launch {
        while (isActive && pairAttempt == mine && !pairBusy && pairHandle == handle) {
            val ended = ShareNative.sendCompareEnded(handle)
            if (ended != null) {
                pairHandle = 0L
                closeOutgoing(handle)
                val kind = ShareNative.errorKind(ended)
                _pair.value = PairUi.Failed(
                    device,
                    if (kind == "declined") app.getString(R.string.share_pair_declined, device.name) else errorText(kind, device.name),
                )
                break
            }
            delay(300)
        }
    }

    /** "Confirmer": the same code shows on both screens. */
    fun confirmPairing() {
        val state = _pair.value as? PairUi.Compare ?: return
        val handle = pairHandle.takeIf { it != 0L } ?: return
        if (pairBusy) return
        val mine = ++pairAttempt
        _pair.value = PairUi.Waiting(state.device, state.code, state.deadline)
        pairBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ShareNative.sendConfirm(handle) } }
            pairBusy = false
            if (pairHandle == handle) pairHandle = 0L
            closeOutgoing(handle)
            if (pairAttempt != mine) return@launch
            result.onSuccess { pairedWith(state.device) }.onFailure { err ->
                val kind = ShareNative.errorKind(err.message)
                _pair.value = PairUi.Failed(
                    state.device,
                    if (kind == "declined") app.getString(R.string.share_pair_declined, state.device.name) else errorText(kind, state.device.name),
                )
            }
        }
    }

    /** The code typed for a device in pairing mode. */
    fun submitPairCode(code: String) {
        val state = _pair.value as? PairUi.Code ?: return
        if (pairBusy) return
        val device = state.device
        val mine = ++pairAttempt
        _pair.value = PairUi.Connecting(device)
        var handle = pairHandle
        pairBusy = true
        scope.launch {
            // A wrong code spends the connection: connect again for the next try.
            if (handle == 0L) {
                handle = withContext(Dispatchers.IO) {
                    runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName, ShareNative.INTENT_PAIR) }
                }.getOrElse { err ->
                    pairBusy = false
                    if (pairAttempt == mine) _pair.value = PairUi.Failed(device, errorText(ShareNative.errorKind(err.message), device.name))
                    return@launch
                }
                if (pairAttempt != mine) {
                    pairBusy = false
                    closeOutgoing(handle)
                    return@launch
                }
                val stage = ShareNative.sendStage(handle)
                if (stage != ShareNative.STAGE_CODE) {
                    pairBusy = false
                    closeOutgoing(handle)
                    if (stage == ShareNative.STAGE_READY) pairedWith(device)
                    else _pair.value = PairUi.Failed(device, errorText("not_paired", device.name))
                    return@launch
                }
                pairHandle = handle
            }
            val paired = withContext(Dispatchers.IO) { runCatching { ShareNative.sendPair(handle, code) } }
            pairBusy = false
            if (pairHandle == handle) pairHandle = 0L
            closeOutgoing(handle)
            if (pairAttempt != mine) return@launch
            paired.onSuccess { pairedWith(device) }.onFailure { err ->
                when (val kind = ShareNative.errorKind(err.message)) {
                    "wrong_code", "code_changed" -> _pair.value = PairUi.Code(device, errorText(kind, device.name))
                    else -> _pair.value = PairUi.Failed(device, errorText(kind, device.name))
                }
            }
        }
    }

    private fun pairedWith(device: NearbyDevice) {
        refreshDevices()
        _pair.value = null
        showSnack(ShareSnack(app.getString(R.string.share_snack_paired, device.name), ShareSnack.Lead.Check))
    }

    /** Annuler, or the sheet closed. */
    fun cancelPair() {
        pairAttempt++
        val handle = pairHandle
        pairHandle = 0L
        if (handle != 0L) {
            ShareNative.sendClose(handle)
            if (!pairBusy) closeOutgoing(handle)
        }
        _pair.value = null
    }

    private fun closeOutgoing(handle: Long) {
        scope.launch(Dispatchers.IO) {
            ShareNative.sendClose(handle)
            ShareNative.sendFree(handle)
        }
    }

    /** A small JPEG of the track's cover, for the other device's prompt. */
    private fun coverOf(track: Track): ByteArray? = try {
        val bitmap = if (Build.VERSION.SDK_INT >= 29) {
            app.contentResolver.loadThumbnail(track.uri, android.util.Size(COVER_SIZE, COVER_SIZE), null)
        } else null
        bitmap?.let(::smallJpeg)
    } catch (_: Exception) {
        null
    }

    private fun smallJpeg(bitmap: Bitmap): ByteArray {
        val scale = min(1f, COVER_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height))
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        } else bitmap
        return ByteArrayOutputStream().use {
            small.compress(Bitmap.CompressFormat.JPEG, 80, it)
            it.toByteArray()
        }
    }

    // ------------------------------------------------------------ Receiving

    fun answer(id: Long, accept: Boolean, always: Boolean) {
        val handle = host.takeIf { it != 0L } ?: return
        ShareNative.hostAnswer(handle, id, accept, always)
        if (_prompt.value?.id == id) {
            val offer = _prompt.value!!
            _prompt.value = null
            notifier.cancelPrompt()
            if (accept) startReceiving(offer)
        }
        _pairRequest.value?.takeIf { it.id == id }?.let { ask ->
            _pairRequest.value = null
            notifier.cancelPrompt()
            // Paired once the other owner confirms too; until then it may still give up.
            if (accept) pairAccepted = ask
        }
        if (_relayPrompt.value?.id == id) {
            _relayPrompt.value = null
            notifier.cancelPrompt()
        }
        if (always) refreshDevices()
    }

    /** A pairing request accepted here, the other owner not confirmed yet. */
    private var pairAccepted: PairRequest? = null

    /** The transfer coming in now: shown in the snackbar, never in a sheet (v1.3). */
    private var incoming: Incoming? = null
    /** The last result, for the snackbar's Voir. */
    private var lastReceived: ReceiveUi.Received? = null

    private fun startReceiving(offer: Incoming) {
        incoming = offer
        receivingSnack(offer, null)
    }

    private fun receivingSnack(offer: Incoming, progress: TransferProgress?) {
        val total = progress?.files ?: offer.toReceive
        val done = ((progress?.filesDone ?: 0) + 1).coerceAtMost(total.coerceAtLeast(1))
        showSnack(
            ShareSnack(app.getString(R.string.share_snack_receiving, offer.from.name, done, total), ShareSnack.Lead.Spinner, ShareSnack.Action.CancelReceive),
            sticky = true,
        )
    }

    /** Annuler on the receiving snackbar. */
    fun cancelReceive() {
        val offer = incoming ?: return
        host.takeIf { it != 0L }?.let { ShareNative.hostCancel(it, offer.id) }
    }

    /** Voir: the summary of the last reception. */
    fun seeReceived() {
        lastReceived?.let { _receive.value = it }
        dismissSnack()
    }

    fun dismissReceive() {
        if (_receive.value is ReceiveUi.Received) _receive.value = null
    }

    /** Tracks of an offer filed in Music/thigh-high so far: index → MediaStore id. */
    private val received = HashMap<Long, HashMap<Int, Long>>()

    private suspend fun events(handle: Long) {
        while (scope.isActive) {
            val text = ShareNative.hostWaitEvent(handle, 1000) ?: continue
            try {
                event(handle, text)
            } catch (e: Exception) {
                Log.e(TAG, "share event failed: ${text.lineSequence().first()}", e)
            }
        }
    }

    private suspend fun event(handle: Long, text: String) {
        val lines = text.split('\n')
        val f = lines[0].split('\t')
        when (f[0]) {
            "paired" -> {
                pairAccepted?.let { ask ->
                    pairAccepted = null
                    showSnack(ShareSnack(app.getString(R.string.share_snack_paired, ask.name), ShareSnack.Lead.Check))
                }
                refreshDevices()
                withContext(Dispatchers.Main) { closePairingUi() }
            }
            "pairing_closed" -> withContext(Dispatchers.Main) { closePairingUi() }
            "offer" -> {
                val id = f[1].toLong()
                val needs = f[2] == "1"
                val playlist = if (f[4] == "1") f[5] else null
                val from = deviceAt(f, 6)
                val tracks = lines.drop(1).filter { it.isNotEmpty() }.map { line ->
                    val t = line.split('\t')
                    IncomingTrack(
                        have = t[0] == "1",
                        size = t[1].toLongOrNull() ?: 0L,
                        durationMs = t[2].toLongOrNull() ?: 0L,
                        title = t.getOrElse(3) { "" },
                        artist = t.getOrElse(4) { "" },
                        album = t.getOrElse(5) { "" },
                    )
                }
                val covers = (0 until min(tracks.size, PROMPT_COVERS)).map { i ->
                    ShareNative.hostOfferCover(handle, id, i)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                }
                val offer = Incoming(id, from, playlist, tracks, f[3].toLongOrNull() ?: 0L, needs, System.currentTimeMillis() + CONSENT_MS, covers)
                received[id] = HashMap()
                if (needs) {
                    _prompt.value = offer
                    if (!foreground) notifier.showPrompt(offer)
                } else {
                    startReceiving(offer)
                }
            }
            "prompt_closed" -> {
                val id = f[1].toLong()
                if (_prompt.value?.id == id) _prompt.value = null
                if (_relayPrompt.value?.id == id) _relayPrompt.value = null
                if (_pairRequest.value?.id == id) _pairRequest.value = null
                notifier.cancelPrompt()
                pairAccepted?.takeIf { it.id == id }?.let { ask ->
                    pairAccepted = null
                    showSnack(ShareSnack(app.getString(R.string.share_pair_not_confirmed, ask.name), ShareSnack.Lead.Error))
                }
            }
            "pair_request" -> {
                val ask = PairRequest(f[1].toLong(), f.getOrElse(4) { "?" }, f.getOrElse(2) { "pc" }, f.getOrElse(3) { "" }, System.currentTimeMillis() + CONSENT_MS)
                _pairRequest.value = ask
                if (!foreground) notifier.showPairRequest(ask)
            }
            "progress" -> {
                val id = f[1].toLong()
                val progress = parseProgress(f.drop(2)) ?: return
                incoming?.takeIf { it.id == id }?.let { receivingSnack(it, progress) }
            }
            "received" -> {
                val id = f[1].toLong()
                val index = f[2].toInt()
                val file = File(f[3])
                val trackId = runCatching { downloader.import(file) }
                    .onFailure { Log.e(TAG, "filing a received track failed", it) }
                    .getOrNull()
                file.delete()
                if (trackId != null) received.getOrPut(id) { HashMap() }[index] = trackId
            }
            "finished" -> {
                val id = f[1].toLong()
                val sent = f[2].toIntOrNull() ?: 0
                val already = f[3].toIntOrNull() ?: 0
                val failed = f[4].toIntOrNull() ?: 0
                val cancelled = f[5] == "1"
                val error = if (f[6] == "1") f[7] else null
                val playlist = if (f[8] == "1") f[9] else null
                val from = deviceAt(f, 10)
                val ids = received.remove(id).orEmpty()
                val byPath = library.associateBy { it.path }
                val trackIds = lines.drop(1).mapIndexedNotNull { i, path ->
                    ids[i] ?: path.takeIf { it.isNotEmpty() }?.let { byPath[it]?.id }
                }
                var playlistId: String? = null
                if (playlist != null && trackIds.isNotEmpty() && !cancelled) {
                    playlistId = withContext(Dispatchers.Main) {
                        val existing = playlists.playlists.value.firstOrNull { it.id != FAVORITES_ID && it.name.equals(playlist.trim(), ignoreCase = true) }
                        if (existing != null) {
                            playlists.add(existing.id, trackIds)
                            existing.id
                        } else {
                            playlists.create(playlist, trackIds).id
                        }
                    }
                }
                if (_prompt.value?.id == id) {
                    _prompt.value = null
                    notifier.cancelPrompt()
                }
                // Only a transfer that started is reported, in the snackbar; a
                // declined or unanswered offer just goes.
                val started = incoming?.id == id
                if (started) incoming = null
                if (started || sent > 0) {
                    val result = ReceiveUi.Received(from.name, sent, already, failed, cancelled, error, playlist, playlistId, trackIds)
                    lastReceived = result
                    showSnack(
                        when {
                            cancelled -> ShareSnack(app.getString(R.string.share_receive_cancelled), ShareSnack.Lead.Error)
                            sent == 0 && error != null -> ShareSnack(app.getString(R.string.share_snack_receive_failed, from.name), ShareSnack.Lead.Error)
                            else -> ShareSnack(
                                // N = received + already there (docs/share.md).
                                app.resources.getQuantityString(R.plurals.share_snack_received, sent + already, from.name, sent + already),
                                if (trackIds.isNotEmpty()) ShareSnack.Lead.Thumb else ShareSnack.Lead.Check,
                                ShareSnack.Action.See,
                                trackIds.firstOrNull(),
                            )
                        },
                    )
                }
            }
            "relay" -> {
                val id = f[1].toLong()
                if (f[2] == "1") {
                    val ask = RelayPrompt(id, deviceAt(f, 4), f[3], System.currentTimeMillis() + CONSENT_MS)
                    _relayPrompt.value = ask
                    if (!foreground) notifier.showRelayPrompt(ask)
                }
            }
            "relay_download" -> relay(handle, f[1].toLong(), f[2])
            "relay_finished" -> Unit
        }
    }

    /** Downloads a link for another device, then hands the track to the core to send back. */
    private fun relay(handle: Long, id: Long, url: String) {
        val job = downloader.startRelay(url)
        scope.launch {
            var lastPercent = -1
            val done = downloader.jobs.first { list ->
                val j = list.firstOrNull { it.id == job } ?: return@first false
                val percent = j.percent?.toInt() ?: 0
                if (percent != lastPercent) {
                    lastPercent = percent
                    ShareNative.hostRelayProgress(handle, id, percent)
                }
                !j.isActive || (j.status == DownloadStatus.Done) || j.status == DownloadStatus.Comparing
            }.first { it.id == job }
            val trackId = done.trackId ?: done.existing?.trackId
            if (trackId == null) {
                ShareNative.hostRelayFailed(handle, id, done.error ?: app.getString(R.string.share_relay_failed))
                return@launch
            }
            val track = withContext(Dispatchers.IO) { trackInfo(trackId) }
            if (track?.path == null) {
                ShareNative.hostRelayFailed(handle, id, app.getString(R.string.share_relay_failed))
                return@launch
            }
            val cover = withContext(Dispatchers.IO) { coverOf(track) }
            ShareNative.hostRelayDone(handle, id, track.path, track.title, track.artist, track.album, track.duration?.inWholeMilliseconds ?: 0L, cover)
        }
    }

    private fun trackInfo(id: Long): Track? {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA,
        )
        return app.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return null
            Track(
                id = id,
                title = c.getString(0).orEmpty(),
                artist = c.getString(1)?.takeIf { it != MediaStore.UNKNOWN_STRING },
                album = c.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING },
                genre = null,
                duration = c.getLong(3).takeIf { it > 0 }?.milliseconds,
                path = c.getString(4),
            )
        }
    }

    // --------------------------------------------------------------- Texts

    /** The sender's error, naming the other device (table of docs/share.md). */
    fun errorText(kind: String, device: String, message: String = ""): String = when (kind) {
        "not_paired" -> app.getString(R.string.share_err_not_paired, device)
        "wrong_code" -> app.getString(R.string.share_err_wrong_code)
        "code_changed" -> app.getString(R.string.share_err_code_changed, device)
        "busy" -> app.getString(R.string.share_err_busy, device)
        "disabled" -> app.getString(R.string.share_err_disabled, device)
        "declined" -> app.getString(R.string.share_err_declined, device)
        "timeout" -> app.getString(R.string.share_err_timeout, device)
        "cancelled" -> app.getString(R.string.share_err_cancelled)
        "failed" -> app.getString(R.string.share_err_failed, message)
        "too_large" -> app.getString(R.string.share_err_too_large)
        "protocol" -> app.getString(R.string.share_err_protocol, device)
        else -> app.getString(R.string.share_err_io, device)
    }

    private fun parseDevices(text: String): List<ShareDevice> = text.lines().filter { it.isNotBlank() }.mapNotNull { line ->
        val f = line.split('\t')
        if (f.size < 4) null else ShareDevice(f[0], f[3], f[1], f[2] == "1")
    }.sortedBy { it.name.lowercase() }

    /** A device's four fields (id, os, auto-accept, name) from [start]. */
    private fun deviceAt(f: List<String>, start: Int) = ShareDevice(
        id = f.getOrElse(start) { "" },
        os = f.getOrElse(start + 1) { "pc" },
        autoAccept = f.getOrNull(start + 2) == "1",
        name = f.getOrElse(start + 3) { "?" },
    )

    private fun parseProgress(f: List<String>): TransferProgress? {
        if (f.size < 5) return null
        return TransferProgress(
            index = f[0].toIntOrNull() ?: 0,
            filesDone = f[1].toIntOrNull() ?: 0,
            files = f[2].toIntOrNull() ?: 0,
            bytesDone = f[3].toLongOrNull() ?: 0L,
            bytes = f[4].toLongOrNull() ?: 0L,
            title = f.getOrElse(5) { "" },
        )
    }

    private companion object {
        const val TAG = "Share"
        const val RECEIVE_KEY = "receive"
        const val DEFAULT_KEY = "default"
        const val SNACK_MS = 4_000L
        const val PAIRING_SECONDS = 120
        const val CONSENT_MS = 60_000L
        const val COVER_SIZE = 160
        /** Covers sent with an offer: the prompt shows the first few. */
        const val COVERS_SENT = 12
        const val PROMPT_COVERS = 5
    }
}
