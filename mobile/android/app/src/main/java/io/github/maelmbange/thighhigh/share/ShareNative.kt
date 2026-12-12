package io.github.maelmbange.thighhigh.share

/**
 * Sharing tracks between paired devices, from the Rust crate `crates/cast`
 * (module `share`, spec in docs/share.md), through the JNI bridge in
 * `crates/android/src/share.rs`: the same protocol as the terminal app and
 * the iPhone app.
 *
 * Handles are Rust objects: each one is freed exactly once, after its last
 * use ([hostStop], [sendFree]). Errors are thrown as "kind|message": see [errorKind].
 */
object ShareNative {
    init {
        System.loadLibrary("thigh_high_android")
    }

    // Receiving ("Recevoir des morceaux"), relaying, pairing mode.
    /** Received files land in [library] (the app's inbox, filed into Music/thigh-high afterwards). */
    @JvmStatic external fun hostStart(dir: String, name: String, library: String, relay: Boolean): Long
    @JvmStatic external fun hostStop(handle: Long)
    @JvmStatic external fun hostPort(handle: Long): Int
    /** First 16 hex digits of the key's fingerprint, announced as `id`. */
    @JvmStatic external fun hostId(handle: Long): String
    @JvmStatic external fun hostSetEnabled(handle: Long, on: Boolean)
    /** Opens pairing mode (2 minutes) and returns its code. */
    @JvmStatic external fun hostOpenPairing(handle: Long): String
    @JvmStatic external fun hostClosePairing(handle: Long)
    /** While pairing mode is open: the code, a tab, the seconds left. */
    @JvmStatic external fun hostPairing(handle: Long): String?
    /** Paired devices, one per line: id, os, auto-accept (0/1), name (tab apart). */
    @JvmStatic external fun hostDevices(handle: Long): String
    @JvmStatic external fun hostSetAutoAccept(handle: Long, id: String, on: Boolean)
    @JvmStatic external fun hostForget(handle: Long, id: String)
    /** The library, one track per line: path, duration (ms), title, artist (tab apart). */
    @JvmStatic external fun hostSetKnown(handle: Long, lines: String)
    @JvmStatic external fun hostAnswer(handle: Long, id: Long, accept: Boolean, always: Boolean)
    @JvmStatic external fun hostCancel(handle: Long, id: Long)
    @JvmStatic external fun hostRelayProgress(handle: Long, id: Long, percent: Int)
    @JvmStatic external fun hostRelayDone(
        handle: Long, id: Long, path: String, title: String, artist: String?, album: String?, durationMs: Long, cover: ByteArray?,
    )
    @JvmStatic external fun hostRelayFailed(handle: Long, id: Long, message: String)
    @JvmStatic external fun hostOfferCover(handle: Long, id: Long, index: Int): ByteArray?
    /** The next event as text (see `event_text` in share.rs), null after [timeoutMs]. */
    @JvmStatic external fun hostWaitEvent(handle: Long, timeoutMs: Long): String?

    // Sending.
    /** Blocking (a few seconds at most). [hosts]: addresses, comma apart. */
    /** [intent]: [INTENT_SEND], [INTENT_RELAY] or [INTENT_PAIR]. */
    @JvmStatic external fun sendConnect(dir: String, hosts: String, port: Int, name: String, intent: Int): Long
    @JvmStatic external fun sendNeedsCode(handle: Long): Boolean
    /** [STAGE_READY], [STAGE_CODE] (type the other's code) or [STAGE_COMPARE] (pairing request). */
    @JvmStatic external fun sendStage(handle: Long): Int
    /** The 6 digits both screens show (pairing request). */
    @JvmStatic external fun sendCompareCode(handle: Long): String?
    /** "kind|message" once the other owner refused or left while the code is shown, else null. */
    @JvmStatic external fun sendCompareEnded(handle: Long): String?
    /** The same code is on both screens: waits for the other owner. Blocking. */
    @JvmStatic external fun sendConfirm(handle: Long)
    @JvmStatic external fun sendPeerName(handle: Long): String
    /** Blocking. On any error the connection is spent: connect again. */
    @JvmStatic external fun sendPair(handle: Long, code: String)
    /**
     * Blocking, the whole transfer long. [tracks]: one per line, path,
     * duration (ms), title, artist, album. Returns "sent already failed cancelled".
     */
    @JvmStatic external fun sendTracks(handle: Long, playlist: String?, tracks: String, covers: Array<ByteArray?>): String
    /** index, files done, files, bytes done, bytes, title (tab apart); null until accepted. */
    @JvmStatic external fun sendProgress(handle: Long): String?
    /** Stops a pairing or a transfer, from any thread. */
    @JvmStatic external fun sendClose(handle: Long)
    @JvmStatic external fun sendFree(handle: Long)

    /** `share::wire::SHARE_PROTOCOL`, announced as `v`. */
    @JvmStatic external fun protocol(): Int

    const val INTENT_SEND = 0
    const val INTENT_RELAY = 1
    const val INTENT_PAIR = 2
    const val STAGE_READY = 0
    const val STAGE_CODE = 1
    const val STAGE_COMPARE = 2

    /** Same as `thigh_high_cast::share::SERVICE_TYPE`. */
    const val SERVICE_TYPE = "_thighhigh-share._tcp"

    /** The kind of a thrown error: see `share::Error::kind` ("not_paired", "busy"…). */
    fun errorKind(message: String?): String = message?.substringBefore('|', "io") ?: "io"
    /** The message after the kind (the relay's download error). */
    fun errorMessage(message: String?): String = message?.substringAfter('|', "").orEmpty()
}
