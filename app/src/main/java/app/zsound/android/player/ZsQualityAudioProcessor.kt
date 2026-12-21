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

/** ZS Quality Enhancement tone profiles: gains in dB for [70 Hz low shelf, 300 Hz, 3.2 kHz, 11 kHz high shelf]. */
enum class ZsQualityProfile(val key: String, val title: String, val gainsDb: DoubleArray) {
    NATURAL("natural", "Naturel", doubleArrayOf(0.0, 0.0, 0.0, 0.0)),
    SIGNATURE("signature", "ZS Signature", doubleArrayOf(1.25, -0.75, 0.75, 1.0)),
    DEEP_BASS("deep_bass", "Basses profondes", doubleArrayOf(2.5, -0.75, 0.5, 0.8));

    companion object {
        fun fromKey(key: String?): ZsQualityProfile = entries.firstOrNull { it.key == key } ?: SIGNATURE
    }
}

object ZsQualityDspMath {
    /** -1 dBTP ceiling; inter-sample peaks are estimated by 2x interpolation in the processor. */
    const val LIMITER_CEILING: Float = 0.891f

    /** Fade-in after a start or a seek, so the first samples never click. */
    const val FADE_IN_SECONDS: Double = 0.012

    /** -55 dBFS RMS: below this, a buffer counts as silence for the silent-tail detector. */
    const val SILENCE_THRESHOLD: Float = 0.00178f

    /**
     * LUFS / ReplayGain linear multiplier clamped safely to [-12 dB, +6 dB].
     * YouTube's loudnessDb is measured against -14 LUFS, so this gain targets -14 LUFS (static per track: no pumping).
     */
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
 * 16-bit or float PCM in, 32-bit float PCM out: ZS profile EQ (70 Hz, 300 Hz, 3.2 kHz, 11 kHz), LUFS boost,
 * an instant-attack limiter at -1 dBTP and a 12 ms fade-in after each start or seek (none between two gapless tracks).
 * With the enhancement off and no boost, samples pass through untouched (bit-perfect apart from the float conversion).
 */
@OptIn(UnstableApi::class)
class ZsQualityAudioProcessor : BaseAudioProcessor() {
    @Volatile var enhancementEnabled: Boolean = true

    /** LUFS boost (>= 1). Attenuation is applied by ExoPlayer.volume, so it never counts twice. */
    @Volatile var boost: Float = 1.0f

    /** Boost of the track queued behind the current one: takes over exactly on its first sample. */
    @Volatile var nextBoost: Float? = null

    /** The stream ended without a seek: what follows is played gapless, so no fade-in is added. */
    private var endOfStream = false

    @Volatile var profile: ZsQualityProfile = ZsQualityProfile.SIGNATURE

    /** Seconds of continuous silence (below -55 dBFS RMS) just decoded, so the player can skip a silent tail. */
    @Volatile var trailingSilenceSec: Double = 0.0
        private set
    private var silentFrames = 0L

    private val subShelf = BiquadFilter()
    private val lowMid = BiquadFilter()
    private val presence = BiquadFilter()
    private val airShelf = BiquadFilter()
    private var configuredProfile: ZsQualityProfile? = null
    private var sampleRate = 48_000.0

    private var envelope = 0.0f
    private var releaseCoeff = 0.0025f
    private var channelCount = 2
    /** Last three input samples per channel, for the inter-sample peak estimate. */
    private var history = FloatArray(6)
    private var fadeFrames = 1
    private var fadePos = 0

    private fun configureCurve(p: ZsQualityProfile) {
        subShelf.configureLowShelf(70.0, p.gainsDb[0], sampleRate)
        lowMid.configurePeaking(300.0, 1.0, p.gainsDb[1], sampleRate)
        presence.configurePeaking(3_200.0, 1.0, p.gainsDb[2], sampleRate)
        airShelf.configureHighShelf(11_000.0, p.gainsDb[3], sampleRate)
        configuredProfile = p
    }

    private fun resetState() {
        subShelf.reset(channelCount)
        lowMid.reset(channelCount)
        presence.reset(channelCount)
        airShelf.reset(channelCount)
        history = FloatArray(channelCount * 3)
        envelope = 0.0f
        fadePos = 0
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val sr = inputAudioFormat.sampleRate.toDouble().coerceAtLeast(8000.0)
        sampleRate = sr
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        configureCurve(profile)
        resetState()
        releaseCoeff = (1.0 - exp(-1.0 / (0.085 * sr))).toFloat()
        fadeFrames = (sr * ZsQualityDspMath.FADE_IN_SECONDS).toInt().coerceAtLeast(1)
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_FLOAT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val samples = inputBuffer.remaining() / (if (isFloat) 4 else 2)
        if (samples == 0) return

        val enhance = enhancementEnabled
        val gain = boost
        val limit = enhance || gain > 1.001f
        val p = profile
        if (enhance && p != configuredProfile) configureCurve(p)
        val out = replaceOutputBuffer(samples * 4)
        var energy = 0f
        for (i in 0 until samples) {
            val ch = i % channelCount
            val input = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
            energy += input * input
            var s = input * gain
            if (enhance) {
                s = airShelf.process(presence.process(lowMid.process(subShelf.process(s, ch), ch), ch), ch)
            }
            if (limit) {
                // 2x interpolated midpoint between the two previous samples approximates the true (inter-sample) peak.
                val h = ch * 3
                val mid = (-history[h + 2] + 9f * history[h + 1] + 9f * history[h] - s) / 16f
                history[h + 2] = history[h + 1]; history[h + 1] = history[h]; history[h] = s
                val peak = maxOf(abs(s), abs(mid))
                envelope = maxOf(peak, envelope + releaseCoeff * (peak - envelope))
                if (envelope > ZsQualityDspMath.LIMITER_CEILING) s *= ZsQualityDspMath.LIMITER_CEILING / envelope
                if (fadePos < fadeFrames) s *= (fadePos + 1).toFloat() / fadeFrames
                if (ch == channelCount - 1 && fadePos < fadeFrames) fadePos++
            }
            out.putFloat(s)
        }
        out.flip()
        val silent = energy <= samples * ZsQualityDspMath.SILENCE_THRESHOLD * ZsQualityDspMath.SILENCE_THRESHOLD
        silentFrames = if (silent) silentFrames + samples / channelCount else 0L
        trailingSilenceSec = silentFrames / sampleRate
    }

    override fun onQueueEndOfStream() {
        endOfStream = true
    }

    override fun onFlush() {
        resetState()
        if (endOfStream) {
            endOfStream = false
            fadePos = fadeFrames
            nextBoost?.let { boost = it }
            nextBoost = null
        }
        silentFrames = 0L
        trailingSilenceSec = 0.0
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
