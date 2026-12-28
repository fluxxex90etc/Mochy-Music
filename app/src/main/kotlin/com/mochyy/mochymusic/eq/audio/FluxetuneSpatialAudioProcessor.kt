package com.mochyy.mochymusic.eq.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.tanh

enum class FluxetuneSpatialMode { Lebar, Ruangan, Konser }

data class FluxetuneSpatialParams(
    val enabled: Boolean = false,
    val mode: FluxetuneSpatialMode = FluxetuneSpatialMode.Ruangan,
    val intensity: Float = 0.6f,
)

/** live settings for the Fluxetune spatial stage; AudioLabStore writes, the audio thread reads */
object FluxetuneSpatialState {
    @Volatile
    var params: FluxetuneSpatialParams = FluxetuneSpatialParams()
}

/**
 * Fluxetune spatial: a Voxtrona-style room made from plain DSP (not Dolby Atmos) —
 * mid/side widening, a short low-passed crossfeed, and a few damped early reflections.
 * Sample rate is never changed; 16/24/32-bit int and float PCM keep their own format.
 * While off (and faded out) the chain skips it entirely, so the dry path stays untouched.
 */
@UnstableApi
@Suppress("DEPRECATION")
class FluxetuneSpatialAudioProcessor : AudioProcessor {

    private var pendingFormat = AudioProcessor.AudioFormat.NOT_SET
    private var sampleRate = 0
    private var channels = 0
    private var encoding = C.ENCODING_PCM_16BIT

    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var inputEnded = false

    // stereo delay line, 70 ms at the stream's own rate, for crossfeed + early reflections
    private var delayL = FloatArray(1)
    private var delayR = FloatArray(1)
    private var delayIndex = 0
    private var crossLpL = 0f
    private var crossLpR = 0f
    private var reflLpL = 0f
    private var reflLpR = 0f

