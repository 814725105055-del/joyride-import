package inc.`fun`.joyride.skydive

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Microphone (16 kHz in) and speaker (24 kHz out) for the Gemini session. Runs only while a session is active. */
internal class LiveAudio(private val onChunk: (ByteArray, Int) -> Unit, private val onFailure: (String) -> Unit) {
    private val speech = LinkedBlockingQueue<ByteArray>(64)
    @Volatile private var closed = false
    @Volatile private var playUntil = 0L
    @Volatile private var flush = false

    fun start() {
        Thread({ record() }, "Joy-mic").start()
        Thread({ play() }, "Joy-speaker").start()
    }

    fun enqueue(pcm: ByteArray) {
        val now = SystemClock.elapsedRealtime()
        playUntil = maxOf(now, playUntil) + pcm.size / 48 // 24 kHz, 16-bit mono = 48 bytes per ms
        if (!speech.offer(pcm)) { speech.poll(); speech.offer(pcm) }
    }

    fun interrupt() {
        speech.clear()
        playUntil = 0
        flush = true
    }

    fun close() {
        closed = true
        speech.clear()
    }

    @SuppressLint("MissingPermission")
    private fun record() {
        var mic: AudioRecord? = null
        try {
            val size = maxOf(6400, AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
            val chunk = ByteArray(1280) // 40 ms
            for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)) {
                if (closed) return
                val candidate = AudioRecord(source, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                if (candidate.state != AudioRecord.STATE_INITIALIZED) { candidate.release(); continue }
                mic = candidate
                candidate.startRecording()
                while (!closed) {
                    val n = candidate.read(chunk, 0, chunk.size)
                    if (n <= 0) throw IllegalStateException("mic read $n")
                    // Do not feed the assistant's own voice back into the microphone.
                    if (SystemClock.elapsedRealtime() > playUntil + 250) onChunk(chunk, n)
                }
                return
            }
            if (!closed) onFailure("Microphone is unavailable.")
        } catch (_: RuntimeException) {
            if (!closed) onFailure("Microphone stopped.")
        } finally {
            try { mic?.stop() } catch (_: RuntimeException) {}
            mic?.release()
        }
    }

    private fun play() {
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(9600, AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT)))
                .build()
            track.play()
            while (!closed) {
                val sound = speech.poll(200, TimeUnit.MILLISECONDS)
                if (flush) { flush = false; track.pause(); track.flush(); track.play() }
                if (sound != null) track.write(sound, 0, sound.size)
            }
        } catch (_: Exception) {
            if (!closed) onFailure("Speaker stopped.")
        } finally {
            try { track?.stop() } catch (_: RuntimeException) {}
            track?.release()
        }
    }
}
