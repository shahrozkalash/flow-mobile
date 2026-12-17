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
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.Arrays

/**
 * FlowMobile v0.6.0 — Android half of clip joining.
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
        val nudgedUs: Long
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
                audioCsdHash = csdHash(audioFormat)
            )
            return Probed(spec, videoTrack, audioTrack, maxInput)
        } catch (e: JoinException) {
            throw e
        } catch (e: Exception) {
            throw JoinException("Could not read clip \"$name\": " +
                "${e.message ?: e.javaClass.simpleName}. It may have " +
                "been moved or deleted — remove it and import again.")
        } finally {
            extractor.release()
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
        require(uris.size == names.size) { "uris/names size mismatch" }
        val probed = uris.mapIndexed { i, uri -> probe(context, uri, names[i]) }
        val problems = Joiner.mismatches(probed.map { it.spec })
        if (problems.isNotEmpty()) {
            throw JoinException(problems.joinToString("\n") +
                "\nNothing was joined and no file was created. " +
                "FlowMobile joins losslessly only — it does not " +
                "re-encode mismatched clips.")
        }
        val durations = probed.map { it.spec.durationUs }
        val offsets = Joiner.segmentOffsetsUs(durations)
        val totalUs = Joiner.totalDurationUs(durations)

        // Peek each segment's first sample PTS per track (segment
        // normalisation) and check the video starts on a keyframe,
        // BEFORE creating any output file.
        val segmentStarts = probed.mapIndexed { i, p ->
            peekSegmentStart(context, uris[i], p)
        }

        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var success = false
        val videoShifter = Joiner.MonotonicPts(
            Joiner.videoMinStepUs(probed[0].spec.frameRate))
        val audioShifter = Joiner.MonotonicPts(
            Joiner.audioMinStepUs(probed[0].spec.audioSampleRate))
        try {
            muxer = MediaMuxer(outFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            // Output track headers come from clip 1 (all clips verified
            // to match it). Keep this extractor open until start().
            val headerExtractor = MediaExtractor()
            val outVideoTrack: Int
            var outAudioTrack = -1
            try {
                headerExtractor.setDataSource(context, uris[0], null)
                outVideoTrack = muxer.addTrack(
                    headerExtractor.getTrackFormat(probed[0].videoTrack))
                if (probed[0].audioTrack >= 0) {
                    outAudioTrack = muxer.addTrack(
                        headerExtractor.getTrackFormat(probed[0].audioTrack))
                }
                val rotation = probed[0].spec.rotationDeg
                if (rotation == 90 || rotation == 180 || rotation == 270) {
                    muxer.setOrientationHint(rotation)
                }
                muxer.start()
                muxerStarted = true
            } finally {
                headerExtractor.release()
            }

            val activeMuxer = muxer
                ?: throw JoinException("Join failed to start — nothing was saved.")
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
            success = true
        } catch (e: JoinException) {
            throw e
        } catch (e: Exception) {
            throw JoinException("Join failed while copying samples: " +
                "${e.message ?: e.javaClass.simpleName}. No film was " +
                "saved — your clips are unchanged.")
        } finally {
            try {
                if (muxerStarted) muxer?.stop()
            } catch (e: Exception) { /* already failing; file deleted below */ }
            try { muxer?.release() } catch (e: Exception) { /* done */ }
            if (!success && outFile.exists()) outFile.delete()
        }

        // Verify before claiming success: real bytes + readable
        // duration close to the sum of the clips.
        val size = outFile.length()
        if (size <= 0L) {
            outFile.delete()
            throw JoinException("Join produced an empty file — nothing " +
                "was saved. Try again; if it repeats, re-download the clips.")
        }
        val verifiedUs = readDurationUs(context, Uri.fromFile(outFile))
        val toleranceUs = maxOf(1_500_000L, totalUs / 10L)
        if (verifiedUs <= 0L ||
            kotlin.math.abs(verifiedUs - totalUs) > toleranceUs) {
            outFile.delete()
            throw JoinException("Joined file failed verification " +
                "(expected about ${Joiner.formatDurationUs(totalUs)}, " +
                "read back ${Joiner.formatDurationUs(verifiedUs)}) — " +
                "it was deleted instead of saved broken.")
        }
        onProgress(100, probed.size, probed.size)
        return JoinResult(outFile, verifiedUs, size,
            maxOf(videoShifter.totalShiftUs, audioShifter.totalShiftUs))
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
        } finally {
            extractor.release()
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
            var buffer = ByteBuffer.allocate(
                maxOf(1 shl 20, probed.maxInputSize))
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
                if (sampleSize > buffer.capacity()) {
                    buffer = ByteBuffer.allocate(sampleSize.toInt())
                }
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val rawPts = Joiner.outputPtsUs(
                    segmentOffsetUs, segmentStartUs, extractor.sampleTime)
                val isVideo = track == probed.videoTrack
                val outPts = if (isVideo) videoShifter.next(rawPts)
                    else audioShifter.next(rawPts)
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
        } finally {
            extractor.release()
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
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, file, displayName)
        } else {
            saveToAppMovies(context, file, displayName)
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
                FileInputStream(file).use { input -> input.copyTo(output) }
            }
            val publish = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            if (resolver.update(uri, publish, null, null) < 1) {
                throw JoinException("Gallery would not publish the film — " +
                    "nothing was saved.")
            }
        } catch (e: Exception) {
            try { resolver.delete(uri, null, null) } catch (ignored: Exception) { }
            if (e is JoinException) throw e
            throw JoinException("Saving to gallery failed: " +
                "${e.message ?: e.javaClass.simpleName}. The joined film " +
                "is still in FlowMobile — try Save again.")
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
        if (actualSize in 1 until file.length()) {
            throw JoinException("Gallery copy looks incomplete " +
                "($actualSize of ${file.length()} bytes) — delete it " +
                "from the gallery and Save again.")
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
        while (dest.exists() && dest.length() != file.length()) {
            val stem = displayName.removeSuffix(".mp4")
            dest = File(dir, "${stem}_$n.mp4")
            n++
        }
        try {
            FileInputStream(file).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            throw JoinException("Saving failed: " +
                "${e.message ?: e.javaClass.simpleName}.")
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