    // glides toward the toggle so switching never clicks
    private var amount = 0f

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val okEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!okEncoding || inputAudioFormat.channelCount !in 1..2) {
            pendingFormat = AudioProcessor.AudioFormat.NOT_SET
            return AudioProcessor.AudioFormat.NOT_SET
        }
        pendingFormat = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = pendingFormat != AudioProcessor.AudioFormat.NOT_SET

    fun canBypass(): Boolean =
        channels == 0 || (!FluxetuneSpatialState.params.enabled && amount == 0f)

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (channels == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val params = FluxetuneSpatialState.params
        val target = if (params.enabled) params.intensity.coerceIn(0f, 1f) else 0f
        val out = replaceOutputBuffer(bytes)
        if (target == 0f && amount == 0f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> 2
        }
        val frames = bytes / (bytesPerSample * channels)
        inputBuffer.order(ByteOrder.nativeOrder())
        out.order(ByteOrder.nativeOrder())

        // per-mode voicing: width (side gain), crossfeed, reflection level and spread
        val (width, cross, refl, spread) = when (params.mode) {
            FluxetuneSpatialMode.Lebar -> floatArrayOf(0.85f, 0.10f, 0.10f, 0.7f)
            FluxetuneSpatialMode.Ruangan -> floatArrayOf(0.45f, 0.20f, 0.30f, 1.0f)
            FluxetuneSpatialMode.Konser -> floatArrayOf(0.55f, 0.16f, 0.55f, 1.8f)
        }
        val crossDelay = (0.00025f * sampleRate).roundToInt().coerceAtLeast(1)
        val tapMs = floatArrayOf(7f, 13f, 19f, 27f)
        val tapGain = floatArrayOf(0.50f, 0.36f, 0.26f, 0.18f)
        val taps = IntArray(tapMs.size) {
            (tapMs[it] * spread / 1000f * sampleRate).roundToInt().coerceIn(1, delayL.size - 1)
        }
        val lpCross = (1f - exp(-2.0 * PI * 800.0 / sampleRate)).toFloat()
        val lpRefl = (1f - exp(-2.0 * PI * 3500.0 / sampleRate)).toFloat()
        val toggleStep = 1f / (sampleRate * 0.08f)

        for (f in 0 until frames) {
            val inL = readSample(inputBuffer)
            val inR = if (channels == 2) readSample(inputBuffer) else inL

            amount = if (target > amount) minOf(target, amount + toggleStep) else maxOf(target, amount - toggleStep)
            val a = amount

            // mid/side widening
            val mid = (inL + inR) * 0.5f
            val side = (inL - inR) * 0.5f * (1f + width * a)
            var wetL = mid + side
            var wetR = mid - side

            // write dry into the delay line, read crossfeed + reflections from it
            delayL[delayIndex] = inL
            delayR[delayIndex] = inR
            val crossL = readDelay(delayR, crossDelay)
            val crossR = readDelay(delayL, crossDelay)
            crossLpL += lpCross * (crossL - crossLpL)
            crossLpR += lpCross * (crossR - crossLpR)
            wetL += crossLpL * cross * a
            wetR += crossLpR * cross * a

            var reflL = 0f
            var reflR = 0f
            for (t in taps.indices) {
                // reflections arrive mostly from the opposite side, like a real room
                reflL += readDelay(delayR, taps[t]) * tapGain[t]
                reflR += readDelay(delayL, taps[t]) * tapGain[t]
            }
            reflLpL += lpRefl * (reflL - reflLpL)
            reflLpR += lpRefl * (reflR - reflLpR)
            wetL += reflLpL * refl * a
            wetR += reflLpR * refl * a

            delayIndex = if (delayIndex + 1 == delayL.size) 0 else delayIndex + 1

            // headroom so widening + room never explodes, soft knee only near full scale
            val master = 1f / (1f + 0.38f * a)
            writeSample(out, softLimit(wetL * master))
            if (channels == 2) writeSample(out, softLimit(wetR * master))
        }
        out.flip()
    }

    private fun readDelay(line: FloatArray, delay: Int): Float {
        var i = delayIndex - delay
        if (i < 0) i += line.size
        return line[i]
    }

    private fun softLimit(x: Float): Float =
        if (abs(x) <= 0.92f) x else (0.92f + 0.08f * tanh((abs(x) - 0.92f) / 0.08f)) * if (x < 0) -1f else 1f

    private fun readSample(buffer: ByteBuffer): Float = when (encoding) {
        C.ENCODING_PCM_FLOAT -> buffer.float
        C.ENCODING_PCM_32BIT -> buffer.int / 2147483648f
        C.ENCODING_PCM_24BIT -> {
            val b0 = buffer.get().toInt() and 0xFF
            val b1 = buffer.get().toInt() and 0xFF
            val b2 = buffer.get().toInt()
            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
        }
        else -> buffer.short / 32768f
    }

    private fun writeSample(buffer: ByteBuffer, value: Float) {
        val v = value.coerceIn(-1f, 1f)
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> buffer.putFloat(v)
            C.ENCODING_PCM_32BIT -> buffer.putInt((v * 2147483647f).toInt())
            C.ENCODING_PCM_24BIT -> {
                val s = (v * 8388607f).toInt()
                buffer.put((s and 0xFF).toByte())
                buffer.put(((s shr 8) and 0xFF).toByte())
                buffer.put(((s shr 16) and 0xFF).toByte())
            }
            else -> buffer.putShort((v * 32767f).roundToInt().toShort())
        }
    }

    private fun replaceOutputBuffer(size: Int): ByteBuffer {
        if (outputBuffer.capacity() < size) {
            outputBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            outputBuffer.clear()
        }
        return outputBuffer
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === EMPTY_BUFFER

    @Deprecated("Deprecated in Java")
    override fun flush() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        if (pendingFormat != AudioProcessor.AudioFormat.NOT_SET) {
            sampleRate = pendingFormat.sampleRate
            channels = pendingFormat.channelCount
            encoding = pendingFormat.encoding
            val size = (sampleRate * 0.07f).roundToInt().coerceAtLeast(64)
            if (delayL.size != size) {
                delayL = FloatArray(size)
                delayR = FloatArray(size)
            } else {
                delayL.fill(0f)
                delayR.fill(0f)
            }
            delayIndex = 0
            crossLpL = 0f
            crossLpR = 0f
            reflLpL = 0f
            reflLpR = 0f
        }
    }

    override fun reset() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        pendingFormat = AudioProcessor.AudioFormat.NOT_SET
        sampleRate = 0
        channels = 0
        amount = 0f
    }

    private companion object {
        private val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    }
}
