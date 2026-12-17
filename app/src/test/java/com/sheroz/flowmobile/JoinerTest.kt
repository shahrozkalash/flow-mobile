package com.sheroz.flowmobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JoinerTest {

    private fun spec(
        name: String = "clip.mp4",
        durationUs: Long = 8_000_000L,
        videoMime: String? = "video/avc",
        width: Int = 720,
        height: Int = 1280,
        frameRate: Int = 24,
        rotationDeg: Int = 0,
        videoCsdHash: Int? = 111,
        audioMime: String? = "audio/mp4a-latm",
        audioSampleRate: Int = 48000,
        audioChannels: Int = 2,
        audioCsdHash: Int? = 222
    ) = Joiner.ClipSpec(name, durationUs, videoMime, width, height,
        frameRate, rotationDeg, videoCsdHash, audioMime,
        audioSampleRate, audioChannels, audioCsdHash)

    // --- timestamp math ---

    @Test fun segmentOffsetsAccumulate() {
        assertEquals(listOf(0L, 8_000_000L, 16_000_000L, 24_000_000L,
            32_000_000L),
            Joiner.segmentOffsetsUs(List(5) { 8_000_000L }))
        assertEquals(40_000_000L,
            Joiner.totalDurationUs(List(5) { 8_000_000L }))
        assertEquals(listOf(0L, 5_000_000L),
            Joiner.segmentOffsetsUs(listOf(5_000_000L, 7_500_000L)))
        assertEquals(emptyList<Long>(), Joiner.segmentOffsetsUs(emptyList()))
    }

    @Test fun outputPtsNormalisesSegmentStart() {
        // Clip 2 starts at PTS 40ms (audio priming); its first sample
        // must land exactly at the 8s segment offset, A/V together.
        assertEquals(8_000_000L,
            Joiner.outputPtsUs(8_000_000L, 40_000L, 40_000L))
        assertEquals(8_021_333L,
            Joiner.outputPtsUs(8_000_000L, 40_000L, 61_333L))
        assertEquals(0L, Joiner.outputPtsUs(0L, 0L, 0L))
    }

    @Test fun monotonicGuardNudgesOnlyOnOverlap() {
        val shifter = Joiner.MonotonicPts(minStepUs = 41_666L)
        assertEquals(0L, shifter.next(0L))
        assertEquals(41_666L, shifter.next(41_666L))
        assertEquals(0L, shifter.totalShiftUs)
        // Next segment's first sample lands before the previous
        // segment's last (rounded container duration): nudged to
        // last + one frame, and the rest of the track keeps the
        // same shift (no time compression).
        assertEquals(83_332L, shifter.next(33_332L))
        assertEquals(50_000L, shifter.totalShiftUs)
        assertEquals(124_998L, shifter.next(74_998L))
    }

    @Test fun minStepsFromRates() {
        assertEquals(41_666L, Joiner.videoMinStepUs(24))
        assertEquals(1_000L, Joiner.videoMinStepUs(0))
        assertEquals(21_333L, Joiner.audioMinStepUs(48000))
        assertEquals(1_000L, Joiner.audioMinStepUs(0))
    }

    // --- mismatch detection ---

    @Test fun matchingVeoClipsCanJoin() {
        val clips = List(5) { spec(name = "shot${it + 1}.mp4") }
        assertTrue(Joiner.mismatches(clips).isEmpty())
        assertTrue(Joiner.canJoin(clips))
        // Unknown fps / missing csd on one clip is not a mismatch.
        assertTrue(Joiner.canJoin(listOf(spec(),
            spec(frameRate = 0, videoCsdHash = null, audioCsdHash = null))))
        // 23.976 rounded to 24 vs 25 reported: within tolerance.
        assertTrue(Joiner.canJoin(listOf(spec(frameRate = 24),
            spec(frameRate = 25))))
    }

    @Test fun countRules() {
        assertTrue(Joiner.mismatches(listOf(spec()))
            .single().contains("at least 2"))
        assertTrue(Joiner.mismatches(List(6) { spec() })
            .single().contains("At most 5"))
    }

    @Test fun resolutionAndCodecMismatchNamed() {
        val problems = Joiner.mismatches(listOf(spec(),
            spec(name = "big.mp4", width = 1080, height = 1920)))
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("big.mp4"))
        assertTrue(problems[0].contains("1080×1920"))
        assertTrue(problems[0].contains("720×1280"))

        val codec = Joiner.mismatches(listOf(spec(),
            spec(videoMime = "video/hevc")))
        assertTrue(codec.single().contains("video/hevc"))
    }

    @Test fun fpsRotationCsdMismatch() {
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(frameRate = 30))).single().contains("30 fps"))
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(rotationDeg = 90))).single().contains("90°"))
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(videoCsdHash = 999))).single()
            .contains("different video codec settings"))
    }

    @Test fun audioMismatchNamed() {
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(audioMime = null))).single().contains("no audio"))
        assertTrue(Joiner.mismatches(listOf(spec(audioMime = null),
            spec())).single().contains("put a clip with sound first"))
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(audioSampleRate = 44100))).single().contains("44100"))
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(audioChannels = 1))).single().contains("1 channel"))
        // Both silent is fine.
        assertTrue(Joiner.canJoin(listOf(spec(audioMime = null),
            spec(audioMime = null))))
    }

    @Test fun brokenClipRefused() {
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(videoMime = null))).single().contains("no video track"))
        assertTrue(Joiner.mismatches(listOf(spec(),
            spec(durationUs = 0L))).single().contains("no duration"))
    }

    // --- reorder ---

    @Test fun reorderMovesAndClamps() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), Joiner.moved(list, 1, -1))
        assertEquals(listOf("a", "c", "b"), Joiner.moved(list, 1, 1))
        assertEquals(list, Joiner.moved(list, 0, -1))
        assertEquals(list, Joiner.moved(list, 2, 1))
        assertEquals(list, Joiner.moved(list, 9, -1))
    }

    // --- filename + gallery path ---

    @Test fun filmFileNameSanitised() {
        assertEquals("The_Boy_Who_Flew_20261217_1830.mp4",
            Joiner.filmFileName("The Boy Who Flew!", "20261217_1830"))
        assertEquals("FlowMobile_film_20261217_1830.mp4",
            Joiner.filmFileName("  🎬🎬  ", "20261217_1830"))
        assertEquals("FlowMobile_film.mp4",
            Joiner.filmFileName("", ""))
        assertEquals("a_b_c.mp4", Joiner.filmFileName("a/b\\c", ""))
        assertTrue(Joiner.filmFileName("x".repeat(200), "20261217_1830")
            .length <= 60 + 1 + 13 + 4)
        assertEquals("Movies/FlowMobile", Joiner.GALLERY_RELATIVE_PATH)
        assertTrue(Joiner.galleryLocationText().contains("Movies"))
    }

    // --- v0.6.1 crash / no-crush guards ---

    @Test fun bufferSizingCapped() {
        assertEquals(Joiner.MIN_BUFFER_BYTES, Joiner.bufferCapacityFor(1000L))
        assertEquals(5_000_000, Joiner.bufferCapacityFor(5_000_000L))
        assertNull(Joiner.bufferCapacityFor(0L))
        assertNull(Joiner.bufferCapacityFor(-5L))
        // Corrupt/huge sample refuses instead of OOM-crashing.
        assertNull(Joiner.bufferCapacityFor(Joiner.MAX_SAMPLE_BYTES + 1))
        assertNull(Joiner.bufferCapacityFor(Long.MAX_VALUE))
        // Untrusted container hint clamped both ways.
        assertEquals(Joiner.MIN_BUFFER_BYTES, Joiner.initialBufferCapacity(0))
        assertEquals(Joiner.MAX_INITIAL_BUFFER_BYTES,
            Joiner.initialBufferCapacity(Int.MAX_VALUE))
    }

    @Test fun freeSpaceMath() {
        val clips = listOf(10_000_000L, 10_000_000L)
        assertTrue(Joiner.requiredFreeBytes(clips) > 20_000_000L)
        assertTrue(Joiner.hasEnoughSpace(100_000_000L, clips))
        assertTrue(!Joiner.hasEnoughSpace(20_000_000L, clips))
        // Unknown sizes still demand real space.
        assertTrue(Joiner.requiredFreeBytes(listOf(0L, 0L)) >= 64L * 1024 * 1024)
    }

    @Test fun sarMismatchRefusesNoSqueeze() {
        val problems = Joiner.mismatches(listOf(
            spec().copy(sarWidth = 1, sarHeight = 1),
            spec().copy(sarWidth = 4, sarHeight = 3)))
        assertTrue(problems.single().contains("squeeze"))
        // Same ratio expressed differently is fine; unknown is fine.
        assertTrue(Joiner.canJoin(listOf(
            spec().copy(sarWidth = 2, sarHeight = 2),
            spec().copy(sarWidth = 1, sarHeight = 1))))
        assertTrue(Joiner.canJoin(listOf(spec(),
            spec().copy(sarWidth = 4, sarHeight = 3))))
    }

    @Test fun muxerCodecSupport() {
        assertNull(Joiner.muxerCanHold("video/avc", "audio/mp4a-latm", 26))
        assertNull(Joiner.muxerCanHold("video/hevc", null, 29))
        assertTrue(Joiner.muxerCanHold("video/hevc", null, 28) != null)
        assertTrue(Joiner.muxerCanHold("video/x-vnd.on2.vp9", null, 34) != null)
        assertTrue(Joiner.muxerCanHold("video/av01", null, 33) != null)
        assertNull(Joiner.muxerCanHold("video/av01", null, 34))
        assertTrue(Joiner.muxerCanHold("video/avc", "audio/opus", 34) != null)
    }

    @Test fun verifyOutputNoCrush() {
        val ok = Joiner.verifyOutput(40_000_000L, 39_900_000L,
            720, 1280, 720, 1280, 0, 0, 24, 24, 20_000_000L, 19_800_000L)
        assertTrue(ok.ok); assertEquals(99, ok.sizePercent)
        // Squeezed resolution fails.
        assertTrue(!Joiner.verifyOutput(40_000_000L, 40_000_000L,
            720, 1280, 720, 960, 0, 0, 24, 24, 20_000_000L, 19_800_000L).ok)
        // Lost samples (size collapse) fails.
        assertTrue(!Joiner.verifyOutput(40_000_000L, 40_000_000L,
            720, 1280, 720, 1280, 0, 0, 24, 24, 20_000_000L, 5_000_000L).ok)
        // Short duration fails; empty fails.
        assertTrue(!Joiner.verifyOutput(40_000_000L, 20_000_000L,
            720, 1280, 720, 1280, 0, 0, 24, 24, 20_000_000L, 19_000_000L).ok)
        assertTrue(!Joiner.verifyOutput(40_000_000L, 40_000_000L,
            720, 1280, 720, 1280, 0, 0, 24, 24, 20_000_000L, 0L).ok)
    }

    @Test fun friendlyErrorsPlain() {
        assertTrue(Joiner.friendlyError("java.lang.OutOfMemoryError",
            null, "a.mp4").contains("memory"))
        assertTrue(Joiner.friendlyError("java.lang.SecurityException",
            "denied", "a.mp4").contains("permission"))
        assertTrue(Joiner.friendlyError("java.io.IOException",
            "No space left on device", null).contains("storage"))
        assertTrue(Joiner.friendlyError("java.io.FileNotFoundException",
            null, "a.mp4").contains("missing"))
    }

    // --- display ---

    @Test fun durationFormatting() {
        assertEquals("8s", Joiner.formatDurationUs(8_000_000L))
        assertEquals("40s", Joiner.formatDurationUs(40_000_000L))
        assertEquals("40.5s", Joiner.formatDurationUs(40_500_000L))
        assertEquals("1m 5s", Joiner.formatDurationUs(65_000_000L))
        assertEquals("0s", Joiner.formatDurationUs(0L))
        assertEquals("8s · 720×1280 · 24 fps · sound",
            Joiner.clipMetaLine(spec()))
        assertEquals("8s · 720×1280 · silent",
            Joiner.clipMetaLine(spec(frameRate = 0, audioMime = null)))
    }
}
