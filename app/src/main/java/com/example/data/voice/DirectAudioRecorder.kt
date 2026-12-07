package com.example.data.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val TAG = "DirectAudioRec"
private const val SAMPLE_RATE_HZ = 16_000
private const val MAX_CAPTURE_MS = 10_000L
private const val INITIAL_SILENCE_TIMEOUT_MS = 5_500L
private const val TRAILING_SILENCE_STOP_MS = 1_350L
private const val SPEECH_RMS_THRESHOLD = 240.0

/**
 * Fallback 16kHz mono PCM -> WAV recorder used when Android SpeechRecognizer
 * is unavailable or fails with client/language/service errors.
 */
class DirectAudioRecorder(private val context: Context) {

    @Volatile
    private var isCapturing = false
    private var captureJob: Job? = null

    fun startCapture(
        scope: CoroutineScope,
        onAmplitude: (Float) -> Unit,
        onFinished: (wavBytes: ByteArray?, hadSpeech: Boolean, error: String?) -> Unit
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onFinished(null, false, "Microphone permission is required for voice control.")
            return
        }

        stopCapture()
        isCapturing = true

        captureJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = createBestAudioRecord(minBuf * 2)
            if (recorder == null) {
                isCapturing = false
                withContext(Dispatchers.Main) {
                    onAmplitude(0f)
                    onFinished(null, false, "Unable to open device microphone.")
                }
                return@launch
            }

            val pcmOut = ByteArrayOutputStream()
            val shortBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteArray(shortBuf.size * 2)
            var speechDetected = false
            val startMs = System.currentTimeMillis()
            var lastVoiceMs = startMs

            try {
                recorder.startRecording()
                while (isActive && isCapturing) {
                    val readShorts = recorder.read(shortBuf, 0, shortBuf.size)
                    if (readShorts < 0) break
                    if (readShorts == 0) continue

                    var sumSquares = 0.0
                    var byteIdx = 0
                    for (i in 0 until readShorts) {
                        val s = shortBuf[i]
                        sumSquares += (s.toDouble() * s.toDouble())
                        byteBuf[byteIdx++] = (s.toInt() and 0xFF).toByte()
                        byteBuf[byteIdx++] = ((s.toInt() shr 8) and 0xFF).toByte()
                    }
                    pcmOut.write(byteBuf, 0, byteIdx)

                    val rms = sqrt(sumSquares / readShorts.coerceAtLeast(1))
                    val normAmp = ((rms - 120.0) / 3000.0).toFloat().coerceIn(0f, 1f)
                    val now = System.currentTimeMillis()
                    if (rms >= SPEECH_RMS_THRESHOLD) {
                        speechDetected = true
                        lastVoiceMs = now
                    }

                    withContext(Dispatchers.Main) {
                        onAmplitude(normAmp)
                    }

                    val elapsed = now - startMs
                    if (elapsed >= MAX_CAPTURE_MS) break
                    if (speechDetected && (now - lastVoiceMs) >= TRAILING_SILENCE_STOP_MS && elapsed >= 900L) {
                        break
                    }
                    if (!speechDetected && elapsed >= INITIAL_SILENCE_TIMEOUT_MS) {
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Direct audio capture error", e)
            } finally {
                isCapturing = false
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                try {
                    recorder.release()
                } catch (_: Exception) {
                }
            }

            val pcmBytes = pcmOut.toByteArray()
            val wavBytes = if (pcmBytes.size >= 3200) encodeWav(pcmBytes, SAMPLE_RATE_HZ) else null
            withContext(Dispatchers.Main) {
                onAmplitude(0f)
                onFinished(wavBytes, speechDetected, null)
            }
        }
    }

    fun stopCapture() {
        isCapturing = false
    }

    fun cancel() {
        isCapturing = false
        captureJob?.cancel()
        captureJob = null
    }

    private fun createBestAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (src in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                rec.release()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source $src unavailable", e)
            }
        }
        return null
    }

    private fun encodeWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // PCM format
            putShort(1.toShort()) // mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort()) // block align
            putShort(16.toShort()) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        return header + pcm
    }
}
