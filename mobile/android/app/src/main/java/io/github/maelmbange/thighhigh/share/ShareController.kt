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

    /** The "Envoyer vers…" sheet; [error] under its header after a failed try. */
    data class Picking(override val request: SendRequest, val error: String? = null) : SendUi
    data class Connecting(override val request: SendRequest, val device: NearbyDevice) : SendUi
    data class AskingCode(override val request: SendRequest, val device: NearbyDevice, val error: String? = null) : SendUi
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
            if (value) notifier.cancelPrompt()
            else _prompt.value?.let(notifier::showPrompt)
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
    /** While the "Envoyer vers…" sheet is open. */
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

    init {
        ShareActionReceiver.onAnswer = { id, accept -> answer(id, accept, false) }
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
        refreshDevices()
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
        ownId = host.takeIf { it != 0L }?.let { ShareNative.hostId(it) }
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
    fun pick(request: SendRequest) {
        if (request.tracks.isEmpty()) return
        cancelSend()
        refreshDevices()
        _send.value = SendUi.Picking(request)
        startBrowsing()
    }

    fun sendTo(device: NearbyDevice) {
        val request = _send.value?.request ?: return
        if (busy) return
        if (!device.compatible) {
            _send.value = SendUi.Picking(request, errorText("protocol", device.name))
            return
        }
        val mine = ++attempt
        _send.value = SendUi.Connecting(request, device)
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName) }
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
            if (ShareNative.sendNeedsCode(handle)) {
                outgoing = handle
                _send.value = SendUi.AskingCode(request, device)
            } else {
                transfer(handle, request, device.name, mine)
            }
        }
    }

    /** The code shown on the other device (pairing mode). */
    fun submitCode(code: String) {
        val state = _send.value as? SendUi.AskingCode ?: return
        if (busy) return
        val device = state.device
        val mine = ++attempt
        _send.value = SendUi.Connecting(state.request, device)
        var handle = outgoing
        busy = true
        scope.launch {
            // A wrong code spends the connection: connect again for the next try.
            if (handle == 0L) {
                handle = withContext(Dispatchers.IO) {
                    runCatching { ShareNative.sendConnect(dir, device.hosts, device.port, deviceName) }
                }.getOrElse { err ->
                    busy = false
                    if (attempt == mine) _send.value = SendUi.Picking(state.request, errorText(ShareNative.errorKind(err.message), device.name))
                    return@launch
                }
                if (attempt != mine) {
                    busy = false
                    closeOutgoing(handle)
                    return@launch
                }
                if (!ShareNative.sendNeedsCode(handle)) {
                    busy = false
                    transfer(handle, state.request, device.name, mine)
                    return@launch
                }
                outgoing = handle
            }
            // Kept in [outgoing] meanwhile, so Annuler can cut it.
            val paired = withContext(Dispatchers.IO) { runCatching { ShareNative.sendPair(handle, code) } }
            busy = false
            if (outgoing == handle) outgoing = 0L
            paired.onFailure { err ->
                closeOutgoing(handle)
                if (attempt != mine) return@launch
                when (val kind = ShareNative.errorKind(err.message)) {
                    "wrong_code", "code_changed" -> _send.value = SendUi.AskingCode(state.request, device, errorText(kind, device.name))
                    else -> _send.value = SendUi.Picking(state.request, errorText(kind, device.name))
                }
                return@launch
            }
            if (attempt != mine) {
                closeOutgoing(handle)
                return@launch
            }
            refreshDevices()
            transfer(handle, state.request, device.name, mine)
        }
    }

    private suspend fun transfer(handle: Long, request: SendRequest, name: String, mine: Int) {
        _send.value = SendUi.Sending(request, name)
        outgoing = handle
        busy = true
        val (lines, covers) = withContext(Dispatchers.IO) {
            val lines = request.tracks.joinToString("\n") { t ->
                listOf(t.path.orEmpty(), (t.duration?.inWholeMilliseconds ?: 0L).toString(), t.title, t.artist.orEmpty(), t.album.orEmpty())
                    .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
            }
            val covers = request.tracks.mapIndexed { i, t -> if (i < COVERS_SENT) coverOf(t) else null }.toTypedArray()
            lines to covers
        }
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
            stopBrowsing()
        }.onFailure { err ->
            val kind = ShareNative.errorKind(err.message)
            _send.value = SendUi.Picking(request, errorText(kind, name, ShareNative.errorMessage(err.message)))
        }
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
        stopBrowsing()
    }

    /** Back to the device list (from the code entry). */
    fun backToPicker() {
        val request = _send.value?.request ?: return
        attempt++
        val handle = outgoing
        outgoing = 0L
        if (handle != 0L && !busy) closeOutgoing(handle)
        _send.value = SendUi.Picking(request)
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
            if (accept) _receive.value = ReceiveUi.Receiving(offer)
        }
        if (_relayPrompt.value?.id == id) {
            _relayPrompt.value = null
            notifier.cancelPrompt()
        }
        if (always) refreshDevices()
    }

    /** Annuler on the receiving sheet. */
    fun cancelReceive() {
        val receiving = _receive.value as? ReceiveUi.Receiving ?: return
        host.takeIf { it != 0L }?.let { ShareNative.hostCancel(it, receiving.offer.id) }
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
                    _receive.value = ReceiveUi.Receiving(offer)
                }
            }
            "prompt_closed" -> {
                val id = f[1].toLong()
                if (_prompt.value?.id == id) _prompt.value = null
                if (_relayPrompt.value?.id == id) _relayPrompt.value = null
                notifier.cancelPrompt()
            }
            "progress" -> {
                val id = f[1].toLong()
                val progress = parseProgress(f.drop(2)) ?: return
                _receive.update { if (it is ReceiveUi.Receiving && it.offer.id == id) it.copy(progress = progress) else it }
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
                // Only a transfer that started is reported; a declined or unanswered offer just goes.
                val shown = _receive.value
                if ((shown is ReceiveUi.Receiving && shown.offer.id == id) || sent > 0) {
                    _receive.value = ReceiveUi.Received(from.name, sent, already, failed, cancelled, error, playlist, playlistId, trackIds)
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
        const val PAIRING_SECONDS = 120
        const val CONSENT_MS = 60_000L
        const val COVER_SIZE = 160
        /** Covers sent with an offer: the prompt shows the first few. */
        const val COVERS_SENT = 12
        const val PROMPT_COVERS = 5
    }
}
