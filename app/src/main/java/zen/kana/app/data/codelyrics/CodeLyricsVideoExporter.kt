package zen.kana.app.data.codelyrics

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import zen.kana.app.data.model.Track

/**
 * Merender Code Lyrics menjadi video MP4 720x1280 (H.264 + AAC) yang bisa
 * disimpan. Frame digambar dengan Canvas perangkat, dikodekan lewat
 * MediaCodec, lalu audio lagu pada jendela lirik ikut di-mux dengan MediaMuxer.
 * Tidak ada ffmpeg dan tidak ada API YouTube di sini: stream audio berasal dari
 * pipeline ytmusic/NewPipe aplikasi.
 */
object CodeLyricsVideoExporter {

    const val WIDTH = 720
    const val HEIGHT = 1280
    val FPS_OPTIONS = listOf(60, 120)
    const val MIN_RANGE_SECONDS = 30

    data class ExportResult(
        val file: File,
        val fpsUsed: Int,
        val note: String?
    )

    private const val FPS_FALLBACK_NOTE = "120 fps not supported on this device, exported at 60 fps"
    private const val ERROR_NO_INPUT_IMAGE = "Encoder does not expose a YUV input image"
    private const val MAX_PCM_BYTES = 192L * 1024L * 1024L
    private const val STALL_LIMIT = 3000

    suspend fun export(
        doc: CodeLyricsCompiler.Doc,
        track: Track,
        audioFile: File?,
        fps: Int,
        isDark: Boolean,
        range: LongRange? = null,
        outputFile: File,
        onProgress: (Float) -> Unit
    ): ExportResult = withContext(Dispatchers.Default) {
        outputFile.parentFile?.mkdirs()

        val windowStartMs: Long
        val windowEndMs: Long
        if (range != null) {
            windowStartMs = range.first.coerceAtLeast(0L)
            windowEndMs = range.last.coerceAtLeast(windowStartMs + 1000L)
        } else {
            windowStartMs = (doc.firstUnitMs - 500L).coerceAtLeast(0L)
            windowEndMs = doc.durationMs.coerceAtLeast(windowStartMs + 1000L)
        }
        val windowDurationMs = windowEndMs - windowStartMs

        val audio = audioFile?.let { file ->
            try {
                transcodeAudio(
                    file,
                    windowStartMs * 1000L,
                    windowEndMs * 1000L,
                    System.currentTimeMillis() + 90_000L
                )
            } catch (_: Throwable) {
                null
            }
        }
        onProgress(0.06f)

        var fpsUsed = fps.coerceIn(30, 120)
        var note: String? = null
        if (!isRateSupported(fpsUsed) && fpsUsed != 60 && isRateSupported(60)) {
            fpsUsed = 60
            note = FPS_FALLBACK_NOTE
        }

        val frameCount = ((windowDurationMs.toDouble() * fpsUsed) / 1000.0).toInt() + 1
        val renderer = FrameRenderer(doc, track, isDark, fpsUsed, windowStartMs, windowEndMs)

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, if (fpsUsed >= 120) 6_000_000 else 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fpsUsed)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var success = false

        try {
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val hasAudio = audio != null && audio.samples.isNotEmpty()
            if (hasAudio) {
                audioTrackIndex = muxer.addTrack(audio.format)
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var framesQueued = 0
            var framesWritten = 0
            var eosQueued = false
            var outputDone = false
            var lastProgressFrame = -1
            var stalledIterations = 0

            while (!outputDone) {
                ensureActive()

                if (!eosQueued) {
                    val inIndex = encoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        if (framesQueued < frameCount) {
                            val image = encoder.getInputImage(inIndex)
                                ?: throw IllegalStateException(ERROR_NO_INPUT_IMAGE)
                            val clockMs = windowStartMs + framesQueued * 1000L / fpsUsed
                            renderer.draw(clockMs)
                            fillYuvImage(renderer.argb, image)
                            val ptsUs = framesQueued * 1_000_000L / fpsUsed
                            val inputSize = encoder.getInputBuffer(inIndex)?.capacity() ?: 0
                            encoder.queueInputBuffer(inIndex, 0, inputSize, ptsUs, 0)
                            framesQueued++
                            if (framesQueued == 1) onProgress(0.07f)
                            stalledIterations = 0
                        } else {
                            encoder.queueInputBuffer(
                                inIndex, 0, 0,
                                frameCount * 1_000_000L / fpsUsed,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            eosQueued = true
                            stalledIterations = 0
                        }
                    }
                }

                val outIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                        if (!hasAudio || audioTrackIndex >= 0) {
                            muxer.start()
                            muxerStarted = true
                        }
                        stalledIterations = 0
                    }
                    outIndex >= 0 -> {
                        val buffer = encoder.getOutputBuffer(outIndex)
                        if (buffer != null &&
                            bufferInfo.size > 0 &&
                            muxerStarted &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            buffer.position(bufferInfo.offset)
                            buffer.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(videoTrackIndex, buffer, bufferInfo)
                        }
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        encoder.releaseOutputBuffer(outIndex, false)
                        framesWritten++
                        if (framesWritten != lastProgressFrame) {
                            lastProgressFrame = framesWritten
                            onProgress(0.07f + 0.91f * (framesWritten.toFloat() / frameCount))
                        }
                        stalledIterations = 0
                    }
                }

                if (!outputDone) {
                    stalledIterations++
                    if (stalledIterations > STALL_LIMIT) {
                        throw IllegalStateException(
                            "Video encoder stalled at frame $framesQueued of $frameCount"
                        )
                    }
                }
            }

