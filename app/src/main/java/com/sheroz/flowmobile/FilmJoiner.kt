package com.sheroz.flowmobile

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.Arrays

/**
 * FlowMobile v0.6.1 — Android half of clip joining.
 *
 * Lossless stream-copy concat: MediaExtractor reads compressed
 * samples from each downloaded clip, MediaMuxer writes them into one
 * MP4 with shifted timestamps (math in Joiner.kt). No decode, no
 * re-encode, no dependencies, no quality loss, fast on the Oppo.
 * Audio track is copied the same way with the same segment offsets,
 * so sound stays in sync with picture.
 *
 * Honest limits, enforced not hidden:
 *  - Clips must match (codec/resolution/fps/rotation/audio setup);
 *    Joiner.mismatches() names every difference and the join refuses
 *    before creating any output. NO transcode fallback exists.
 *  - Each clip must start on a keyframe (Flow/Veo downloads do).
 *  - Encrypted/DRM samples refuse.
 *  - Output is verified (size + readable duration) before success is
 *    reported; a failed/cancelled join deletes its partial file.
 */
object FilmJoiner {

    class JoinException(message: String) : Exception(message)

    /** Probe result: pure spec + the track indices to copy. */
    data class Probed(
        val spec: Joiner.ClipSpec,
        val videoTrack: Int,
        val audioTrack: Int,
        val maxInputSize: Int
    )

    data class JoinResult(
        val file: File,
        val durationUs: Long,
        val sizeBytes: Long,
        val nudgedUs: Long,
        val width: Int = 0,
        val height: Int = 0,
        /** Output bytes as % of clips combined (~100 = no crush). */
        val sizePercent: Int = 100
    )

    data class SavedFilm(
        val uri: Uri,
        val displayName: String,
        val locationText: String,
        val inGallery: Boolean
    )

    // --- probing ---

