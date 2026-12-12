package io.github.maelmbange.thighhigh.cast

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import io.github.maelmbange.thighhigh.playback.AudioTap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A track of the jam's pool, as the host reads it. */
data class JamItem(
    val id: Int,
    val ready: Boolean,
    val durationMs: Long,
    /** One of the host's tracks (a content URI), or null for a guest's file at [path]. */
    val uri: String?,
    val path: String?,
    val addedBy: String,
    val title: String,
    val artist: String,
    val album: String,
)

/**
 * Plays a jam on the host: the first ready track of the pool, to its end,
 * then the next. Each track is decoded by Android (MediaExtractor +
 * MediaCodec), heard here on its own speaker stream and sent at the same
 * time to the guests. A track that has played, or that someone takes off,
 * leaves the pool.
 */
internal class JamStation(
    private val context: Context,
    private val host: Host,
) {
    interface Host {
        /** The pool now, in playing order. */
        fun items(): List<JamItem>
        fun started(item: JamItem)
        /** Takes a track off the pool: it played, or could not be read. */
        fun done(item: JamItem)
        fun position(positionMs: Long, playing: Boolean)
        /** 16-bit stereo, interleaved. */
        fun audio(samples: ShortArray, count: Int, rate: Int)
        /** Nothing is ready to play. */
        fun idle()
    }

    @Volatile private var running = false
    @Volatile var paused = false
    /** Set by [skip]: the track playing stops at once. */
    @Volatile private var skipping = false
    private var thread: Thread? = null
    @Volatile private var output: AudioTrack? = null
    @Volatile private var outputRate = 0
    @Volatile private var playingId = 0
    @Volatile private var trackStartFrame = 0L
    @Volatile private var trackStartMs = 0L
    @Volatile private var framesWritten = 0L

    /** The track playing, 0 for none. */
    val currentId: Int get() = playingId

    /** Where the track heard here is, in ms. */
    fun heardMs(): Long {
        val track = output ?: return trackStartMs
        val rate = outputRate.takeIf { it > 0 } ?: return 0L
        val head = track.playbackHeadPosition.toLong() and 0xffffffffL
        return (trackStartMs + (head - trackStartFrame) * 1000 / rate).coerceAtLeast(0)
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread(::run, "jam").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    fun skip() {
        skipping = true
    }

    private fun run() {
        try {
            while (running) {
                val next = host.items().firstOrNull { it.ready }
                if (next == null || paused) {
                    if (next == null) host.idle()
                    host.position(heardMs(), false)
                    output?.pause()
                    Thread.sleep(300)
                    continue
                }
                skipping = false
                play(next)
                playingId = 0
                host.done(next)
            }
        } catch (_: InterruptedException) {
            // Stopped.
        } finally {
            output?.let {
                runCatching { it.pause(); it.flush() }
                it.release()
            }
            output = null
            outputRate = 0
            playingId = 0
            AudioTap.setLive(false)
        }
    }

    private fun stillThere(id: Int) = host.items().any { it.id == id }

    /** Plays one track to its end, or until it is taken off or skipped. */
    private fun play(item: JamItem) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (item.uri != null) extractor.setDataSource(context, Uri.parse(item.uri), null)
            else extractor.setDataSource(item.path ?: return)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return
            extractor.selectTrack(index)
            val format = extractor.getTrackFormat(index)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            playingId = item.id
            host.started(item)
            AudioTap.setLive(true, lagMs = BUFFER_MS + 40)
            trackStartMs = 0L
            trackStartFrame = framesWritten

            val info = MediaCodec.BufferInfo()
            var stereo = ShortArray(0)
            var inputDone = false
            var lastCheck = 0L
            while (running && !skipping) {
                if (paused) {
                    output?.pause()
                    host.position(heardMs(), false)
                    Thread.sleep(200)
                    if (!stillThere(item.id)) break
                    continue
                }
                if (!inputDone) {
                    val input = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (input >= 0) {
                        val buffer = decoder.getInputBuffer(input)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = decoder.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    continue
                }
                if (out < 0) continue
                if (info.size > 0 && rate > 0 && channels > 0) {
                    val buffer = decoder.getOutputBuffer(out)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val frames = info.size / (channels * if (float) 4 else 2)
                    if (stereo.size < frames * 2) stereo = ShortArray(frames * 2)
                    toStereo(buffer.order(ByteOrder.LITTLE_ENDIAN), frames, channels, float, stereo)
                    val speaker = speaker(rate)
                    val posMs = info.presentationTimeUs / 1000
                    if (framesWritten == trackStartFrame) {
                        trackStartMs = posMs
                    }
                    host.position(posMs, true)
                    host.audio(stereo, frames * 2, rate)
                    AudioTap.pushLive(stereo, frames * 2, rate)
                    // Blocks at the pace the speaker plays: the guests get the
                    // sound as it is heard here.
                    speaker.write(stereo, 0, frames * 2, AudioTrack.WRITE_BLOCKING)
                    framesWritten += frames
                    if (speaker.playState != AudioTrack.PLAYSTATE_PLAYING) speaker.play()
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                val now = System.nanoTime()
                if (now - lastCheck > 250_000_000L) {
                    lastCheck = now
                    // Taken off by someone: on to the next one.
                    if (!stillThere(item.id)) break
                }
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("JamStation", "can't play ${item.title}", e)
        } finally {
            codec?.let {
                runCatching { it.stop() }
                it.release()
            }
            extractor.release()
        }
    }

    /** The speaker stream for this rate, made again when the rate changes. */
    private fun speaker(rate: Int): AudioTrack {
        output?.takeIf { outputRate == rate }?.let { return it }
        output?.release()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minimum, rate * 4 * BUFFER_MS / 1000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        output = track
        outputRate = rate
        framesWritten = 0
        trackStartFrame = 0
        return track
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val BUFFER_MS = 600

        /** Any channel count, 16-bit or float, to interleaved 16-bit stereo. */
        fun toStereo(buffer: ByteBuffer, frames: Int, channels: Int, float: Boolean, out: ShortArray) {
            fun sample(): Short = if (float) {
                (buffer.getFloat().coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            } else {
                buffer.getShort()
            }
            for (f in 0 until frames) {
                val left = sample()
                val right = if (channels > 1) sample() else left
                for (c in 2 until channels) sample()
                out[f * 2] = left
                out[f * 2 + 1] = right
            }
        }
    }
}
