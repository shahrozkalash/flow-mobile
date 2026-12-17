package com.sheroz.flowmobile

/**
 * FlowMobile v0.6.1 — clip joining, PURE logic only.
 *
 * No Android imports in this file on purpose: timestamp math,
 * mismatch detection, filename sanitising and the gallery path are
 * unit-tested on the JVM (JoinerTest.kt) and mirrored by static
 * checks in tools/test_planner.py. The Android half (MediaExtractor /
 * MediaMuxer stream-copy concat + MediaStore gallery save) lives in
 * FilmJoiner.kt and calls into here for every decision.
 *
 * Joining is LOSSLESS stream copy: samples are copied bit-for-bit,
 * never re-encoded. That only works when every clip shares the same
 * codec setup, so [mismatches] is strict — a mismatch is an honest,
 * named refusal, never a fake or silently-degraded output. There is
 * deliberately NO transcode fallback (no dependencies, no bundled
 * encoder); mismatched clips stop visibly.
 */
object Joiner {

    /** One film = up to 5 downloaded Flow clips (5 shots). */
    const val MAX_CLIPS = 5
    const val MIN_CLIPS = 2

    /** MediaStore RELATIVE_PATH for the joined film (API 29+). */
    const val GALLERY_RELATIVE_PATH = "Movies/FlowMobile"

    const val MIME_MP4 = "video/mp4"

    /**
     * Everything stream-copy concat needs to know about one clip.
     * Filled by FilmJoiner.probe() from MediaExtractor track formats;
     * kept Android-free so mismatch rules are testable.
     *
     * frameRate = 0 means "container did not say" (unknown, not a
     * mismatch by itself). csdHash = hash of the codec config bytes
     * (SPS/PPS for AVC, AudioSpecificConfig for AAC, ...); null means
     * the format carried no csd. Two clips whose csd differs cannot
     * share one output track header, so that is a mismatch.
     */
    data class ClipSpec(
        val name: String,
        val durationUs: Long,
        val videoMime: String?,
        val width: Int,
        val height: Int,
        val frameRate: Int,
        val rotationDeg: Int,
        val videoCsdHash: Int?,
        val audioMime: String?,
        val audioSampleRate: Int,
        val audioChannels: Int,
        val audioCsdHash: Int?,
        // Sample aspect ratio (0 = container did not say). A SAR
        // mismatch would squeeze/stretch the picture if joined, so
        // it refuses like a resolution mismatch — never crushed.
        val sarWidth: Int = 0,
        val sarHeight: Int = 0,
        // File size in bytes (0 = unknown); drives free-space check
        // and the post-join no-crush size verification.
        val sizeBytes: Long = 0L
    ) {
        val hasVideo: Boolean get() = videoMime != null
        val hasAudio: Boolean get() = audioMime != null
        val durationSeconds: Double get() = durationUs / 1_000_000.0
    }

    // --- crash / no-crush guards (v0.6.1 hardening) ---

    /** Largest single compressed sample we will buffer. A 4K keyframe
     *  is a few MB; anything past this is corrupt/hostile, and trying
     *  to allocate it is how joiners crash with OOM. Refuse plainly. */
    const val MAX_SAMPLE_BYTES: Long = 32L * 1024 * 1024
    const val MIN_BUFFER_BYTES: Int = 1 shl 20
    /** Container max-input-size hints are untrusted; clamp the first
     *  allocation, grow only to a real sample size (capped above). */
    const val MAX_INITIAL_BUFFER_BYTES: Int = 8 shl 20
    /** Timing nudge cap: past this, B-frame reordering would visibly
     *  shift sound/picture — refuse instead of crushing timing. */
    const val MAX_PTS_SHIFT_US: Long = 500_000L

    /** Buffer capacity for one sample, or null = refuse (too big /
     *  invalid). Never overflows: sample sizes arrive as Long. */
    fun bufferCapacityFor(sampleSize: Long): Int? = when {
        sampleSize <= 0L -> null
        sampleSize > MAX_SAMPLE_BYTES -> null
        else -> maxOf(MIN_BUFFER_BYTES, sampleSize.toInt())
    }

