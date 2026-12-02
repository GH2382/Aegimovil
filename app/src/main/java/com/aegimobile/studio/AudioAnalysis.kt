package com.aegimobile.studio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Bounded display data. A column represents a time interval, not a retained PCM buffer. */
data class AudioAnalysisResult(
    val durationMs: Long,
    val sampleRate: Int,
    val waveformMin: FloatArray,
    val waveformMax: FloatArray,
    /** time-major log-frequency magnitudes, low to high */
    val spectrum: Array<FloatArray>
)

/** Decodes the selected audio track with MediaCodec and streams PCM through a bounded analyzer. */
object AudioAnalyzer {
    private const val FFT_SIZE = 512
    private const val BANDS = 72
    private const val MAX_COLUMNS = 6000

    fun analyze(context: Context, uri: Uri): AudioAnalysisResult {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                if (candidate.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioTrack = index
                    inputFormat = candidate
                    break
                }
            }
            require(audioTrack >= 0 && inputFormat != null) { "El archivo no contiene una pista de audio compatible." }
            val format = inputFormat
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Formato de audio desconocido")
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L) else 0L
            val sampleRateIn = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            extractor.selectTrack(audioTrack)
            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            codec.configure(format, null, null, 0)
            codec.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var outputRate = sampleRateIn
            val samplesPerWindowMs = FFT_SIZE * 1000.0 / sampleRateIn
            val stride = if (durationMs > 0L) ceil(durationMs / max(1.0, samplesPerWindowMs) / MAX_COLUMNS).toInt().coerceAtLeast(1) else 1
            val window = FloatArray(FFT_SIZE)
            var windowFill = 0
            var windowCount = 0L
            var envelopeMin = 1f
            var envelopeMax = -1f
            val mins = ArrayList<Float>(MAX_COLUMNS)
            val maxs = ArrayList<Float>(MAX_COLUMNS)
            val spectra = ArrayList<FloatArray>(MAX_COLUMNS)
            var inputEnded = false
            var outputEnded = false
            var idleLoops = 0
            val info = MediaCodec.BufferInfo()

            fun consumeSample(value: Float) {
                window[windowFill++] = value.coerceIn(-1f, 1f)
                if (windowFill != FFT_SIZE) return
                var localMin = 1f
                var localMax = -1f
                for (sample in window) {
                    if (sample < localMin) localMin = sample
                    if (sample > localMax) localMax = sample
                }
                envelopeMin = min(envelopeMin, localMin)
                envelopeMax = max(envelopeMax, localMax)
                if ((windowCount + 1L) % stride == 0L && spectra.size < MAX_COLUMNS) {
                    mins += envelopeMin
                    maxs += envelopeMax
                    spectra += fftBands(window)
                    envelopeMin = 1f
                    envelopeMax = -1f
                }
                windowFill = 0
                windowCount++
            }

            while (!outputEnded) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("Análisis de audio cancelado")
                var madeProgress = false
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex) ?: error("No se pudo acceder al buffer PCM de entrada")
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                        madeProgress = true
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex >= 0 -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outputRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        if (info.size > 0) {
                            val output = codec.getOutputBuffer(outputIndex)
                            if (output != null) {
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                decodePcm(output.slice().order(ByteOrder.LITTLE_ENDIAN), channels, pcmEncoding, ::consumeSample)
                            }
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                        madeProgress = true
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outputRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        madeProgress = true
                    }
                }
                idleLoops = if (madeProgress) 0 else idleLoops + 1
                if (idleLoops > 500) error("El decodificador de audio dejó de responder")
            }
            if (windowCount > 0L && windowCount % stride != 0L && spectra.size < MAX_COLUMNS) {
                mins += envelopeMin
                maxs += envelopeMax
                spectra += fftBands(window)
            }
            require(spectra.isNotEmpty()) { "No se pudo decodificar audio PCM de este archivo." }
            return AudioAnalysisResult(
                durationMs = durationMs.takeIf { it > 0L } ?: (windowCount * FFT_SIZE * 1000L / outputRate),
                sampleRate = outputRate,
                waveformMin = mins.toFloatArray(),
                waveformMax = maxs.toFloatArray(),
                spectrum = spectra.toTypedArray()
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private inline fun decodePcm(buffer: ByteBuffer, channels: Int, encoding: Int, consume: (Float) -> Unit) {
        val count = channels.coerceAtLeast(1)
        when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> while (buffer.remaining() >= count * 4) {
                var sum = 0f; repeat(count) { sum += buffer.float }; consume(sum / count)
            }
            AudioFormat.ENCODING_PCM_8BIT -> while (buffer.remaining() >= count) {
                var sum = 0f; repeat(count) { sum += ((buffer.get().toInt() and 255) - 128) / 128f }; consume(sum / count)
            }
            else -> while (buffer.remaining() >= count * 2) {
                var sum = 0f; repeat(count) { sum += buffer.short / 32768f }; consume(sum / count)
            }
        }
    }

    private fun fftBands(samples: FloatArray): FloatArray {
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        for (i in samples.indices) real[i] = samples[i] * (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1)))
        var j = 0
        for (i in 1 until FFT_SIZE) {
            var bit = FFT_SIZE shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val r = real[i]; real[i] = real[j]; real[j] = r
                val im = imag[i]; imag[i] = imag[j]; imag[j] = im
            }
        }
        var length = 2
        while (length <= FFT_SIZE) {
            val angle = -2.0 * PI / length
            val wrStep = cos(angle); val wiStep = sin(angle)
            var base = 0
            while (base < FFT_SIZE) {
                var wr = 1.0; var wi = 0.0
                for (offset in 0 until length / 2) {
                    val even = base + offset; val odd = even + length / 2
                    val tr = real[odd] * wr - imag[odd] * wi
                    val ti = real[odd] * wi + imag[odd] * wr
                    real[odd] = real[even] - tr; imag[odd] = imag[even] - ti
                    real[even] += tr; imag[even] += ti
                    val next = wr * wrStep - wi * wiStep
                    wi = wr * wiStep + wi * wrStep; wr = next
                }
                base += length
            }
            length = length shl 1
        }
        val bands = FloatArray(BANDS)
        val nyquist = FFT_SIZE / 2
        for (band in 0 until BANDS) {
            val low = nyquist.toDouble().pow(band.toDouble() / BANDS).toInt().coerceIn(1, nyquist - 1)
            val high = nyquist.toDouble().pow((band + 1.0) / BANDS).toInt().coerceIn(low + 1, nyquist)
            var energy = 0.0
            for (bin in low until high) energy += hypot(real[bin], imag[bin])
            val magnitude = energy / (high - low).coerceAtLeast(1) / FFT_SIZE
            bands[band] = ((20.0 * log10(max(magnitude, 1e-7)) + 78.0) / 72.0).toFloat().coerceIn(0f, 1f)
        }
        return bands
    }
}

/** Best-effort frame duration from stream metadata or early packet timestamps. */
fun detectVideoFrameDurationMs(context: Context, uri: Uri): Long? {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        var track = -1
        var fpsFallback: Long? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                track = i
                val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() else 0.0
                if (fps in 1.0..240.0) fpsFallback = (1000.0 / fps).toLong().coerceAtLeast(1L)
                break
            }
        }
        if (track < 0) return null
        extractor.selectTrack(track)
        var previous = -1L
        val intervals = ArrayList<Long>(40)
        var count = 0
        while (count < 1000 && intervals.size < 40 && extractor.sampleTime >= 0L) {
            val current = extractor.sampleTime
            if (previous >= 0L && current > previous) {
                val diff = current - previous
                if (diff in 1_000L..200_000L) intervals += diff
            }
            previous = current
            if (!extractor.advance()) break
            count++
        }
        if (intervals.isEmpty()) fpsFallback else (intervals.sorted()[intervals.size / 2] / 1000L).coerceAtLeast(1L)
    } catch (_: Exception) { null } finally { runCatching { extractor.release() } }
}