    fun probe(context: Context, uri: Uri, name: String): Probed {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            if (extractor.trackCount == 0) throw JoinException(
                "Clip \"$name\" has no readable tracks — it may be " +
                    "damaged, still downloading, or not really a video.")
            var videoTrack = -1
            var audioTrack = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null
            var maxInput = 0
            var trackDurationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    try {
                        trackDurationUs = maxOf(trackDurationUs,
                            format.getLong(MediaFormat.KEY_DURATION))
                    } catch (e: Exception) { /* duration optional */ }
                }
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    try {
                        maxInput = maxOf(maxInput,
                            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    } catch (e: Exception) { /* optional */ }
                }
                when {
                    mime.startsWith("video/") && videoTrack < 0 -> {
                        videoTrack = i; videoFormat = format
                    }
                    mime.startsWith("audio/") && audioTrack < 0 -> {
                        audioTrack = i; audioFormat = format
                    }
                }
            }
            // Container duration + rotation from the retriever; track
            // duration alone can under-report by a frame or two.
            var containerDurationUs = 0L
            var rotation = intKey(videoFormat, MediaFormat.KEY_ROTATION, -1)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.let { containerDurationUs = it * 1_000L }
                if (rotation < 0) {
                    rotation = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                        ?.toIntOrNull() ?: 0
                }
            } catch (e: Exception) {
                // Retriever is best-effort; extractor data may suffice.
            } finally {
                releaseRetriever(retriever)
            }
            if (rotation < 0) rotation = 0
            rotation = ((rotation % 360) + 360) % 360

            val spec = Joiner.ClipSpec(
                name = name,
                durationUs = maxOf(trackDurationUs, containerDurationUs),
                videoMime = videoFormat?.getString(MediaFormat.KEY_MIME),
                width = intKey(videoFormat, MediaFormat.KEY_WIDTH, 0),
                height = intKey(videoFormat, MediaFormat.KEY_HEIGHT, 0),
                frameRate = frameRateOf(videoFormat),
                rotationDeg = rotation,
                videoCsdHash = csdHash(videoFormat),
                audioMime = audioFormat?.getString(MediaFormat.KEY_MIME),
                audioSampleRate = intKey(audioFormat,
                    MediaFormat.KEY_SAMPLE_RATE, 0),
                audioChannels = intKey(audioFormat,
                    MediaFormat.KEY_CHANNEL_COUNT, 0),
                audioCsdHash = csdHash(audioFormat),
                sarWidth = intKey(videoFormat, "sar-width", 0),
                sarHeight = intKey(videoFormat, "sar-height", 0),
                sizeBytes = clipSizeBytes(context, uri)
            )
            return Probed(spec, videoTrack, audioTrack, maxInput)
        } catch (e: JoinException) {
            throw e
        } catch (e: Throwable) {
            // Even OutOfMemoryError becomes a plain message, never a crash.
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, name))
        } finally {
            try { extractor.release() } catch (e: Throwable) { }
        }
    }

    private fun intKey(format: MediaFormat?, key: String, fallback: Int): Int {
        if (format == null || !format.containsKey(key)) return fallback
        return try { format.getInteger(key) } catch (e: Exception) {
            try { format.getFloat(key).toInt() } catch (e2: Exception) { fallback }
        }
    }

    private fun frameRateOf(format: MediaFormat?): Int {
        if (format == null || !format.containsKey(MediaFormat.KEY_FRAME_RATE)) return 0
        val raw = try {
            format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
        } catch (e: Exception) {
            try { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
            catch (e2: Exception) { 0f }
        }
        return if (raw > 0f) kotlin.math.round(raw).toInt() else 0
    }

    /** Hash of csd-0/1/2 codec-config bytes, null when none present. */
    private fun csdHash(format: MediaFormat?): Int? {
        if (format == null) return null
        var hash: Int? = null
        for (key in listOf("csd-0", "csd-1", "csd-2")) {
            if (!format.containsKey(key)) continue
            val buffer = try { format.getByteBuffer(key) } catch (e: Exception) { null }
                ?: continue
            val dup = buffer.duplicate()
            val bytes = ByteArray(dup.remaining())
            dup.get(bytes)
            hash = (hash ?: 17) * 31 + Arrays.hashCode(bytes)
        }
        return hash
    }

    private fun releaseRetriever(retriever: MediaMetadataRetriever) {
        // release() exists from API 29; older versions rely on GC.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { retriever.release() } catch (e: Exception) { /* done */ }
        }
    }

    /** Clip file size without loading it (0 = provider won't say). */
    fun clipSizeBytes(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.query(uri,
                arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    val size = c.getLong(0)
                    if (size > 0L) return size
                }
            }
        } catch (e: Throwable) { /* fall through */ }
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                if (it.length > 0L) it.length else 0L
            } ?: 0L
        } catch (e: Throwable) { 0L }
    }

    private fun freeBytesAt(dir: File): Long = try {
        StatFs(dir.absolutePath).availableBytes
    } catch (e: Throwable) { Long.MAX_VALUE }

    // --- joining ---

    /**
     * Join [uris] (film order) into [outFile]. Runs on the caller's
     * thread — MainActivity calls it from a background thread with
     * progress + cancel. Throws JoinException with a plain-words
     * reason; on any failure the partial output is deleted.
     */
    fun join(
        context: Context,
        uris: List<Uri>,
        names: List<String>,
        outFile: File,
        onProgress: (percent: Int, segment: Int, totalSegments: Int) -> Unit,
        isCancelled: () -> Boolean
    ): JoinResult {
        if (uris.size != names.size || uris.size < Joiner.MIN_CLIPS ||
            uris.size > Joiner.MAX_CLIPS) throw JoinException(
            "Import ${Joiner.MIN_CLIPS}–${Joiner.MAX_CLIPS} clips in " +
                "film order, then join.")
        // Write to a .part file; only a verified film is renamed to
        // the real name. Process death mid-join can never leave a
        // half film posing as finished, and a failed re-join never
        // destroys the previous good film.
        val partFile = File(outFile.parentFile, outFile.name + ".part")
        try {
            val probed = uris.mapIndexed { i, uri ->
                if (isCancelled()) throw JoinException("Join cancelled.")
                probe(context, uri, names[i])
            }
            val problems = Joiner.mismatches(probed.map { it.spec })
            if (problems.isNotEmpty()) {
                throw JoinException(problems.joinToString("\n") +
                    "\nNothing was joined and no file was created. " +
                    "FlowMobile attaches clips exactly as downloaded " +
                    "(quality kept 100%, no compression, no resize, no " +
                    "squeeze) — mismatched clips refuse instead of " +
                    "being crushed.")
            }
            Joiner.muxerCanHold(probed[0].spec.videoMime,
                probed[0].spec.audioMime, Build.VERSION.SDK_INT)?.let {
                throw JoinException("These clips cannot be attached " +
                    "losslessly: $it. Nothing was saved.")
            }
            // Free-space gate BEFORE writing a byte.
            val clipSizes = probed.map { it.spec.sizeBytes }
            val parent = outFile.parentFile ?: context.filesDir
            parent.mkdirs()
            val free = freeBytesAt(parent)
            if (!Joiner.hasEnoughSpace(free, clipSizes)) {
                throw JoinException("Not enough free space to attach " +
                    "these clips: need about " +
                    "${Joiner.formatBytes(Joiner.requiredFreeBytes(clipSizes))}, " +
                    "phone has ${Joiner.formatBytes(free)} free. " +
                    "Free some space — nothing was saved.")
            }
            val durations = probed.map { it.spec.durationUs }
            val offsets = Joiner.segmentOffsetsUs(durations)
            val totalUs = Joiner.totalDurationUs(durations)
            val segmentStarts = probed.mapIndexed { i, p ->
                peekSegmentStart(context, uris[i], p)
            }
            if (partFile.exists()) partFile.delete()

            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var muxed = false
            val videoShifter = Joiner.MonotonicPts(
                Joiner.videoMinStepUs(probed[0].spec.frameRate))
            val audioShifter = Joiner.MonotonicPts(
                Joiner.audioMinStepUs(probed[0].spec.audioSampleRate))
            try {
                muxer = MediaMuxer(partFile.absolutePath,
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val headerExtractor = MediaExtractor()
                val outVideoTrack: Int
                var outAudioTrack = -1
                try {
                    headerExtractor.setDataSource(context, uris[0], null)
                    try {
                        outVideoTrack = muxer.addTrack(
                            headerExtractor.getTrackFormat(probed[0].videoTrack))
                        if (probed[0].audioTrack >= 0) {
                            outAudioTrack = muxer.addTrack(
                                headerExtractor.getTrackFormat(probed[0].audioTrack))
                        }
                    } catch (e: Throwable) {
                        throw JoinException("This phone cannot store " +
                            "these clips' codec in an MP4 film " +
                            "(${probed[0].spec.videoMime}). Nothing was saved.")
                    }
                    val rotation = probed[0].spec.rotationDeg
                    if (rotation == 90 || rotation == 180 || rotation == 270) {
                        muxer.setOrientationHint(rotation)
                    }
                    muxer.start()
                    muxerStarted = true
                } finally {
                    try { headerExtractor.release() } catch (e: Throwable) { }
                }
                val activeMuxer = muxer ?: throw JoinException(
                    "Join failed to start — nothing was saved.")
                var lastPercent = -1
                probed.forEachIndexed { segment, p ->
                    if (isCancelled()) throw JoinException("Join cancelled.")
                    copySegment(
                        context, uris[segment], p, activeMuxer,
                        outVideoTrack, outAudioTrack,
                        offsets[segment], segmentStarts[segment],
                        videoShifter, audioShifter, isCancelled
                    ) { elapsedUs ->
                        val doneUs = offsets[segment] + elapsedUs
                        val percent = if (totalUs > 0)
                            ((doneUs * 100L) / totalUs).toInt().coerceIn(0, 100)
                        else 0
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent, segment + 1, probed.size)
                        }
                    }
                    onProgress(
                        ((offsets[segment] + durations[segment]) * 100L /
                            totalUs).toInt().coerceIn(0, 100),
                        segment + 1, probed.size)
                }
                activeMuxer.stop()
                muxerStarted = false
                muxed = true
            } finally {
                try { if (muxerStarted) muxer?.stop() }
                catch (e: Throwable) { }
                try { muxer?.release() } catch (e: Throwable) { }
                if (!muxed && partFile.exists()) partFile.delete()
            }

            // No-crush verification: read the film back and prove
            // duration/resolution/rotation/fps/bytes survived.
            val outSpec = try {
                probe(context, Uri.fromFile(partFile), outFile.name).spec
            } catch (e: Throwable) { null }
            val inputBytes = clipSizes.filter { it > 0L }.sum()
            val verify = Joiner.verifyOutput(
                expectedDurationUs = totalUs,
                actualDurationUs = outSpec?.durationUs ?: 0L,
                expectedWidth = probed[0].spec.width,
                expectedHeight = probed[0].spec.height,
                actualWidth = outSpec?.width ?: 0,
                actualHeight = outSpec?.height ?: 0,
                expectedRotationDeg = probed[0].spec.rotationDeg,
                actualRotationDeg = outSpec?.rotationDeg ?: -1,
                expectedFps = probed[0].spec.frameRate,
                actualFps = outSpec?.frameRate ?: 0,
                inputBytes = inputBytes,
                outputBytes = partFile.length()
            )
            if (!verify.ok) {
                partFile.delete()
                throw JoinException("Joined film failed the quality " +
                    "check (" + verify.problems.joinToString("; ") +
                    ") — it was deleted instead of saved crushed.")
            }
            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.delete()
                throw JoinException("Could not finish saving the " +
                    "joined film — nothing was saved. Try again.")
            }
            onProgress(100, probed.size, probed.size)
            return JoinResult(outFile, outSpec?.durationUs ?: totalUs,
                outFile.length(),
                maxOf(videoShifter.totalShiftUs, audioShifter.totalShiftUs),
                probed[0].spec.width, probed[0].spec.height,
                verify.sizePercent)
        } catch (e: JoinException) {
            if (partFile.exists()) partFile.delete()
            throw e
        } catch (e: Throwable) {
            // Crash-proof: OOM, native muxer errors, revoked URI
            // permission mid-join — all become one plain message,
            // partial file deleted, clips untouched.
            if (partFile.exists()) partFile.delete()
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, null))
        }
    }

    /** Earliest first-sample PTS across the segment's tracks. Also
     *  enforces: video present, starts on a keyframe, not encrypted. */
    private fun peekSegmentStart(
        context: Context, uri: Uri, probed: Probed
    ): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            extractor.selectTrack(probed.videoTrack)
            if (probed.audioTrack >= 0) extractor.selectTrack(probed.audioTrack)
            var firstVideoPts: Long? = null
            var firstAudioPts: Long? = null
            var scanned = 0
            while (scanned < 600) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val pts = extractor.sampleTime
                val flags = extractor.sampleFlags
                if (flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
                    throw JoinException("Clip \"${probed.spec.name}\" is " +
                        "encrypted/DRM protected — it cannot be joined.")
                }
                if (track == probed.videoTrack && firstVideoPts == null) {
                    firstVideoPts = pts
                    if (flags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) {
                        throw JoinException("Clip \"${probed.spec.name}\" " +
                            "does not start on a keyframe, so a lossless " +
                            "join would start mid-picture. Re-download " +
                            "it from Flow and try again.")
                    }
                }
                if (track == probed.audioTrack && firstAudioPts == null) {
                    firstAudioPts = pts
                }
                if (firstVideoPts != null &&
                    (probed.audioTrack < 0 || firstAudioPts != null)) break
                if (!extractor.advance()) break
                scanned++
            }
            val videoPts = firstVideoPts ?: throw JoinException(
                "Clip \"${probed.spec.name}\" has no readable video " +
                    "samples — the file may be damaged.")
            return minOf(videoPts, firstAudioPts ?: videoPts)
        } catch (e: JoinException) {
            throw e
        } catch (e: Throwable) {
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, probed.spec.name))
        } finally {
            try { extractor.release() } catch (e: Throwable) { }
        }
    }

    private fun copySegment(
        context: Context,
        uri: Uri,
        probed: Probed,
        muxer: MediaMuxer,
        outVideoTrack: Int,
        outAudioTrack: Int,
        segmentOffsetUs: Long,
        segmentStartUs: Long,
        videoShifter: Joiner.MonotonicPts,
        audioShifter: Joiner.MonotonicPts,
        isCancelled: () -> Boolean,
        onElapsed: (elapsedUs: Long) -> Unit
    ) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            extractor.selectTrack(probed.videoTrack)
            if (probed.audioTrack >= 0) extractor.selectTrack(probed.audioTrack)
            // Bounded streaming buffer: hint clamped, grows only to a
            // real sample size, hard cap — a corrupt 4K clip cannot
            // OOM-crash the app. Whole clips are never loaded in RAM.
            var buffer = ByteBuffer.allocateDirect(
                Joiner.initialBufferCapacity(probed.maxInputSize))
            val info = MediaCodec.BufferInfo()
            var samples = 0
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                if (samples % 32 == 0 && isCancelled()) {
                    throw JoinException("Join cancelled.")
                }
                val flags = extractor.sampleFlags
                if (flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
                    throw JoinException("Clip \"${probed.spec.name}\" is " +
                        "encrypted/DRM protected — it cannot be joined.")
                }
                if (flags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
                    throw JoinException("Clip \"${probed.spec.name}\" " +
                        "contains partial frames this joiner cannot copy " +
                        "safely — nothing was saved.")
                }
                val sampleSize = extractor.sampleSize
                val needed = Joiner.bufferCapacityFor(sampleSize)
                    ?: throw JoinException(
                        "Clip \"${probed.spec.name}\" has a damaged or " +
                            "oversized frame (${Joiner.formatBytes(sampleSize)}) " +
                            "— attaching stopped safely, nothing was saved.")
                if (needed > buffer.capacity()) {
                    buffer = ByteBuffer.allocateDirect(needed)
                }
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                if (read.toLong() != sampleSize) throw JoinException(
                    "Clip \"${probed.spec.name}\" ended mid-frame — " +
                        "the file is truncated. Re-download it; " +
                        "nothing was saved.")
                val rawPts = Joiner.outputPtsUs(
                    segmentOffsetUs, segmentStartUs, extractor.sampleTime)
                val isVideo = track == probed.videoTrack
                val outPts = if (isVideo) videoShifter.next(rawPts)
                    else audioShifter.next(rawPts)
                if (videoShifter.totalShiftUs > Joiner.MAX_PTS_SHIFT_US ||
                    audioShifter.totalShiftUs > Joiner.MAX_PTS_SHIFT_US)
                    throw JoinException(
                        "Clip \"${probed.spec.name}\" uses frame timing " +
                            "that cannot be attached without shifting " +
                            "sound/picture — refusing instead of " +
                            "crushing the timing. Nothing was saved.")
                info.set(0, read, outPts,
                    if (flags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(
                    if (isVideo) outVideoTrack else outAudioTrack,
                    buffer, info)
                onElapsed((extractor.sampleTime - segmentStartUs)
                    .coerceAtLeast(0L))
                samples++
                if (!extractor.advance()) break
            }
            if (samples == 0) throw JoinException(
                "Clip \"${probed.spec.name}\" produced no samples — " +
                    "the file may be damaged. Nothing was saved.")
        } catch (e: JoinException) {
            throw e
        } catch (e: Throwable) {
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, probed.spec.name))
        } finally {
            try { extractor.release() } catch (e: Throwable) { }
        }
    }

    fun readDurationUs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            (retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L) * 1_000L
        } catch (e: Exception) {
            0L
        } finally {
            releaseRetriever(retriever)
        }
    }

    // --- gallery save ---

    /**
     * Save the joined film where the user can find it.
     *
     * API 29+: MediaStore Movies/FlowMobile with IS_PENDING — no
     * storage permission needed or requested (this app keeps its
     * zero-permission rule). The row is verified after publishing.
     *
     * API 26–28: gallery insert would need WRITE_EXTERNAL_STORAGE,
     * which FlowMobile refuses to ask for, so the film is copied to
     * the app's own Movies/FlowMobile folder and shared through
     * JoinedFilmProvider; the UI explains this honestly.
     */
    fun saveToGallery(context: Context, file: File, displayName: String): SavedFilm {
        if (!file.exists() || file.length() <= 0L) {
            throw JoinException("Joined film file is missing — join again first.")
        }
        // Gallery save copies the film — check space first so it
        // cannot die half-written and leave a ghost gallery row.
        val free = freeBytesAt(Environment.getDataDirectory())
        if (free < file.length() + 8L * 1024 * 1024) {
            throw JoinException("Not enough free space to save the " +
                "film to gallery: need " +
                "${Joiner.formatBytes(file.length())}, phone has " +
                "${Joiner.formatBytes(free)} free.")
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveViaMediaStore(context, file, displayName)
            } else {
                saveToAppMovies(context, file, displayName)
            }
        } catch (e: JoinException) {
            throw e
        } catch (e: Throwable) {
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, null))
        }
    }

    private fun saveViaMediaStore(
        context: Context, file: File, displayName: String
    ): SavedFilm {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, Joiner.MIME_MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH,
                Joiner.GALLERY_RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw JoinException("Gallery refused the new film entry — " +
                "nothing was saved. Check free space and try again.")
        try {
            val out = resolver.openOutputStream(uri)
                ?: throw JoinException("Gallery would not open the new " +
                    "film for writing — nothing was saved.")
            out.use { output ->
                FileInputStream(file).use { input -> input.copyTo(output, 256 * 1024) }
            }
            val publish = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            if (resolver.update(uri, publish, null, null) < 1) {
                throw JoinException("Gallery would not publish the film — " +
                    "nothing was saved.")
            }
        } catch (e: Throwable) {
            // IS_PENDING row always cleaned up — no ghost gallery film.
            try { resolver.delete(uri, null, null) } catch (ignored: Throwable) { }
            if (e is JoinException) throw e
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, null) +
                " The joined film is still in FlowMobile — try Save again.")
        }
        // Verify what actually landed (MediaStore may rename on clash).
        var actualName = displayName
        var actualPath = Joiner.GALLERY_RELATIVE_PATH
        var actualSize = 0L
        try {
            resolver.query(uri, arrayOf(
                OpenableColumns.DISPLAY_NAME,
                MediaStore.Video.Media.RELATIVE_PATH,
                OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    actualName = c.getString(0) ?: displayName
                    actualPath = c.getString(1) ?: actualPath
                    actualSize = c.getLong(2)
                }
            }
        } catch (e: Exception) { /* verify is best-effort after publish */ }
        if (actualSize > 0L && actualSize != file.length()) {
            // Never leave a crushed/incomplete film in the gallery.
            try { resolver.delete(uri, null, null) } catch (e: Throwable) { }
            throw JoinException("Gallery copy was incomplete " +
                "($actualSize of ${file.length()} bytes) and was " +
                "removed — check free space and Save again.")
        }
        return SavedFilm(uri, actualName,
            "Gallery → ${actualPath.trim('/')}", inGallery = true)
    }

    private fun saveToAppMovies(
        context: Context, file: File, displayName: String
    ): SavedFilm {
        val dir = File(context.getExternalFilesDir(
            Environment.DIRECTORY_MOVIES), "FlowMobile")
        if (!dir.exists() && !dir.mkdirs()) {
            throw JoinException("Could not create the FlowMobile movies " +
                "folder on this phone — nothing was saved.")
        }
        var dest = File(dir, displayName)
        var n = 1
        while (dest.exists()) {
            val stem = displayName.removeSuffix(".mp4")
            dest = File(dir, "${stem}_$n.mp4")
            n++
        }
        try {
            FileInputStream(file).use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output, 256 * 1024) }
            }
        } catch (e: Throwable) {
            if (dest.exists()) dest.delete()
            throw JoinException(Joiner.friendlyError(
                e.javaClass.name, e.message, null))
        }
        if (dest.length() != file.length()) {
            dest.delete()
            throw JoinException("Saved copy was incomplete and was " +
                "deleted — check free space and Save again.")
        }
        return SavedFilm(
            JoinedFilmProvider.uriFor(context, dest), dest.name,
            "App folder Movies/FlowMobile (Android 8/9 gallery needs a " +
                "storage permission FlowMobile does not ask for — use " +
                "Share to send the film anywhere)",
            inGallery = false)
    }
}