    fun initialBufferCapacity(maxInputSizeHint: Int): Int =
        maxInputSizeHint.coerceIn(MIN_BUFFER_BYTES, MAX_INITIAL_BUFFER_BYTES)

    /** Free bytes needed before joining: the film is about the sum of
     *  the clips, plus margin. Unknown clip sizes count as 32 MB
     *  each so an unknown never becomes a mid-join storage crash. */
    fun requiredFreeBytes(clipSizes: List<Long>): Long {
        var sum = 0L
        for (size in clipSizes) {
            sum += if (size > 0L) size else 32L * 1024 * 1024
            if (sum > Long.MAX_VALUE / 4) return Long.MAX_VALUE / 4
        }
        val margin = maxOf(16L * 1024 * 1024, sum / 10L)
        return sum + margin
    }

    fun hasEnoughSpace(freeBytes: Long, clipSizes: List<Long>): Boolean =
        freeBytes >= requiredFreeBytes(clipSizes)

    /** Can Android's MP4 muxer even hold this codec on this phone?
     *  Checked before joining so VP9/AV1 clips refuse with a plain
     *  reason instead of dying inside addTrack. */
    fun muxerCanHold(videoMime: String?, audioMime: String?, sdkInt: Int): String? {
        val videoOk = when (videoMime) {
            "video/avc" -> true
            "video/hevc" -> sdkInt >= 29
            "video/av01" -> sdkInt >= 34
            else -> false
        }
        if (!videoOk) return "video codec $videoMime cannot be stored " +
            "in an MP4 film on this Android version"
        val audioOk = when (audioMime) {
            null, "audio/mp4a-latm", "audio/amr-nb", "audio/amr-wb",
            "audio/ac3", "audio/eac3" -> true
            else -> false
        }
        if (!audioOk) return "audio codec $audioMime cannot be stored " +
            "in an MP4 film on this Android version"
        return null
    }

    data class VerifyResult(
        val ok: Boolean,
        val problems: List<String>,
        /** Output size as % of the clips combined (100 = same bytes). */
        val sizePercent: Int
    )

    /**
     * Post-join no-crush verification. The joined film must read back
     * with the same resolution/rotation (no squeeze, no resize), about
     * the summed duration, and about the summed bytes — stream copy
     * keeps ~100% (only per-clip container overhead disappears). A
     * film that fails is deleted, never saved crushed to the gallery.
     */
    fun verifyOutput(
        expectedDurationUs: Long, actualDurationUs: Long,
        expectedWidth: Int, expectedHeight: Int,
        actualWidth: Int, actualHeight: Int,
        expectedRotationDeg: Int, actualRotationDeg: Int,
        expectedFps: Int, actualFps: Int,
        inputBytes: Long, outputBytes: Long
    ): VerifyResult {
        val problems = mutableListOf<String>()
        if (outputBytes <= 0L) problems.add("joined file is empty")
        val tolUs = maxOf(1_500_000L, expectedDurationUs / 10L)
        if (actualDurationUs <= 0L ||
            kotlin.math.abs(actualDurationUs - expectedDurationUs) > tolUs)
            problems.add("duration reads back " +
                "${formatDurationUs(actualDurationUs)}, expected about " +
                formatDurationUs(expectedDurationUs))
        if (actualWidth != expectedWidth || actualHeight != expectedHeight)
            problems.add("resolution reads back " +
                "${actualWidth}×${actualHeight}, expected " +
                "${expectedWidth}×${expectedHeight} (picture would be crushed)")
        if (actualRotationDeg != expectedRotationDeg)
            problems.add("rotation reads back ${actualRotationDeg}°, " +
                "expected ${expectedRotationDeg}°")
        if (expectedFps > 0 && actualFps > 0 &&
            kotlin.math.abs(actualFps - expectedFps) > 1)
            problems.add("frame rate reads back $actualFps fps, " +
                "expected $expectedFps fps")
        val sizePercent = if (inputBytes > 0L && outputBytes > 0L)
            ((outputBytes * 100L) / inputBytes).toInt() else 100
        if (inputBytes > 0L && sizePercent < 70)
            problems.add("joined file is only $sizePercent% of the " +
                "clips' bytes — samples were lost")
        if (inputBytes > 0L && sizePercent > 130)
            problems.add("joined file is $sizePercent% of the clips' " +
                "bytes — something was duplicated")
        return VerifyResult(problems.isEmpty(), problems, sizePercent)
    }

