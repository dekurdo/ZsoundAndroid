package app.zsound.android.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object ZsQualityDspMath {
    /** -1 dBFS ceiling: leaves headroom for inter-sample (true) peaks. */
    const val LIMITER_CEILING: Float = 0.891f

    /** LUFS / ReplayGain linear multiplier clamped safely to [-12 dB, +6 dB]. */
    fun lufsNormalizationGain(loudnessDb: Double?): Float {
        if (loudnessDb == null || !loudnessDb.isFinite()) return 1.0f
        val clampedDb = (-loudnessDb).coerceIn(-12.0, 6.0)
        return 10.0.pow(clampedDb / 20.0).toFloat()
    }

}

private class BiquadFilter {
    var b0 = 1.0f
    var b1 = 0.0f
    var b2 = 0.0f
    var a1 = 0.0f
    var a2 = 0.0f

    private var z1 = FloatArray(2)
    private var z2 = FloatArray(2)

    fun reset(channels: Int) {
        val count = channels.coerceAtLeast(1)
        z1 = FloatArray(count)
        z2 = FloatArray(count)
    }

    fun setIdentity() {
        b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f
    }

    fun configureLowShelf(freq: Double, gainDb: Double, sampleRate: Double) {
        if (abs(gainDb) < 0.05 || sampleRate <= 0.0) { setIdentity(); return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq.coerceAtMost(sampleRate * 0.45) / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.9 - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val nb0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val nb1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
        val nb2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val na0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
        val na1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
        val na2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha

        b0 = (nb0 / na0).toFloat()
        b1 = (nb1 / na0).toFloat()
        b2 = (nb2 / na0).toFloat()
        a1 = (na1 / na0).toFloat()
        a2 = (na2 / na0).toFloat()
    }

    fun configurePeaking(freq: Double, q: Double, gainDb: Double, sampleRate: Double) {
        if (abs(gainDb) < 0.05 || sampleRate <= 0.0) { setIdentity(); return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq.coerceAtMost(sampleRate * 0.45) / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.1))

        val nb0 = 1.0 + alpha * a
        val nb1 = -2.0 * cosW0
        val nb2 = 1.0 - alpha * a
        val na0 = 1.0 + alpha / a
        val na1 = -2.0 * cosW0
        val na2 = 1.0 - alpha / a

        b0 = (nb0 / na0).toFloat()
        b1 = (nb1 / na0).toFloat()
        b2 = (nb2 / na0).toFloat()
        a1 = (na1 / na0).toFloat()
        a2 = (na2 / na0).toFloat()
    }

    fun configureHighShelf(freq: Double, gainDb: Double, sampleRate: Double) {
        if (abs(gainDb) < 0.05 || sampleRate <= 0.0) { setIdentity(); return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq.coerceAtMost(sampleRate * 0.45) / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.9 - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val nb0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val nb1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
        val nb2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val na0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
        val na1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
        val na2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha

        b0 = (nb0 / na0).toFloat()
        b1 = (nb1 / na0).toFloat()
        b2 = (nb2 / na0).toFloat()
        a1 = (na1 / na0).toFloat()
        a2 = (na2 / na0).toFloat()
    }

    fun process(sample: Float, ch: Int): Float {
        val out = b0 * sample + z1[ch]
        z1[ch] = b1 * sample - a1 * out + z2[ch]
        z2[ch] = b2 * sample - a2 * out
        return out
    }
}

/**
 * 16-bit or float PCM in, 32-bit float PCM out: subtle clarity EQ (+0.6 dB @ 55 Hz, +0.8 dB @ 3.2 kHz,
 * +1.2 dB @ 10 kHz), LUFS boost and an instant-attack limiter that never exceeds -1 dBFS.
 */
@OptIn(UnstableApi::class)
class ZsQualityAudioProcessor : BaseAudioProcessor() {
    @Volatile var enhancementEnabled: Boolean = true

    /** LUFS boost (>= 1). Attenuation is applied by ExoPlayer.volume, so it never counts twice. */
    @Volatile var boost: Float = 1.0f

    private val lowShelf = BiquadFilter()
    private val presence = BiquadFilter()
    private val airShelf = BiquadFilter()

    private var envelope = 0.0f
    private var releaseCoeff = 0.0025f
    private var channelCount = 2

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val sr = inputAudioFormat.sampleRate.toDouble().coerceAtLeast(8000.0)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        lowShelf.configureLowShelf(55.0, 0.6, sr)
        presence.configurePeaking(3200.0, 1.0, 0.8, sr)
        airShelf.configureHighShelf(10_000.0, 1.2, sr)
        lowShelf.reset(channelCount)
        presence.reset(channelCount)
        airShelf.reset(channelCount)
        releaseCoeff = (1.0 - exp(-1.0 / (0.085 * sr))).toFloat()
        envelope = 0.0f
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_FLOAT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val samples = inputBuffer.remaining() / (if (isFloat) 4 else 2)
        if (samples == 0) return

        val enhance = enhancementEnabled
        val gain = boost
        val limit = enhance || gain > 1.001f
        val out = replaceOutputBuffer(samples * 4)
        for (i in 0 until samples) {
            val ch = i % channelCount
            var s = (if (isFloat) inputBuffer.float else inputBuffer.short / 32768f) * gain
            if (enhance) {
                s = airShelf.process(presence.process(lowShelf.process(s, ch), ch), ch)
            }
            if (limit) {
                val ax = abs(s)
                envelope = maxOf(ax, envelope + releaseCoeff * (ax - envelope))
                if (envelope > ZsQualityDspMath.LIMITER_CEILING) s *= ZsQualityDspMath.LIMITER_CEILING / envelope
            }
            out.putFloat(s)
        }
        out.flip()
    }

    override fun onFlush() {
        lowShelf.reset(channelCount)
        presence.reset(channelCount)
        airShelf.reset(channelCount)
        envelope = 0.0f
    }
}

/** Feeds AudioTrack in 32-bit float. Speed is handled by AudioTrack itself because Media3's Sonic processor is 16-bit only. */
@OptIn(UnstableApi::class)
class ZsQualityProcessorChain(private val processor: ZsQualityAudioProcessor) : AudioProcessorChain {
    override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(processor)
    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters = playbackParameters
    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false
    override fun getMediaDuration(playoutDuration: Long): Long = playoutDuration
    override fun getSkippedOutputFrameCount(): Long = 0L
}