            if (muxerStarted && hasAudio && audioTrackIndex >= 0) {
                for (sample in audio!!.samples) {
                    val buffer = java.nio.ByteBuffer.allocateDirect(sample.data.size).apply {
                        put(sample.data)
                        position(0)
                    }
                    val info = MediaCodec.BufferInfo().apply {
                        offset = 0
                        size = sample.data.size
                        presentationTimeUs = sample.ptsUs
                        flags = 0
                    }
                    muxer.writeSampleData(audioTrackIndex, buffer, info)
                }
            }
            success = true
            onProgress(1f)
            ExportResult(outputFile, fpsUsed, note)
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            if (!success) runCatching { outputFile.delete() }
        }
    }

    private fun isRateSupported(fps: Int): Boolean {
        return try {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                val caps = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                caps.videoCapabilities?.areSizeAndRateSupported(WIDTH, HEIGHT, fps.toDouble()) ?: true
            } finally {
                codec.release()
            }
        } catch (_: Throwable) {
            true
        }
    }

    private fun fillYuvImage(argb: IntArray, image: Image) {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (y in 0 until height) {
            val row = y * width
            val yBase = y * yRowStride
            val uvRow = y shr 1
            val uBase = uvRow * uRowStride
            val vBase = uvRow * vRowStride
            var x = 0
            while (x < width) {
                val c = argb[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yValue = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuffer.put(yBase + x * yPixelStride, yValue.toByte())
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uValue = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val vValue = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    uBuffer.put(uBase + (x shr 1) * uPixelStride, uValue.toByte())
                    vBuffer.put(vBase + (x shr 1) * vPixelStride, vValue.toByte())
                }
                x++
            }
        }
    }

    private data class AudioSample(val data: ByteArray, val ptsUs: Long)

    private data class EncodedAudio(val format: MediaFormat, val samples: List<AudioSample>)

    private fun transcodeAudio(
        file: File,
        clipStartUs: Long,
        clipEndUs: Long,
        deadlineMs: Long
    ): EncodedAudio? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    inputFormat = format
                    break
                }
            }
            if (trackIndex < 0 || inputFormat == null) return null
            extractor.selectTrack(trackIndex)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val pcmChunks = ArrayList<Pair<ByteArray, Long>>()
            var totalPcm = 0L
            var sampleRate = 0
            var channels = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var guard = 0

            while (!decoderDone && guard < 1_000_000) {
                guard++
                if (System.currentTimeMillis() > deadlineMs) return null
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)
                        val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = decoder.outputFormat
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    outIndex >= 0 -> {
                        val size = if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) 0 else info.size
                        if (size > 0) {
                            if (sampleRate == 0) {
                                val format = decoder.outputFormat
                                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            val pts = info.presentationTimeUs
                            if (pts >= clipStartUs - 20_000 && pts < clipEndUs) {
                                val buffer = decoder.getOutputBuffer(outIndex)
                                if (buffer != null) {
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + size)
                                    val data = ByteArray(size)
                                    buffer.get(data)
                                    totalPcm += size
                                    if (totalPcm > MAX_PCM_BYTES) return null
                                    pcmChunks.add(data to pts)
                                }
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderDone = true
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                }
            }
            if (pcmChunks.isEmpty() || sampleRate <= 0 || channels <= 0) return null

            val encoderFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channels
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val samples = ArrayList<AudioSample>()
            var encodedFormat: MediaFormat? = null
            var encoderEos = false
            val encInfo = MediaCodec.BufferInfo()

            fun drainEncoder(wait: Boolean) {
                val enc = encoder!!
                while (true) {
                    val outIndex = enc.dequeueOutputBuffer(encInfo, if (wait) 10_000 else 0)
                    when {
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> encodedFormat = enc.outputFormat
                        outIndex >= 0 -> {
                            val buffer = enc.getOutputBuffer(outIndex)
                            if (buffer != null &&
                                encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                buffer.position(encInfo.offset)
                                buffer.limit(encInfo.offset + encInfo.size)
                                val data = ByteArray(encInfo.size)
                                buffer.get(data)
                                samples.add(AudioSample(data, encInfo.presentationTimeUs))
                            }
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                encoderEos = true
                            }
                            enc.releaseOutputBuffer(outIndex, false)
                            if (encoderEos) return
                        }
                        else -> if (!wait) return else continue
                    }
                }
            }

            fun feed(data: ByteArray, ptsUs: Long) {
                val enc = encoder!!
                var offset = 0
                while (offset < data.size) {
                    if (System.currentTimeMillis() > deadlineMs) return
                    val inIndex = enc.dequeueInputBuffer(0)
                    if (inIndex < 0) {
                        drainEncoder(false)
                        continue
                    }
                    val buffer = enc.getInputBuffer(inIndex) ?: continue
                    buffer.clear()
                    val count = minOf(buffer.capacity(), data.size - offset)
                    buffer.put(data, offset, count)
                    enc.queueInputBuffer(inIndex, 0, count, ptsUs, 0)
                    offset += count
                }
            }

            for ((data, pts) in pcmChunks) {
                feed(data, (pts - clipStartUs).coerceAtLeast(0L))
            }

            var eosQueued = false
            var encGuard = 0
            while (!encoderEos && encGuard < 100_000) {
                encGuard++
                if (System.currentTimeMillis() > deadlineMs) return null
                if (!eosQueued) {
                    val inIndex = encoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        encoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosQueued = true
                    }
                }
                drainEncoder(true)
            }
            val format = encodedFormat ?: return null
            return EncodedAudio(format, samples)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun roleColor(role: CodeLyricsCompiler.Role, isDark: Boolean): Int = when (role) {
        CodeLyricsCompiler.Role.KW -> if (isDark) 0xFFC792EA.toInt() else 0xFF8839EF.toInt()
        CodeLyricsCompiler.Role.TY -> if (isDark) 0xFF73DACA.toInt() else 0xFF0F766E.toInt()
        CodeLyricsCompiler.Role.FN -> if (isDark) 0xFF70B2FF.toInt() else 0xFF1D4ED8.toInt()
        CodeLyricsCompiler.Role.VAR -> if (isDark) 0xFFFFAE66.toInt() else 0xFFC2410C.toInt()
        CodeLyricsCompiler.Role.STR -> if (isDark) 0xFF82DAEE.toInt() else 0xFF0369A1.toInt()
        CodeLyricsCompiler.Role.ERR -> if (isDark) 0xFFFF667C.toInt() else 0xFFDC2626.toInt()
        CodeLyricsCompiler.Role.CM, CodeLyricsCompiler.Role.CMT -> if (isDark) 0xFF5E6B86.toInt() else 0xFF64748B.toInt()
        CodeLyricsCompiler.Role.SP -> if (isDark) 0xFFF5F6F8.toInt() else 0xFF0F172A.toInt()
        else -> if (isDark) 0xFFA9B1D6.toInt() else 0xFF334155.toInt()
    }

    private class VideoTheme(
        val isLight: Boolean,
        val bgStops: IntArray,
        val fadeBg: Int,
        val bandFill: Int,
        val bandAlpha: Float,
        val accentErr: Int,
        val accentOk: Int,
        val caretCore: Int,
        val gutterDim: Int,
        val gutterAct: Int,
        val tabBg: Int,
        val tabText: Int,
        val tabDim: Int,
        val crumbText: Int,
        val divider: Int,
        val ghostBg: Int,
        val ghostBorder: Int,
        val ghostText: Int,
        val termBg: Int,
        val termBorder: Int,
        val termText: Int,
        val termDim: Int,
        val termOut: Int,
        val squiggle: Int,
        val hotMix: Int
    )

    private val DarkVideoTheme = VideoTheme(
        isLight = false,
        bgStops = intArrayOf(0xFF07090E.toInt(), 0xFF0B0E15.toInt(), 0xFF040508.toInt()),
        fadeBg = 0xFF040508.toInt(),
        bandFill = 0xFF182032.toInt(),
        bandAlpha = 0.56f,
        accentErr = 0xFFFF5F76.toInt(),
        accentOk = 0xFF70B2FF.toInt(),
        caretCore = 0xFFFFFFFF.toInt(),
        gutterDim = 0xFF3E485E.toInt(),
        gutterAct = 0xFFB0BEDC.toInt(),
        tabBg = 0xFF0F131D.toInt(),
        tabText = 0xFFEBF0FF.toInt(),
        tabDim = 0xFF788298.toInt(),
        crumbText = 0xFF707C96.toInt(),
        divider = 0xFF1E2638.toInt(),
        ghostBg = 0xFF181E2C.toInt(),
        ghostBorder = 0xFF34405C.toInt(),
        ghostText = 0xFF8492B0.toInt(),
        termBg = 0xFF080A10.toInt(),
        termBorder = 0xFF242C40.toInt(),
        termText = 0xFFEBF0FF.toInt(),
        termDim = 0xFF5C6882.toInt(),
        termOut = 0xFF8291AF.toInt(),
        squiggle = 0xFFFF4E66.toInt(),
        hotMix = 0xFFFFFFFF.toInt()
    )

    private val LightVideoTheme = VideoTheme(
        isLight = true,
        bgStops = intArrayOf(0xFFF8FAFC.toInt(), 0xFFFFFFFF.toInt(), 0xFFF1F5F9.toInt()),
        fadeBg = 0xFFF8FAFC.toInt(),
        bandFill = 0xFFDBEAFE.toInt(),
        bandAlpha = 0.65f,
        accentErr = 0xFFDC2626.toInt(),
        accentOk = 0xFF2563EB.toInt(),
        caretCore = 0xFF0F172A.toInt(),
        gutterDim = 0xFF94A3B8.toInt(),
        gutterAct = 0xFF1E293B.toInt(),
        tabBg = 0xFFF1F5F9.toInt(),
        tabText = 0xFF0F172A.toInt(),
        tabDim = 0xFF64748B.toInt(),
        crumbText = 0xFF64748B.toInt(),
        divider = 0xFFCBD5E1.toInt(),
        ghostBg = 0xFFF1F5F9.toInt(),
        ghostBorder = 0xFFCBD5E1.toInt(),
        ghostText = 0xFF475569.toInt(),
        termBg = 0xFFF1F5F9.toInt(),
        termBorder = 0xFFCBD5E1.toInt(),
        termText = 0xFF0F172A.toInt(),
        termDim = 0xFF64748B.toInt(),
        termOut = 0xFF475569.toInt(),
        squiggle = 0xFFDC2626.toInt(),
        hotMix = 0xFF0F172A.toInt()
    )

    private class Spring(var x: Float, var v: Float = 0f)

    private class FrameRenderer(
        private val doc: CodeLyricsCompiler.Doc,
        private val track: Track,
        private val isDark: Boolean,
        private val fps: Int,
        private val windowStartMs: Long,
        private val windowEndMs: Long
    ) {
        private val width = CodeLyricsVideoExporter.WIDTH
        private val height = CodeLyricsVideoExporter.HEIGHT
        private val theme = if (isDark) DarkVideoTheme else LightVideoTheme

        val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val argb: IntArray = IntArray(width * height)
        private val canvas = Canvas(bitmap)

        private val fs = 38f
        private val lh = 64f
        private val indentChars = 4
        private val focal = 1.25f * width

        private val mono = Typeface.MONOSPACE
        private val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private val monoItalic = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
        private val sans = Typeface.DEFAULT
        private val sansBold = Typeface.DEFAULT_BOLD

        private val codeBase = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoBold
            textSize = fs
        }
        private val cw = codeBase.measureText("M").coerceAtLeast(1f)

        private val rolePaints: Map<CodeLyricsCompiler.Role, Paint> =
            CodeLyricsCompiler.Role.entries.associateWith { role ->
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = when (role) {
                        CodeLyricsCompiler.Role.CM, CodeLyricsCompiler.Role.CMT -> monoItalic
                        CodeLyricsCompiler.Role.KW, CodeLyricsCompiler.Role.FN -> monoBold
                        else -> mono
                    }
                    textSize = fs
                    color = roleColor(role, isDark)
                }
            }

        private val uiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = fs
        }
        private val uiBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = fs
        }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        private val quadPath = android.graphics.Path()
        private val matrix = android.graphics.Matrix()
        private val matrixValues = FloatArray(9)
        private val p0 = FloatArray(3)
        private val p1 = FloatArray(3)
        private val p2 = FloatArray(3)

        private val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                theme.bgStops,
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        private val lineX0 = FloatArray(doc.lines.size) { doc.lines[it].indent * indentChars.toFloat() }
        private val lineTextLen = IntArray(doc.lines.size) { doc.lines[it].text.length }
        private val lineStartSec = FloatArray(doc.lines.size) { (doc.lines[it].startMs - windowStartMs) / 1000f }
        private val lineEndSec = FloatArray(doc.lines.size) { (doc.lines[it].endMs - windowStartMs) / 1000f }

        private val rightX: Float
        private val termY: Float
        private val docCy: Float
        private val docCx: Float
        private val zMacro: Float
        private val zFit: Float
        private val introEnd: Float
        private val videoDurSec: Float
        private val titleX: Float
        private val titleY: Float
        private val tabY: Float
        private val crumbY: Float
        private val tab1: String
        private val wTab1: Float
        private val crumb: String
        private val gaps: List<Pair<Float, Float>>

        private val sFx: Spring
        private val sFy: Spring
        private val sLz: Spring
        private val sRoll: Spring
        private val sPitch: Spring
        private val sYaw: Spring

        private var camFx = 0f
        private var camFy = 0f
        private var camZ = 1f
        private var r00 = 1f
        private var r01 = 0f
        private var r10 = 0f
        private var r11 = 1f
        private var r20 = 0f
        private var r21 = 0f
        private var currentPull = 0f
        private var currentOut = 0f

        private var rndState = track.title.hashCode() or 1

        private val bloomW = width / 8
        private val bloomH = height / 8
        private val bloomBitmap = Bitmap.createBitmap(bloomW, bloomH, Bitmap.Config.ARGB_8888)
        private val bloomCanvas = Canvas(bloomBitmap)
        private val bloomPixels = IntArray(bloomW * bloomH)
        private val bloomScratch = IntArray(bloomW * bloomH)
        private val downsamplePaint = Paint().apply { isFilterBitmap = true }
        private val bloomPaint = Paint().apply {
            isFilterBitmap = true
            alpha = 150
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
        }
        private val bloomSrcRect = Rect(0, 0, bloomW, bloomH)
        private val bloomDstRect = Rect(0, 0, width, height)

        private val vignettePaint = Paint().apply {
            shader = RadialGradient(
                width / 2f, height / 2f, height * 0.72f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.argb(((if (isDark) 0.72f else 0.14f) * 255).toInt(), 0, 0, 0)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        private val grainBitmap: Bitmap = run {
            val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val px = IntArray(128 * 128)
            val rng = java.util.Random(0x1975)
            for (i in px.indices) {
                val v = 128 + rng.nextInt(96) - 48
                px[i] = Color.argb(if (isDark) 14 else 8, v, v, v)
            }
            bmp.setPixels(px, 0, 128, 0, 0, 128, 128)
            bmp
        }
        private val grainShader = BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        private val grainPaint = Paint().apply { shader = grainShader }
        private val grainMatrix = android.graphics.Matrix()

        private val fadePaint = Paint().apply { color = theme.fadeBg }

        init {
            var maxCols = 30
            doc.lines.forEach { line ->
                val ghostExtra = line.ghost?.let { it.length * 0.65f + 3f } ?: 0f
                val cols = (line.indent * indentChars + line.text.length + ghostExtra).toInt()
                if (cols > maxCols) maxCols = cols
            }
            rightX = (maxCols + 4) * cw
            termY = (doc.lines.size + 0.7f) * lh
            val top = -3.0f * lh
            val bottom = termY + 3.6f * lh
            docCy = (top + bottom) / 2f
            docCx = (rightX - 3.4f * cw) / 2f
            zMacro = (0.068f * width) / cw
            zFit = minOf((0.78f * height) / (bottom - top), (0.82f * width) / (rightX + 4 * cw))
            titleX = 10 * cw
            titleY = 0.4f * lh
            videoDurSec = ((windowEndMs - windowStartMs) / 1000f).coerceAtLeast(1f)

            val firstBorn = doc.lines
                .firstOrNull { it.unit >= 0 }
                ?.let { lineStartSec[doc.lines.indexOf(it)] }
                ?: 0.6f
            introEnd = (firstBorn - 0.1f).coerceIn(0.9f, 1.9f)

            tab1 = doc.meta.fileName
            wTab1 = maxOf(10 * cw, (tab1.length * 0.68f + 4.2f) * cw)
            crumb = "${doc.meta.artistSlug}  >  src  >  $tab1  >  async fn ${doc.meta.fnName}()"
            tabY = -2.2f * lh
            crumbY = -1.1f * lh

            val gapList = ArrayList<Pair<Float, Float>>()
            for (i in 0 until doc.units.size - 1) {
                val a = ((doc.units[i].endMs - windowStartMs) / 1000f) + 0.25f
                val b = ((doc.units[i + 1].timeMs - windowStartMs) / 1000f) - 0.4f
                if (b - a >= 0.9f) gapList.add(a to b)
            }
            gaps = gapList

            sFx = Spring(titleX)
            sFy = Spring(titleY)
            sLz = Spring(kotlin.math.ln(zMacro * 0.64f))
            sRoll = Spring(-0.105f)
            sPitch = Spring(-0.038f)
            sYaw = Spring(0.095f)
            camFx = titleX
            camFy = titleY
            camZ = zMacro * 0.64f
            updateTrig()
        }

        private fun smooth(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return c * c * (3 - 2 * c)
        }

        private fun smoother(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return c * c * c * (c * (c * 6 - 15) + 10)
        }

        private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

        private fun mixColor(a: Int, b: Int, k: Float): Int {
            val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt()
            val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt()
            val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
            return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), bl.coerceIn(0, 255))
        }

        private fun withAlpha(color: Int, alpha: Float): Int =
            (color and 0x00FFFFFF) or (((alpha.coerceIn(0f, 1f) * 255).toInt()) shl 24)

        private fun springStep(o: Spring, target: Float, w: Float, dt: Float) {
            val f = 1 + 2 * dt * w
            val oo = w * w
            val hoo = dt * oo
            val hhoo = dt * hoo
            val det = 1 / (f + hhoo)
            val nx = (f * o.x + dt * o.v + hhoo * target) * det
            o.v = (o.v + hoo * (target - o.x)) * det
            o.x = nx
        }

        private fun updateTrig() {
            val cr = kotlin.math.cos(sRoll.x)
            val sr = kotlin.math.sin(sRoll.x)
            val cp = kotlin.math.cos(sPitch.x)
            val sp = kotlin.math.sin(sPitch.x)
            val cy = kotlin.math.cos(sYaw.x)
            val sy = kotlin.math.sin(sYaw.x)
            r00 = cy * cr - sy * sp * sr
            r01 = -cp * sr
            r10 = cy * sr + sy * sp * cr
            r11 = cp * cr
            r20 = -sy * cp
            r21 = sp
        }

        private fun projInto(out: FloatArray, x: Float, y: Float) {
            val qx = (x - camFx) * camZ
            val qy = (y - camFy) * camZ
            val k = focal / maxOf(80f, focal + r20 * qx + r21 * qy)
            out[0] = width / 2f + (r00 * qx + r01 * qy) * k
            out[1] = height / 2f + (r10 * qx + r11 * qy) * k
            out[2] = k * camZ
        }

        private fun setAffine(p0v: FloatArray, p1v: FloatArray, p2v: FloatArray, w: Float, h: Float, scale: Float) {
            val a = (p1v[0] - p0v[0]) / w
            val b = (p1v[1] - p0v[1]) / w
            val c = (p2v[0] - p0v[0]) / h
            val d = (p2v[1] - p0v[1]) / h
            matrixValues[0] = a * scale
            matrixValues[1] = c * scale
            matrixValues[2] = p0v[0]
            matrixValues[3] = b * scale
            matrixValues[4] = d * scale
            matrixValues[5] = p0v[1]
            matrixValues[6] = 0f
            matrixValues[7] = 0f
            matrixValues[8] = 1f
            matrix.setValues(matrixValues)
        }

        private fun textAt(
            str: String,
            x: Float,
            yb: Float,
            paint: Paint,
            color: Int,
            alpha: Float,
            scale: Float = 1f,
            count: Int = str.length
        ) {
            if (count <= 0 || alpha <= 0.01f) return
            val w = maxOf(cw, count * cw)
            projInto(p0, x, yb)
            projInto(p1, x + w, yb)
            projInto(p2, x, yb + fs)
            if ((p0[0] > width + 160 && p1[0] > width + 160) || (p0[0] < -160 && p1[0] < -160)) return
            if (p0[1] > height + 200 || p0[1] < -200) return
            setAffine(p0, p1, p2, w, fs, scale)
            canvas.save()
            canvas.concat(matrix)
            paint.color = color
            paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
            canvas.drawText(str, 0, count, 0f, 0f, paint)
            canvas.restore()
            paint.alpha = 255
        }

        private fun fillQuad(x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
            quadPath.reset()
            projInto(p0, x0, y0)
            if (p0[0] > width + 220 && p0[1] > height + 300) return
            quadPath.moveTo(p0[0], p0[1])
            projInto(p1, x1, y0)
            quadPath.lineTo(p1[0], p1[1])
            projInto(p2, x1, y1)
            quadPath.lineTo(p2[0], p2[1])
            projInto(p0, x0, y1)
            quadPath.lineTo(p0[0], p0[1])
            quadPath.close()
            fillPaint.color = color
            canvas.drawPath(quadPath, fillPaint)
        }

        private fun strokeQuad(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, strokeScale: Float) {
            quadPath.reset()
            projInto(p0, x0, y0)
            quadPath.moveTo(p0[0], p0[1])
            projInto(p1, x1, y0)
            quadPath.lineTo(p1[0], p1[1])
            projInto(p2, x1, y1)
            quadPath.lineTo(p2[0], p2[1])
            projInto(p0, x0, y1)
            quadPath.lineTo(p0[0], p0[1])
            quadPath.close()
            strokePaint.color = color
            strokePaint.strokeWidth = maxOf(1f, 1.6f * projIntoRet(x0, y0) * strokeScale)
            canvas.drawPath(quadPath, strokePaint)
        }

        private fun projIntoRet(x: Float, y: Float): Float {
            projInto(p0, x, y)
            return p0[2]
        }

        private fun activeLineIndex(clockMs: Long): Int {
            val lines = doc.lines
            var low = 0
            var high = lines.lastIndex
            var result = 0
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (lines[mid].startMs <= clockMs) {
                    result = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return result
        }

        private fun visibleChars(token: CodeLyricsCompiler.Token, clockMs: Long): Int {
            val length = token.text.length
            if (length == 0) return 0
            if (clockMs >= token.endMs) return length
            if (clockMs <= token.startMs) return 0
            val fraction = (clockMs - token.startMs).toFloat() /
                (token.endMs - token.startMs).coerceAtLeast(1L)
            return (fraction * length).toInt().coerceIn(0, length)
        }

        private fun caretColumn(index: Int, clockMs: Long): Int {
            var col = 0
            for (token in doc.lines[index].tokens) col += visibleChars(token, clockMs)
            return col
        }

        private fun pullAt(t: Float): Float {
            var p = 0f
            for ((a, b) in gaps) {
                val up = smoother((t - a) / 0.65f)
                val dn = smoother((b - t) / 0.65f)
                p = maxOf(p, minOf(up, dn))
            }
            return p
        }

        private fun focusX(zt: Float, li: Int, col: Int): Float {
            val cx = (lineX0[li] + col) * cw
            val sx = lineX0[li] * cw
            return maxOf(cx - (0.14f * width) / zt, sx + (0.34f * width) / zt)
        }

        private fun stepCam(clockMs: Long, t: Float, dt: Float) {
            val lookMs = clockMs + 140L
            val carLi = activeLineIndex(lookMs)
            val carCol = caretColumn(carLi, lookMs)
            val pull = pullAt(t)
            val out = smoother((t - (videoDurSec - 2.2f)) / 1.65f)
            val intro = 1 - smoother(t / introEnd)
            val bass = 0.4f + 0.3f * kotlin.math.sin(t * 2f * Math.PI.toFloat() * 1.6f)
            currentPull = pull
            currentOut = out

            val zt =
                zMacro *
                    mix(1f, 0.58f, pull) *
                    mix(1f, zFit / zMacro, out) *
                    mix(1f, 0.64f, intro) *
                    (1 + 0.012f * bass + 0.006f * kotlin.math.sin(t * 0.55f))

            val zFocus = zMacro * mix(1f, 0.58f, pull)
            var fxT = focusX(zFocus, carLi, carCol)
            var fyT = carLi * lh - 0.25f * fs - pull * 1.3f * lh
            fxT = mix(fxT, docCx, pull * 0.42f)
            fxT = mix(fxT, docCx, out)
            fyT = mix(fyT, docCy, out)
            fxT = mix(fxT, titleX, intro)
            fyT = mix(fyT, titleY, intro)

            val rollT = mix(-0.115f + 0.018f * kotlin.math.sin(t * 0.35f), -0.068f, out)
            val pitchT = mix(-0.04f, -0.018f, out) - 0.03f * pull
            val yawT = mix(0.10f, 0.055f, out) + 0.03f * pull

            val errX = kotlin.math.abs(fxT - sFx.x) * kotlin.math.exp(sLz.x)
            val wPos = 4.2f + 2.8f * smooth((errX - 0.35f * width) / (0.8f * width))
            springStep(sFx, fxT, wPos, dt)
            springStep(sFy, fyT, 4.6f, dt)
            springStep(sLz, kotlin.math.ln(zt), 2.8f, dt)
            springStep(sRoll, rollT, 3.2f, dt)
            springStep(sPitch, pitchT, 3.2f, dt)
            springStep(sYaw, yawT, 3.2f, dt)

            camFx = sFx.x
            camFy = sFy.x
            camZ = kotlin.math.exp(sLz.x)
            updateTrig()
        }

        private fun brightAt(d: Float): Float =
            if (d < 0.65f) 1f else 0.24f + 0.76f * kotlin.math.exp(-(d - 0.65f) * 0.7f)

        private fun drawActiveBand(clockMs: Long, amt: Float) {
            if (amt < 0.02f) return
            val li = activeLineIndex(clockMs)
            val yb = li * lh - 0.25f * fs
            val hh = 0.48f * lh
            fillQuad(-3.8f * cw, yb - hh, rightX, yb + hh, withAlpha(theme.bandFill, theme.bandAlpha * amt))
            val line = doc.lines[li]
            val hasErr = line.tokens.any {
                it.role == CodeLyricsCompiler.Role.ERR || it.squiggle || it.isError
            }
            val accent = if (hasErr) theme.accentErr else theme.accentOk
            fillQuad(-1.25f * cw, yb - hh, -1.0f * cw, yb + hh, withAlpha(accent, 0.92f * amt))
        }

        private fun drawToken(token: CodeLyricsCompiler.Token, xChars: Float, yb: Float, clockMs: Long, lineAlpha: Float) {
            val visible = visibleChars(token, clockMs)
            if (visible <= 0) return
            val paint = rolePaints[token.role] ?: rolePaints.getValue(CodeLyricsCompiler.Role.PUN)
            val baseColor = paint.color
            textAt(token.text, xChars * cw, yb, paint, baseColor, lineAlpha, 1f, visible)

            if (clockMs < token.endMs + 280L && token.endMs > token.startMs) {
                val len = token.text.length
                var hotStart = -1
                val hotAlpha = 1f - ((clockMs - token.endMs).coerceAtLeast(0L) / 280f)
                for (k in 0 until visible) {
                    val charMs = token.startMs + (token.endMs - token.startMs) * k / len
                    if (clockMs - charMs < 280L) {
                        hotStart = k
                        break
                    }
                }
                if (hotStart >= 0 && hotAlpha > 0.02f) {
                    val hotText = token.text.substring(hotStart, visible)
                    textAt(
                        hotText,
                        (xChars + hotStart) * cw,
                        yb,
                        paint,
                        mixColor(baseColor, theme.hotMix, 0.38f * hotAlpha),
                        lineAlpha * hotAlpha
                    )
                }
            }

            if (token.squiggle && visible == token.text.length) {
                drawWave(xChars * cw, (xChars + token.text.length) * cw, yb)
            }
        }

        private fun drawWave(xa: Float, xb: Float, yb: Float) {
            quadPath.reset()
            var k = 0
            var x = xa
            while (x <= xb) {
                projInto(p0, x, yb + fs * 0.28f + (if (k % 2 == 1) 2.5f else -0.5f))
                if (k == 0) quadPath.moveTo(p0[0], p0[1]) else quadPath.lineTo(p0[0], p0[1])
                x += 4f
                k++
            }
            strokePaint.color = withAlpha(theme.squiggle, 0.95f)
            strokePaint.strokeWidth = maxOf(1.2f, 2.3f * p0[2])
            canvas.drawPath(quadPath, strokePaint)
        }

        private fun drawCodeLine(index: Int, clockMs: Long, lineAlpha: Float) {
            val line = doc.lines[index]
            val yb = index * lh
            if (line.startMs > clockMs + 140L) return
            var xChars = lineX0[index]
            for (token in line.tokens) {
                drawToken(token, xChars, yb, clockMs, lineAlpha)
                xChars += token.text.length
            }
        }

        private fun drawCode(clockMs: Long) {
            val span = (1.05f * height) / camZ
            val lo = kotlin.math.floor((camFy - span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            val hi = kotlin.math.ceil((camFy + span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            for (index in lo..hi) {
                val yb = index * lh
                val d = kotlin.math.abs(yb - 0.25f * fs - camFy) / lh
                val bright = brightAt(d)
                if (bright < 0.015f) continue
                drawCodeLine(index, clockMs, bright)
            }
        }

        private fun drawGutter(clockMs: Long) {
            val carLi = activeLineIndex(clockMs)
            val span = (1.05f * height) / camZ
            val lo = kotlin.math.floor((camFy - span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            val hi = kotlin.math.ceil((camFy + span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            for (li in lo..hi) {
                if (doc.lines[li].startMs > clockMs + 140L) continue
                val yb = li * lh
                val d = kotlin.math.abs(yb - 0.25f * fs - camFy) / lh
                val b = brightAt(d)
                if (b < 0.02f) continue
                val num = (li + 1).toString().padStart(2, '0')
                val col = if (li == carLi) theme.gutterAct else theme.gutterDim
                textAt(num, -3.2f * cw, yb, rolePaints.getValue(CodeLyricsCompiler.Role.PUN), col, b * 0.72f)
            }
        }

        private fun drawChrome() {
            val ty = tabY
            val tx = -3.4f * cw
            fillQuad(tx, ty - 0.98f * lh, tx + wTab1, ty + 0.22f * lh, withAlpha(theme.tabBg, 0.94f))
            fillQuad(tx, ty - 0.98f * lh, tx + wTab1, ty - 0.98f * lh + 4f, withAlpha(theme.accentErr, 0.95f))
            fillQuad(tx + 0.5f * cw, ty - 0.62f * lh, tx + 1.85f * cw, ty - 0.08f * lh, Color.argb(242, 185, 92, 48))
            textAt("RS", tx + 0.62f * cw, ty - 0.2f * lh, uiBoldPaint, Color.rgb(255, 235, 220), 1f, 0.44f)
            textAt(tab1, tx + 2.25f * cw, ty - 0.2f * lh, uiBoldPaint, theme.tabText, 1f, 0.6f)
            fillQuad(tx + wTab1 - 1.15f * cw, ty - 0.48f * lh, tx + wTab1 - 0.72f * cw, ty - 0.22f * lh, Color.argb(242, 234, 179, 8))

            val t2x = tx + wTab1 + 0.8f * cw
            fillQuad(t2x, ty - 0.62f * lh, t2x + 1.35f * cw, ty - 0.08f * lh, Color.argb(199, 130, 74, 52))
            textAt("RS", t2x + 0.12f * cw, ty - 0.2f * lh, uiBoldPaint, Color.rgb(245, 230, 220), 0.85f, 0.44f)
            textAt("memories.rs", t2x + 1.75f * cw, ty - 0.2f * lh, uiPaint, theme.tabDim, 0.85f, 0.6f)

            val by = crumbY
            textAt(crumb, tx + 0.2f * cw, by, uiPaint, theme.crumbText, 0.9f, 0.52f)
            fillQuad(tx, by + 0.28f * lh, rightX, by + 0.31f * lh, withAlpha(theme.divider, 0.8f))
        }

        private fun drawGhostPills(clockMs: Long) {
            val t = (clockMs - windowStartMs) / 1000f
            val span = (1.05f * height) / camZ
            val lo = kotlin.math.floor((camFy - span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            val hi = kotlin.math.ceil((camFy + span) / lh).toInt().coerceIn(0, doc.lines.lastIndex)
            for (li in lo..hi) {
                val line = doc.lines[li]
                val ghost = line.ghost ?: continue
                val endSec = lineEndSec[li]
                if (t < endSec + 0.12f) continue
                val alpha = smooth((t - (endSec + 0.12f)) / 0.35f)
                if (alpha < 0.02f) continue
                val yb = li * lh
                val x0 = (lineX0[li] + line.text.length + 1.4f) * cw
                val gw = (ghost.length * 0.62f + 1.6f) * cw
                val y0 = yb - 0.68f * fs
                val y1 = yb + 0.16f * fs
                fillQuad(x0, y0, x0 + gw, y1, withAlpha(theme.ghostBg, 0.9f * alpha))
                strokeQuad(x0, y0, x0 + gw, y1, withAlpha(theme.ghostBorder, 0.9f * alpha), 1f)
                textAt(ghost, x0 + 0.75f * cw, yb - 0.06f * fs, rolePaints.getValue(CodeLyricsCompiler.Role.CMT), theme.ghostText, 0.92f * alpha, 0.56f)
            }
        }

        private fun drawTerminal(t: Float) {
            val amt = kotlin.math.max(currentOut, 1 - smooth(((termY - camFy) / lh - 4.0f) / 3.0f))
            if (amt < 0.02f) return
            val ty = termY
            val tx = -3.4f * cw
            fillQuad(tx, ty, rightX, ty + 3.6f * lh, withAlpha(theme.termBg, 0.96f * amt))
            fillQuad(tx, ty, rightX, ty + 2f, withAlpha(theme.termBorder, 0.9f * amt))
            textAt("PROBLEMS   OUTPUT", tx + 0.4f * cw, ty + 0.62f * lh, uiPaint, theme.termDim, 0.85f * amt, 0.5f)
            textAt("TERMINAL", tx + 9.2f * cw, ty + 0.62f * lh, uiBoldPaint, theme.termText, amt, 0.52f)
            fillQuad(tx + 9.2f * cw, ty + 0.8f * lh, tx + 12.8f * cw, ty + 0.84f * lh, withAlpha(theme.accentErr, amt))
            textAt("DEBUG CONSOLE", tx + 14.0f * cw, ty + 0.62f * lh, uiPaint, theme.termDim, 0.85f * amt, 0.5f)

            textAt(
                "${doc.meta.artistSlug}/${doc.meta.fnName}",
                tx + 0.4f * cw, ty + 1.52f * lh,
                rolePaints.getValue(CodeLyricsCompiler.Role.TY), rolePaints.getValue(CodeLyricsCompiler.Role.TY).color, amt * 0.9f, 0.55f
            )
            val mOff = (doc.meta.artistSlug.length + doc.meta.fnName.length + 2.5f) * cw * 0.55f
            textAt("main*", tx + 0.4f * cw + mOff, ty + 1.52f * lh, rolePaints.getValue(CodeLyricsCompiler.Role.KW), rolePaints.getValue(CodeLyricsCompiler.Role.KW).color, amt * 0.9f, 0.55f)
            textAt("cargo run --release", tx + 0.4f * cw + mOff + 3.6f * cw, ty + 1.52f * lh, rolePaints.getValue(CodeLyricsCompiler.Role.PUN), theme.termText, amt, 0.55f)
            textAt("  Compiling ${doc.meta.fnName} v0.1.0", tx + 0.4f * cw, ty + 2.22f * lh, rolePaints.getValue(CodeLyricsCompiler.Role.CMT), theme.termOut, amt * 0.9f, 0.54f)
            if (t >= videoDurSec - 1.3f) {
                textAt("error: still_${doc.meta.fnName}", tx + 0.4f * cw, ty + 2.92f * lh, rolePaints.getValue(CodeLyricsCompiler.Role.ERR), rolePaints.getValue(CodeLyricsCompiler.Role.ERR).color, amt, 0.56f)
            }
        }

        private fun drawCaret(clockMs: Long, amt: Float) {
            if (amt < 0.02f) return
            val li = activeLineIndex(clockMs)
            val line = doc.lines[li]
            val col = caretColumn(li, clockMs)
            val x = (lineX0[li] + col) * cw + 1f
            val yb = li * lh
            val lastT = line.tokens.lastOrNull { it.startMs <= clockMs }?.endMs ?: 0L
            val idle = (clockMs - lastT) / 1000f
            val on = if (idle < 0.45f) 1f else 0.4f + 0.6f * kotlin.math.abs(kotlin.math.sin((idle - 0.45f) * 3.6f))
            val hasErr = line.tokens.any {
                it.role == CodeLyricsCompiler.Role.ERR || it.squiggle || it.isError
            }
            val glow = if (hasErr) theme.accentErr else theme.accentOk
            fillQuad(x - 7f, yb - 0.95f * fs, x + 11f, yb + 0.25f * fs, withAlpha(glow, 0.09f * on * amt))
            fillQuad(x - 3f, yb - 0.95f * fs, x + 7f, yb + 0.25f * fs, withAlpha(glow, 0.18f * on * amt))
            fillQuad(x, yb - 0.92f * fs, x + 4.2f, yb + 0.22f * fs, withAlpha(theme.caretCore, 0.98f * on * amt))
        }

        private fun applyBloom() {
            bloomCanvas.drawBitmap(bitmap, null, bloomSrcRect, downsamplePaint)
            bloomBitmap.getPixels(bloomPixels, 0, bloomW, 0, 0, bloomW, bloomH)
            for (i in bloomPixels.indices) {
                val c = bloomPixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val v = maxOf(r, g, b)
                bloomPixels[i] = if (v > 42) {
                    var k = ((v - 42) / 160f).coerceAtMost(1f)
                    k *= k * 1.25f
                    Color.argb(255, (r * k).toInt().coerceIn(0, 255), (g * k).toInt().coerceIn(0, 255), (b * k).toInt().coerceIn(0, 255))
                } else {
                    0
                }
            }
            boxBlur(bloomPixels, bloomScratch, bloomW, bloomH, 3)
            bloomBitmap.setPixels(bloomPixels, 0, bloomW, 0, 0, bloomW, bloomH)
            canvas.drawBitmap(bloomBitmap, null, bloomDstRect, bloomPaint)
        }

        private fun boxBlur(src: IntArray, scratch: IntArray, w: Int, h: Int, radius: Int) {
            for (pass in 0 until 3) {
                blurPass(src, scratch, w, h, radius, true)
                blurPass(scratch, src, w, h, radius, false)
            }
        }

        private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
            val len = if (horizontal) w else h
            val outer = if (horizontal) h else w
            val step = if (horizontal) 1 else w
            val inv = 1f / (2 * radius + 1)
            for (o in 0 until outer) {
                val base = if (horizontal) o * w else o
                var sa = 0
                var sr = 0
                var sg = 0
                var sb = 0
                for (k in -radius..radius) {
                    val idx = (k.coerceIn(0, len - 1)) * step + base
                    val c = src[idx]
                    sa += c ushr 24
                    sr += (c shr 16) and 0xFF
                    sg += (c shr 8) and 0xFF
                    sb += c and 0xFF
                }
                for (x in 0 until len) {
                    dst[base + x * step] = (((sa * inv).toInt()) shl 24) or
                        (((sr * inv).toInt()) shl 16) or
                        (((sg * inv).toInt()) shl 8) or
                        ((sb * inv).toInt())
                    val add = (x + radius + 1).coerceAtMost(len - 1) * step + base
                    val sub = (x - radius).coerceAtLeast(0) * step + base
                    val ca = src[add]
                    val cs = src[sub]
                    sa += (ca ushr 24) - (cs ushr 24)
                    sr += ((ca shr 16) and 0xFF) - ((cs shr 16) and 0xFF)
                    sg += ((ca shr 8) and 0xFF) - ((cs shr 8) and 0xFF)
                    sb += (ca and 0xFF) - (cs and 0xFF)
                }
            }
        }

        private fun rnd(): Float {
            rndState = rndState * 1103515245 + 12345
            return ((rndState ushr 16) and 0x7FFF) / 32768f
        }

        private fun drawGrain() {
            grainMatrix.setTranslate(rnd() * 128f, rnd() * 128f)
            grainShader.setLocalMatrix(grainMatrix)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grainPaint)
        }

        private fun drawFade(t: Float) {
            val fade = minOf(smoother(t / 0.45f), 1 - smoother((t - (videoDurSec - 0.55f)) / 0.55f))
            if (fade >= 0.999f) return
            fadePaint.alpha = (((1 - fade).coerceIn(0f, 1f)) * 255).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fadePaint)
        }

        fun draw(clockMs: Long) {
            val t = (clockMs - windowStartMs) / 1000f
            stepCam(clockMs, t, 1f / fps)

            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            val calm = (1 - 0.7f * currentPull) * (1 - currentOut)
            drawActiveBand(clockMs, calm)
            drawCode(clockMs)
            drawGutter(clockMs)
            drawChrome()
            drawGhostPills(clockMs)
            drawTerminal(t)
            drawCaret(clockMs, 1 - 0.85f * currentOut)

            if (!theme.isLight) applyBloom()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)
            drawGrain()
            drawFade(t)

            bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        }
    }
}