    /** Plain-words error for any joining failure. Class name + message
     *  in, human sentence out — the app must never crash or show a
     *  raw stack trace while attaching clips. */
    fun friendlyError(className: String, message: String?, clipName: String?): String {
        val where = if (clipName.isNullOrBlank()) "" else " (clip \"$clipName\")"
        val msg = message.orEmpty()
        return when {
            className.contains("OutOfMemory") ->
                "Not enough free memory to attach these clips$where. " +
                    "Close other apps and try again — nothing was saved."
            className.contains("Security") || msg.contains("permission", true) ->
                "FlowMobile lost permission to read a clip$where. " +
                    "Remove it and import it again — nothing was saved."
            msg.contains("No space", true) || msg.contains("ENOSPC", true) ->
                "Phone storage filled up while attaching clips. " +
                    "Free some space and try again — nothing was saved."
            className.contains("FileNotFound") ->
                "A clip file is missing$where — it may have been moved " +
                    "or deleted. Remove it and import again."
            else ->
                "Could not attach the clips$where: " +
                    (msg.ifBlank { className.substringAfterLast('.') }) +
                    ". Nothing was saved and your clips are unchanged."
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 KB"
        bytes < 1024L * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 ->
            String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> String.format(java.util.Locale.US, "%.2f GB",
            bytes / 1073741824.0)
    }

    // --- concat timestamp math ---

    /**
     * Start offset (microseconds) of each segment in the joined film:
     * segment i starts exactly where segments 0..i-1 end.
     * e.g. durations [8s, 8s, 8s] -> offsets [0, 8s, 16s].
     */
    fun segmentOffsetsUs(durationsUs: List<Long>): List<Long> {
        val offsets = ArrayList<Long>(durationsUs.size)
        var acc = 0L
        for (d in durationsUs) {
            offsets.add(acc)
            acc += d.coerceAtLeast(0L)
        }
        return offsets
    }

    fun totalDurationUs(durationsUs: List<Long>): Long =
        durationsUs.sumOf { it.coerceAtLeast(0L) }

    /**
     * Output presentation timestamp for one sample.
     *
     * Clips rarely start at PTS 0 (audio priming, edit lists), so each
     * segment is normalised by its own earliest sample PTS across its
     * tracks ([segmentStartUs]) — normalising per track instead would
     * shift audio against video inside the segment. The normalised
     * sample then lands at [segmentOffsetUs] + elapsed-in-segment.
     */
    fun outputPtsUs(segmentOffsetUs: Long, segmentStartUs: Long, samplePtsUs: Long): Long =
        segmentOffsetUs + (samplePtsUs - segmentStartUs)

    /**
     * Per-track monotonic guard. Container durations are rounded, so a
     * segment's last sample can land a few ms past the next segment's
     * planned start; MediaMuxer rejects non-increasing PTS on a track.
     * When that happens this shifter nudges the rest of that track in
     * the segment forward by the smallest amount that restores order
     * (last + [minStepUs]) instead of failing the whole join or
     * dropping frames. Samples already in order pass through untouched.
     */
    class MonotonicPts(private val minStepUs: Long) {
        private var lastOutUs: Long = Long.MIN_VALUE
        private var shiftUs: Long = 0L

        fun next(rawPtsUs: Long): Long {
            var out = rawPtsUs + shiftUs
            if (lastOutUs != Long.MIN_VALUE && out <= lastOutUs) {
                shiftUs += (lastOutUs + minStepUs.coerceAtLeast(1L)) - out
                out = rawPtsUs + shiftUs
            }
            lastOutUs = out
            return out
        }

        /** How far this track had to be nudged (0 = clean concat). */
        val totalShiftUs: Long get() = shiftUs
    }

    /** Smallest sane step between two video frames at [frameRate]. */
    fun videoMinStepUs(frameRate: Int): Long =
        if (frameRate > 0) (1_000_000L / frameRate).coerceAtLeast(1L) else 1_000L

    /** One AAC frame is 1024 samples; step = frame duration. */
    fun audioMinStepUs(sampleRate: Int): Long =
        if (sampleRate > 0) (1024L * 1_000_000L / sampleRate).coerceAtLeast(1L)
        else 1_000L

    // --- mismatch detection (the honest-refusal rules) ---

    /**
     * Every reason these clips cannot be stream-copy joined, in plain
     * words naming the clip and both values. Empty list = joinable.
     * Clip 1 is the reference; every later clip must match it.
     */
    fun mismatches(clips: List<ClipSpec>): List<String> {
        val problems = mutableListOf<String>()
        if (clips.size < MIN_CLIPS) {
            problems.add("Need at least $MIN_CLIPS clips to join — " +
                "you have ${clips.size}. Import the downloaded shots first.")
            return problems
        }
        if (clips.size > MAX_CLIPS) {
            problems.add("At most $MAX_CLIPS clips per film — " +
                "you have ${clips.size}. Remove the extras.")
            return problems
        }
        clips.forEachIndexed { i, c ->
            if (!c.hasVideo) problems.add(
                "Clip ${i + 1} (${c.name}) has no video track — " +
                    "it cannot be part of the film.")
            if (c.durationUs <= 0L) problems.add(
                "Clip ${i + 1} (${c.name}) reports no duration — " +
                    "the file may be damaged or still downloading.")
            if (c.hasVideo && (c.width <= 0 || c.height <= 0)) problems.add(
                "Clip ${i + 1} (${c.name}) reports no picture size — " +
                    "the file may be damaged.")
        }
        if (problems.isNotEmpty()) return problems

        val ref = clips[0]
        for (i in 1 until clips.size) {
            val c = clips[i]
            val label = "Clip ${i + 1} (${c.name})"
            if (c.videoMime != ref.videoMime) problems.add(
                "$label is ${c.videoMime} video but clip 1 is " +
                    "${ref.videoMime} — lossless join needs the same codec.")
            if (c.width != ref.width || c.height != ref.height) problems.add(
                "$label is ${c.width}×${c.height} but clip 1 is " +
                    "${ref.width}×${ref.height} — lossless join needs " +
                    "the same resolution. Re-download it at the same size.")
            if (c.frameRate > 0 && ref.frameRate > 0 &&
                kotlin.math.abs(c.frameRate - ref.frameRate) > 1) problems.add(
                "$label is ${c.frameRate} fps but clip 1 is " +
                    "${ref.frameRate} fps — lossless join needs the same frame rate.")
            if (c.sarWidth > 0 && c.sarHeight > 0 &&
                ref.sarWidth > 0 && ref.sarHeight > 0 &&
                (c.sarWidth * ref.sarHeight != ref.sarWidth * c.sarHeight))
                problems.add(
                    "$label has a different pixel shape " +
                        "(${c.sarWidth}:${c.sarHeight}) than clip 1 " +
                        "(${ref.sarWidth}:${ref.sarHeight}) — joining " +
                        "would squeeze the picture, so it refuses.")
            if (c.rotationDeg != ref.rotationDeg) problems.add(
                "$label is rotated ${c.rotationDeg}° but clip 1 is " +
                    "${ref.rotationDeg}° — join clips shot the same way up.")
            if (c.videoCsdHash != null && ref.videoCsdHash != null &&
                c.videoCsdHash != ref.videoCsdHash) problems.add(
                "$label has different video codec settings than clip 1 " +
                    "(same codec, different encoder setup) — lossless " +
                    "join cannot mix them.")
            if (c.hasAudio != ref.hasAudio) problems.add(
                if (ref.hasAudio)
                    "$label has no audio track but clip 1 does — the " +
                        "joined film would go silent part-way."
                else
                    "$label has an audio track but clip 1 does not — " +
                        "put a clip with sound first, or use silent clips only.")
            else if (c.hasAudio && ref.hasAudio) {
                if (c.audioMime != ref.audioMime) problems.add(
                    "$label audio is ${c.audioMime} but clip 1 audio is " +
                        "${ref.audioMime} — lossless join needs the same audio codec.")
                if (c.audioSampleRate != ref.audioSampleRate) problems.add(
                    "$label audio is ${c.audioSampleRate} Hz but clip 1 " +
                        "audio is ${ref.audioSampleRate} Hz.")
                if (c.audioChannels != ref.audioChannels) problems.add(
                    "$label audio has ${c.audioChannels} channel(s) but " +
                        "clip 1 audio has ${ref.audioChannels}.")
                if (c.audioCsdHash != null && ref.audioCsdHash != null &&
                    c.audioCsdHash != ref.audioCsdHash) problems.add(
                    "$label has different audio codec settings than clip 1.")
            }
        }
        return problems
    }

    fun canJoin(clips: List<ClipSpec>): Boolean = mismatches(clips).isEmpty()

    // --- reorder (pure, so the UI buttons are testable) ---

    /** Move item at [from] one step toward the front/back. Out-of-range
     *  moves return the list unchanged (first clip can't go up). */
    fun <T> moved(list: List<T>, from: Int, delta: Int): List<T> {
        val to = from + delta
        if (from !in list.indices || to !in list.indices) return list
        val copy = list.toMutableList()
        val item = copy.removeAt(from)
        copy.add(to, item)
        return copy
    }

    // --- filename + gallery path ---

    /**
     * "The Boy Who Flew! — Part 1" + "20261217_1830" ->
     * "The_Boy_Who_Flew_Part_1_20261217_1830.mp4".
     * Keeps unicode letters/digits, everything else becomes "_",
     * runs collapse, length capped so MediaStore never rejects it.
     * Blank/emoji-only titles fall back to "FlowMobile_film".
     */
    fun filmFileName(title: String, dateStamp: String): String {
        val cleaned = buildString {
            for (ch in title.trim()) {
                append(if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_')
            }
        }.replace(Regex("_+"), "_").trim('_', '-')
        val base = cleaned.ifBlank { "FlowMobile_film" }.take(60).trim('_', '-')
            .ifBlank { "FlowMobile_film" }
        val stamp = dateStamp.filter { it.isDigit() || it == '_' }
        return if (stamp.isBlank()) "$base.mp4" else "${base}_$stamp.mp4"
    }

    /** Where the user will find it in the gallery, in plain words. */
    fun galleryLocationText(): String =
        "Gallery → Movies → FlowMobile ($GALLERY_RELATIVE_PATH)"

    // --- display formatting ---

    /** 8_000_000 -> "8s", 40_500_000 -> "40.5s", 65_000_000 -> "1m 5s". */
    fun formatDurationUs(durationUs: Long): String {
        if (durationUs <= 0L) return "0s"
        val totalTenths = (durationUs + 50_000L) / 100_000L
        val minutes = totalTenths / 600L
        val seconds = (totalTenths % 600L) / 10L
        val tenth = totalTenths % 10L
        return when {
            minutes > 0L -> "${minutes}m ${seconds}s"
            tenth > 0L -> "$seconds.${tenth}s"
            else -> "${seconds}s"
        }
    }

    /** One-line clip meta for the join studio list. */
    fun clipMetaLine(spec: ClipSpec): String {
        val parts = mutableListOf<String>()
        parts.add(formatDurationUs(spec.durationUs))
        if (spec.hasVideo) parts.add("${spec.width}×${spec.height}")
        if (spec.frameRate > 0) parts.add("${spec.frameRate} fps")
        parts.add(if (spec.hasAudio) "sound" else "silent")
        return parts.joinToString(" · ")
    }
}
