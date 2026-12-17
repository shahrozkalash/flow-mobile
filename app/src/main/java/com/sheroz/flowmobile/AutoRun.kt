package com.sheroz.flowmobile

import android.content.Context
import android.os.SystemClock
import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared state for optional full-auto mode (v2).
 *
 * Safety model, clean-room:
 *  - OFF by default. Only MainActivity can arm a run, after a fresh
 *    confirmation dialog. There is no exported intent, receiver, or
 *    activity that arms it, so no other app can start a run.
 *  - A run is a local queue (shot index + prompt) with a 30-minute
 *    expiry, max 5 shots / 50 credits, one Generate tap per shot.
 *  - The tapped flag is persisted BEFORE the tap, so a crash or service
 *    restart can never re-tap Generate for the same shot.
 *  - Status (armed/idle, current shot, last action, last stop reason,
 *    diagnostic labels) is stored locally only. Prompt text is never
 *    written to the status/diagnostic fields.
 */
object AutoRun {
    const val FLOW_PACKAGE = "com.google.android.apps.labs.whisk"
    const val PREFS = "flowmobile"
    const val KEY_QUEUE = "auto_queue_json"
    const val KEY_HEARTBEAT = "auto_heartbeat_ms"
    const val KEY_PROJECT = "project_json"

    const val MAX_SHOTS = 5
    const val CREDITS_PER_SHOT = 10
    const val MAX_CREDITS = 50
    // 60 min: 5 continuity shots (image gen + animate + video gen up to
    // the 5-min result timeout + pacing) cannot fit 30 min; expiry
    // mid-run was a guaranteed incomplete film. STOP still disarms instantly.
    const val ARM_EXPIRY_MS = 60L * 60L * 1000L
    const val HEARTBEAT_FRESH_MS = 60_000L
    const val PACING_MIN_MS = 25_000L
    const val PACING_MAX_MS = 70_000L
    const val PROMPT_WAIT_TIMEOUT_MS = 180_000L
    const val GENERATE_WAIT_TIMEOUT_MS = 90_000L
    const val RESULT_WAIT_TIMEOUT_MS = 300_000L
    const val RESULT_MIN_WAIT_MS = 20_000L
    const val VIDEO_MODE_WAIT_TIMEOUT_MS = 30_000L
    const val SUBMIT_SETTLE_MS = 10_000L
    const val LOADING_WAIT_TIMEOUT_MS = 60_000L
    const val NEW_PROJECT_WAIT_TIMEOUT_MS = 20_000L
    // No-progress watchdog (v0.6.2, Sheroz stuck-on-home test): any
    // non-generating state unchanged this long stops visibly with
    // diagnostics instead of sitting silent. Home wait is tighter.
    const val NO_PROGRESS_TIMEOUT_MS = 30_000L
    const val HOME_WAIT_TIMEOUT_MS = 20_000L
    const val SETTINGS_WAIT_TIMEOUT_MS = 60_000L
    const val SETTINGS_SETTLE_MS = 2_500L
    const val MAX_SETTINGS_VERIFICATIONS = 2
    // Image-credit caps even when confirmed: per image and per run,
    // so continuity can never silently double the day's spend.
    const val MAX_IMAGE_CREDITS_PER_SHOT = 10
    const val MAX_IMAGE_CREDITS_PER_RUN = 50

    /**
     * Credit truth, recording-calibrated 2026-12-17: cost IS shown in
     * Flow's settings sheet — header "Generating will use 10 AI credits"
     * for Veo 3.1 - Lite at x1 (x4 = 40), and the model list shows
     * "Omni 1.2 Flash / 24 credits / video" vs "Veo 3.1 - Lite /
     * 10 credits / video". Auto mode never selects Omni.
     */
    const val CREDIT_NOTE =
        "Flow shows: Veo 3.1 - Lite 10 AI credits/video at x1 " +
            "(Omni 1.2 Flash is 24 — auto mode never uses it). 50 free/day = 5 clips."

    // Strong continuity (v0.3.0): image-first per shot, then animate.
    // Stage per shot; video credits are only spent from VIDEO_PENDING
    // after Veo/x1/10-credit settings verification, as before.
    const val STAGE_IMAGE_PENDING = "image_pending"
    const val STAGE_IMAGE_DONE = "image_done"
    const val STAGE_VIDEO_PENDING = "video_pending"
    const val STAGE_VIDEO_DONE = "video_done"
    const val STAGE_FAILED = "failed"
    val STAGES = listOf(STAGE_IMAGE_PENDING, STAGE_IMAGE_DONE,
        STAGE_VIDEO_PENDING, STAGE_VIDEO_DONE, STAGE_FAILED)
    /**
     * Animate/reference entry points: EXACT labels only. This UI path
     * is NOT yet calibrated from Sheroz's screenshots, so auto mode
     * taps one only if exactly one is visible; none/ambiguous = stop
     * visibly with diagnostics, shot stays image_done, no video
     * credits spent. Never invent a tap sequence for unknown screens.
     */
    // "animate photo" removed (red team): it is also a Flow HOME card and
    // the parent-label filter could not reliably exclude it. Re-add only
    // after screenshot calibration of the finished-image options.
    val ANIMATE_LABELS = setOf("animate", "turn into video",
        "make video", "use as reference", "add to prompt")
    const val IMAGE_CREDIT_NOTE =
        "First-frame images (Nano Banana 3): cost is unknown until Flow's " +
            "settings sheet is read in Image mode. Auto mode stops before " +
            "submitting an image if the sheet shows more than 0 AI credits " +
            "and you have not confirmed image credits in the arm dialog. " +
            "Videos stay Veo 3.1 - Lite, 10 each, max 50."

    const val PHASE_WAIT_FOR_PROMPT = "WAIT_FOR_PROMPT"
    const val PHASE_ANIMATE = "ANIMATE"
    const val PHASE_VERIFY_SETTINGS = "VERIFY_SETTINGS"
    const val PHASE_FIND_SUBMIT = "FIND_SUBMIT"
    const val PHASE_WAIT_RESULT = "WAIT_RESULT"
    const val PHASE_PACING = "PACING"
    const val PHASE_DONE = "DONE"

    // Settings-sheet verification steps (persisted, one tap each).
    const val SETTINGS_STEP_OPEN_SHEET = "OPEN_SHEET"
    const val SETTINGS_STEP_CHECK_SHEET = "CHECK_SHEET"
    const val SETTINGS_STEP_CLOSE_SHEET = "CLOSE_SHEET"

    /**
     * Exact-match submit allowlist (case-insensitive, whole label only).
     * Screenshot-calibrated 2026-12-17: "Create" is NOT here — in Sheroz's
     * Flow app "✦ Create" on the project screen only opens the composer,
     * and the real submit is an icon-only arrow (→) in the composer.
     * Treating "Create" as submit could tap it instead of submitting, or
     * loop. It is navigation only, see [CREATE_NAV_LABEL].
     */
    val SUBMIT_LABELS = setOf("submit", "send", "generate", "generate video", "create video")
    // Bare "save" removed (red team): any Save button in the window qualified.
    val DOWNLOAD_LABELS = setOf("download")

    /** Navigation only: opens the composer from the project screen. Never submit. */
    const val CREATE_NAV_LABEL = "create"

    /**
     * Composer mode-pill tabs, recording-calibrated: Image selected
     * shows icon+text "Image" with an icon-only video-camera tab beside
     * it; tapping that expands the pill so the selected tab shows
     * icon+text "Video" and Image becomes icon-only. Exact "video"
     * only — the project filter tab "Videos" must never match this.
     */
    val VIDEO_TAB_LABELS = setOf("video")
    const val IMAGE_TAB_LABEL = "image"

    /**
     * Flow HOME screen cues (recording): title "Google Flow", cards
     * "Edit video" / "Edit photo" / "Animate photo", section
     * "Projects" with a "+ New" button. Auto-run starts a FRESH
     * project via "+ New" (once per run) and must never tap the
     * Edit/Animate cards, an existing project card, or the banner OK.
     */
    // v0.6.2 root cause: ONLY "+ new" matched, but the real button's
    // accessibility label is a variant (icon node separate from a
    // "New" text node, "+New", or a "New project" description), so
    // home was never recognised and the run sat silent. Variants are
    // safe here because home cues + right-side region + exactly-one
    // candidate are also required before any tap.
    val NEW_PROJECT_LABELS = setOf(
        "+ new", "new", "+new", "new project", "+ new project",
        "create new project", "start new project", "create project"
    )
    const val HOME_PROJECTS_LABEL = "projects"
    val HOME_PROJECTS_LABELS = setOf("projects", "your projects", "my projects")
    const val HOME_TITLE_LABEL = "google flow"
    val NEVER_TAP_HOME_LABELS = setOf("edit video", "edit photo", "animate photo", "ok")

    /** Project filter tabs under the title. NOT mode selectors; never tap. */
    val PROJECT_FILTER_TAB_LABELS = setOf("all", "images", "videos")

    /** Composer hint seen in Sheroz's screenshot. */
    const val COMPOSER_HINT = "what do you want to make?"

    /**
     * Model-label cues: Nano Banana = image mode; "Veo 3.1 - Lite"
     * (Sheroz's video composer, 10 credits/video) is the ONLY model
     * auto mode may submit with. "Omni 1.2 Flash" (24 credits/video,
     * settings-sheet model list) is a wrong-model cue: it never
     * confirms a submittable state and its row is never tapped.
     */
    val IMAGE_MODEL_PHRASES = listOf("nano banana")
    // Red team: bare "veo 3.1" matched "Veo 3.1 - Lite Pro/Ultra" and
    // bare "omni" matched "insomnia". Lite-only + word-boundary Omni.
    val VEO_MODEL_PHRASES = listOf("veo 3.1 lite", "veo3.1 lite")
    val OMNI_MODEL_PHRASES = listOf("omni 1.2")
    // Anchor-row labels only (geometric submit); NOT a submit approval.
    val VIDEO_MODEL_PHRASES = VEO_MODEL_PHRASES + OMNI_MODEL_PHRASES

    /** Settings sheet header cue; sheet present = never fill/submit. */
    const val SETTINGS_SHEET_PHRASE = "generating will use"
    val ASPECT_LABELS = setOf("9:16", "16:9")
    val OUTPUT_COUNT_LABELS = setOf("x1", "x2", "x3", "x4")

    /**
     * Hard-stop denylist. Checked on every screen BEFORE any fill or tap.
     * If any of these is visible, the run disarms and never taps through.
     * "buy" is matched as a whole word in [denyReason], not as a substring.
     */
    val DENY_PHRASES = listOf(
        "sign in", "log in", "login", "verify you are human", "captcha",
        "recaptcha", "payment", "subscribe", "subscription", "upgrade",
        "buy", "allow access", "permission", "choose an account",
        "choose account", "select an account", "account chooser",
        "not enough credits", "insufficient credits", "out of credits",
        "something went wrong", "an error occurred",
        // Synonyms + localized (red team: English-only list evaded).
        "continue with google", "verify it s you", "verify its you",
        "2 step verification", "two step verification", "i m not a robot",
        "im not a robot", "get ai credits", "buy credits", "buying credits",
        "purchase", "pay now", "checkout", "billing", "add payment",
        "daily limit reached", "limit reached", "upgrade to continue",
        "enter your password", "forgot password", "one time code",
        "verification code", "otp",
        "سائن ان", "لاگ ان", "پاس ورڈ", "ادائیگی", "خریدیں",
        "سبسکرائب", "اجازت دیں", "اکاؤنٹ منتخب", "کیپچا",
        "साइन इन", "लॉग इन", "पासवर्ड", "भुगतान", "खरीदें",
        "تسجيل الدخول", "كلمة المرور", "الدفع", "اشتراك"
    )

    val GENERATING_PHRASES = listOf(
        "generating", "creating your video", "creating video", "in queue",
        "queued", "please wait", "working on it"
    )

    val RESULT_PHRASES = listOf(
        "your video is ready", "video is ready", "generation complete",
        "download your video", "ready to download"
    )

    data class AutoShot(
        val index: Int,
        val prompt: String,
        val imagePrompt: String = "",
        var stage: String = STAGE_VIDEO_PENDING,
        var imageTapped: Boolean = false,
        var imageModeTapped: Boolean = false,
        var imageModeTapAt: Long = 0L,
        var imageModeVerified: Boolean = false,
        var imageSettingsVerified: Boolean = false,
        var imageFillVerified: Boolean = false,
        var animateTapped: Boolean = false,
        var imageSettingsOpenTapped: Boolean = false,
        var imageSettingsCloseTapped: Boolean = false,
        var imageSettingsCountTapped: Boolean = false,
        var imageSettingsAspectTapped: Boolean = false,
        var imageSettingsLastTapAt: Long = 0L,
        var imageSettingsBackTapped: Boolean = false,
        var imageHeaderCredits: Int = -1,
        var tapped: Boolean = false,
        var downloadTapped: Boolean = false,
        // Screenshot-calibration guards, persisted before each tap so a
        // crash/restart can never repeat a navigation/mode/submit tap.
        var createNavTapped: Boolean = false,
        // Back closing the settings sheet can also close the composer;
        // one Create tap reopens it without re-verifying settings.
        var sheetReopenTapped: Boolean = false,
        var videoModeTapped: Boolean = false,
        var videoModeTapAt: Long = 0L,
        var videoModeVerified: Boolean = false,
        var fillVerified: Boolean = false,
        var sawGenerating: Boolean = false,
        var generatingGoneAt: Long = 0L,
        var submitMethod: String = "",
        // Failed/refunded baseline: count of failed cards seen BEFORE
        // this shot's submit, so a pre-existing failed card in an old
        // project is ignored and only a NEW failure stops the run.
        var failedBaselineCount: Int = -1,
        var failedBaselineNoted: Boolean = false
    )

    data class Queue(
        var armed: Boolean = false,
        var armedAt: Long = 0L,
        var expiresAt: Long = 0L,
        var armedElapsedMs: Long = 0L,
        var expiresElapsedMs: Long = 0L,
        var pos: Int = 0,
        var phase: String = PHASE_DONE,
        var phaseStartedAt: Long = 0L,
        var nextShotAt: Long = 0L,
        var lastAction: String = "Auto mode has never run.",
        var stopReason: String = "",
        var diagLabels: String = "",
        // Home-screen guard, persisted before the tap: "+ New" starts a
        // fresh project at most once per RUN, never per shot.
        var newProjectTapped: Boolean = false,
        var newProjectTapAt: Long = 0L,
        // "Loading..." wait clock; 0 = not currently loading.
        var loadingSinceAt: Long = 0L,
        // Plan aspect (9:16 / 16:9 only) verified in the settings sheet.
        var aspect: String = "9:16",
        // Settings verification state, persisted before every tap so a
        // crash/restart can never repeat a settings tap blindly.
        var settingsVerified: Boolean = false,
        var settingsVerifyCount: Int = 0,
        var settingsStep: String = SETTINGS_STEP_OPEN_SHEET,
        var settingsStartedAt: Long = 0L,
        var settingsLastTapAt: Long = 0L,
        var settingsOpenTapped: Boolean = false,
        var settingsAspectTapped: Boolean = false,
        var settingsCountTapped: Boolean = false,
        var settingsModelDropdownTapped: Boolean = false,
        var settingsModelRowTapped: Boolean = false,
        var settingsCloseTapped: Boolean = false,
        var settingsBackTapped: Boolean = false,
        var settingsHeaderVerified: Boolean = false,
        var settingsAspectVerified: Boolean = false,
        // Strong continuity: image-first queue (default ON from UI).
        var continuityMode: Boolean = true,
        var imageCreditsSpent: Int = 0,
        // Explicit user choice to run inside the project Flow is
        // already in; otherwise a fresh + New project is required.
        var useCurrentProject: Boolean = false,
        // No-progress watchdog state, persisted so a restart cannot
        // reset the clock and sit silent again.
        var watchKey: String = "",
        var watchSinceAt: Long = 0L,
        var homeSeenAt: Long = 0L,
        // User explicitly confirmed paying image credits if Flow's
        // Image-mode sheet shows > 0. Default false = stop instead.
        var imageCreditsConfirmed: Boolean = false,
        // v0.6.5 sheet-close ladder (Back -> composer row toggle ->
        // swipe down), persisted before each attempt with a settle
        // grace after every attempt. Reset when sheet verified gone.
        var sheetCloseAttempts: Int = 0,
        var sheetCloseLastAt: Long = 0L,
        // Last 5 steps with clock times, for self-diagnosing stops.
        var stepTrace: String = "",
        val shots: MutableList<AutoShot> = mutableListOf()
    ) {
        val currentShot: AutoShot? get() = shots.getOrNull(pos)
        val totalCredits: Int get() = shots.size * CREDITS_PER_SHOT
    }

    /**
     * Hardened normalization (red team): NFKC, zero-width/bidi/format
     * chars stripped, Cyrillic/Greek homoglyphs mapped to Latin,
     * NBSP and -_/ treated as space, apostrophes dropped. Without
     * this, "Sign\u200Bin" / "S\u0456gn in" evaded the denylist.
     */
    fun normalizeLabel(raw: CharSequence?): String {
        if (raw == null) return ""
        var t = Normalizer.normalize(raw.toString(), Normalizer.Form.NFKC)
        t = t.replace(Regex("[\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF\u00AD]"), "")
        val confusables = mapOf(
            '\u0430' to 'a', '\u0435' to 'e', '\u043E' to 'o', '\u0440' to 'p',
            '\u0441' to 'c', '\u0445' to 'x', '\u0456' to 'i', '\u0455' to 's',
            '\u0458' to 'j', '\u04BB' to 'h', '\u03B1' to 'a', '\u03BF' to 'o',
            '\u03B5' to 'e', '\u03B9' to 'i', '\u03BA' to 'k', '\u03BD' to 'v',
            '\u03C1' to 'p', '\u03C4' to 't', '\u03C7' to 'x'
        )
        t = t.map { confusables[it.lowercaseChar()] ?: it }.joinToString("")
        return t.trim().lowercase()
            .replace("\u00D7", "x").replace("\u2715", "x")
            .replace(Regex("[-_/]"), " ")
            .replace("'", "").replace("\u2019", "")
            .replace(Regex("\\s+"), " ")
    }

    /** True if [label] is a long verbatim echo of our own prompt text. */
    fun isPromptEcho(label: String, currentPrompt: String): Boolean {
        val l = normalizeLabel(label)
        if (l.length < 20) return false
        return l in normalizeLabel(currentPrompt)
    }

    /** Output-count tokens anywhere in a label, e.g. "Veo · x4 · 9:16" -> {4}. */
    fun outputCountTokens(labels: List<String>): Set<Int> {
        val out = mutableSetOf<Int>()
        val re = Regex("\\bx([1-4])\\b")
        for (raw in labels) for (m in re.findAll(normalizeLabel(raw))) {
            m.groupValues[1].toIntOrNull()?.let { out.add(it) }
        }
        return out
    }

    /**
     * v0.6.4 (Sheroz real sheet): aspect/count segment labels are
     * custom-drawn and NOT exposed to accessibility. The only count
     * evidence is the composer combined label, e.g. "nano banana 3 x1"
     * / "veo 3.1 lite x1". A word-boundary x-token in a model label is
     * the selected-count proof; standalone x1..x4 option labels (when
     * exposed at all) prove nothing about selection.
     */
    fun combinedCountTokens(labels: List<String>): Set<Int> {
        val out = mutableSetOf<Int>()
        val re = Regex("\\bx([1-4])\\b")
        for (raw in labels) {
            val label = normalizeLabel(raw)
            val isModel = IMAGE_MODEL_PHRASES.any { it in label } ||
                VEO_MODEL_PHRASES.any { it in label } ||
                OMNI_MODEL_PHRASES.any { it in label }
            if (!isModel) continue
            for (m in re.findAll(label)) {
                m.groupValues[1].toIntOrNull()?.let { out.add(it) }
            }
        }
        return out
    }

    /** Selected output count from combined model label, null if
     *  missing or conflicting (x1 and x4 both claimed). */
    fun combinedCountProof(labels: List<String>): Int? {
        val tokens = combinedCountTokens(labels)
        return if (tokens.size == 1) tokens.first() else null
    }

    /** Sheet aspect rows as drawn by Flow (Sheroz recordings):
     *  image sheet 5 cells, video sheet 2 cells. */
    val IMAGE_SHEET_ASPECTS = listOf("16:9", "4:3", "1:1", "3:4", "9:16")
    val VIDEO_SHEET_ASPECTS = listOf("16:9", "9:16")
    const val SHEET_ROW_ASPECT = 0
    const val SHEET_ROW_COUNT = 1
    const val SHEET_COUNT_CELLS = 4

    data class SheetTapPoint(val x: Int, val y: Int, val diag: String)

    /**
     * Geometric centre of a sheet segment cell, derived only from
     * exposed anchors: header node bounds (top) and model-row node
     * bounds (bottom). Aspect row sits 1/3 of the header->model gap,
     * count row 2/3 (equal row spacing in both recordings); the
     * segmented container spans 4%..96% of screen width. Returns
     * null when geometry is unsafe (anchors missing/inverted/gap
     * implausible) so the caller stops visibly instead of guessing
     * a tap outside the sheet.
     */
    fun sheetSegmentPoint(
        screenW: Int, screenH: Int,
        headerTop: Int, headerBottom: Int,
        modelTop: Int, modelBottom: Int,
        cells: Int, index: Int, row: Int
    ): SheetTapPoint? {
        if (screenW <= 0 || screenH <= 0) return null
        if (cells !in 2..5 || index !in 0 until cells) return null
        if (row != SHEET_ROW_ASPECT && row != SHEET_ROW_COUNT) return null
        val headerCenter = (headerTop + headerBottom) / 2
        val modelCenter = (modelTop + modelBottom) / 2
        val gap = modelCenter - headerCenter
        // Anchors must be a plausible bottom sheet: header in lower
        // 2/3, model below it, row gap a sane fraction of screen.
        if (headerCenter < screenH * 30 / 100) return null
        if (modelCenter > screenH * 99 / 100) return null
        if (gap < screenH * 12 / 100 || gap > screenH * 50 / 100) return null
        if (headerBottom <= headerTop || modelBottom <= modelTop) return null
        val rowY = headerCenter + gap * (row + 1) / 3
        if (rowY <= headerBottom || rowY >= modelTop) return null
        val left = screenW * 4 / 100
        val right = screenW * 96 / 100
        val x = left + (right - left) * (2 * index + 1) / (2 * cells)
        if (x <= left || x >= right) return null
        val diag = "sheet geometry: header ${headerCenter * 100 / screenH}%," +
            " model ${modelCenter * 100 / screenH}%, row ${rowY * 100 / screenH}%," +
            " cell ${index + 1}/$cells at ${x * 100 / screenW}% width"
        return SheetTapPoint(x, rowY, diag)
    }

    // v0.6.5 measured screen-fraction fallback (Sheroz 720x1600
    // frames, 17 Dec): header centre 69.8%H, aspect row centre
    // 75.7%H, count row 83.3%H, model row 90.2%H, composer model
    // row 60.6%H. Used ONLY when anchor geometry is unavailable but
    // header+token+model proof already passed, so aspect geometry
    // uncertainty alone never dead-stops a correctly-set sheet.
    fun sheetSegmentPointMeasured(
        screenW: Int, screenH: Int, cells: Int, index: Int, row: Int
    ): SheetTapPoint? {
        if (screenW <= 0 || screenH <= 0) return null
        if (cells !in 2..5 || index !in 0 until cells) return null
        if (row != SHEET_ROW_ASPECT && row != SHEET_ROW_COUNT) return null
        val rowY = screenH * (if (row == SHEET_ROW_ASPECT) 757 else 833) / 1000
        val left = screenW * 4 / 100
        val right = screenW * 96 / 100
        val x = left + (right - left) * (2 * index + 1) / (2 * cells)
        return SheetTapPoint(x, rowY,
            "sheet geometry measured-fallback: row ${rowY * 100 / screenH}%," +
                " cell ${index + 1}/$cells at ${x * 100 / screenW}% width")
    }

    /** Sheet-close ladder order; null = all methods exhausted. */
    val SHEET_CLOSE_METHODS = listOf("back", "composer-row", "swipe-down")
    fun nextSheetCloseMethod(attempts: Int): String? =
        SHEET_CLOSE_METHODS.getOrNull(attempts)

    /** Append one timestamped step, keep last 5 lines. */
    fun appendStepTrace(trace: String, clock: String, step: String): String {
        val line = "$clock $step".take(180)
        val lines = (trace.lines().filter { it.isNotBlank() } + line)
        return lines.takeLast(5).joinToString("\n")
    }

    /** Short exact stop reason for the toast (never generic). */
    fun shortStopReason(reason: String): String {
        val clean = reason.replace(Regex("\\s+"), " ").trim()
            .removePrefix("Stopped: ").removePrefix("Stopped ")
        val first = clean.substringBefore(". ").trim()
        return ("FlowMobile stopped: " + first).take(160)
    }

    fun aspectTokens(labels: List<String>): Set<String> =
        labels.flatMap { raw ->
            Regex("\\b(9:16|16:9)\\b").findAll(normalizeLabel(raw)).map { it.value }
        }.toSet()

    fun isSubmitLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in SUBMIT_LABELS
    fun isDownloadLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in DOWNLOAD_LABELS
    fun isCreateNavLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) == CREATE_NAV_LABEL
    fun isAnimateLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in ANIMATE_LABELS
    fun isVideoTabLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in VIDEO_TAB_LABELS
    fun isImageTabLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) == IMAGE_TAB_LABEL
    fun isNewProjectLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in NEW_PROJECT_LABELS
    fun isNeverTapHomeLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in NEVER_TAP_HOME_LABELS
    fun isProjectFilterTabLabel(raw: CharSequence?): Boolean =
        normalizeLabel(raw) in PROJECT_FILTER_TAB_LABELS

    /** "Loading..." screen after tapping a project / + New: wait, tap nothing. */
    fun isLoading(labels: List<String>, currentPrompt: String): Boolean {
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        return labels.any { raw ->
            val label = normalizeLabel(raw)
            label.isNotBlank() &&
                !(promptPrefix.isNotBlank() && promptPrefix in label) &&
                (label == "loading" || label.startsWith("loading...") || label.startsWith("loading…"))
        }
    }

    /**
     * Flow home screen: "Projects" section plus a "+ New"/"New" button,
     * with the "Google Flow" title or an Edit/Animate card as a second
     * cue, so a stray "New" elsewhere cannot trigger home navigation.
     */
    fun isHomeScreen(labels: List<String>): Boolean {
        val normalized = labels.map { normalizeLabel(it) }
        val hasProjects = normalized.any { it in HOME_PROJECTS_LABELS }
        val hasHomeCue = HOME_TITLE_LABEL in normalized ||
            normalized.any { it in NEVER_TAP_HOME_LABELS && it != "ok" }
        // Do NOT require a recognised +New label: if the button's
        // label is an unknown variant, home must still be recognised
        // so the run stops visibly with diagnostics (or taps the
        // robust candidate search) instead of waiting silently.
        return hasProjects && hasHomeCue
    }

    /** Watchdog: true when [key] has been unchanged past the limit. */
    fun watchdogExpired(key: String, watchKey: String, watchSinceAt: Long,
                        now: Long, timeoutMs: Long = NO_PROGRESS_TIMEOUT_MS): Boolean =
        key.isNotBlank() && key == watchKey && watchSinceAt > 0L &&
            now - watchSinceAt > timeoutMs

    /**
     * Arm-dialog summary that matches the toggles EXACTLY (v0.6.2:
     * dialog said fresh-project while Use-current was ON).
     */
    fun armSummary(shotCount: Int, shotIndexes: List<Int>, aspect: String,
                   continuityMode: Boolean, imageCreditsConfirmed: Boolean,
                   useCurrentProject: Boolean): String {
        val credits = shotCount * CREDITS_PER_SHOT
        val projectLine = if (useCurrentProject)
            "Use current project ON: if Flow is already inside a project, auto-run " +
            "uses that project. If Flow is on its HOME screen, auto-run still taps " +
            "+ New once for a fresh project (never an existing project card)."
        else
            "Use current project OFF: auto-run must start from Flow home and taps " +
            "+ New once for a fresh project; it will not submit into an existing project."
        val continuityLine = if (continuityMode)
            "Continuity mode ON — image first, then animate. Image credits " +
            (if (imageCreditsConfirmed) "ALLOWED by you (cost read from Flow's sheet first)."
             else "NOT allowed: stops before a paid first-frame image.")
        else "Continuity mode OFF — video-only from text, weaker continuity."
        return "Shots this run: $shotCount (shots ${shotIndexes.joinToString(", ")})" +
            (if (shotCount == 1) " — Test 1 shot." else ".") + "\n" +
            "Video credits: up to $credits (max $MAX_CREDITS per run). $CREDIT_NOTE\n" +
            "$projectLine\n$continuityLine\nAspect: $aspect (verified in Flow's sheet: " +
            "Veo 3.1 - Lite, x1, header must say 10 AI credits; Omni never selected)."
    }

    fun isImageModelLabel(raw: CharSequence?): Boolean {
        val label = normalizeLabel(raw)
        return IMAGE_MODEL_PHRASES.any { it in label }
    }

    fun isVideoModelLabel(raw: CharSequence?): Boolean {
        val label = normalizeLabel(raw)
        return VIDEO_MODEL_PHRASES.any { it in label }
    }

    /** Only Veo may be submitted with; Omni (24 credits) never. */
    fun isVeoModelLabel(raw: CharSequence?): Boolean {
        val label = normalizeLabel(raw)
        return VEO_MODEL_PHRASES.any { it in label }
    }

    fun isOmniModelLabel(raw: CharSequence?): Boolean {
        val label = normalizeLabel(raw)
        return OMNI_MODEL_PHRASES.any { it in label } ||
            Regex("\\bomni\\b").containsMatchIn(label)
    }

    fun isAspectLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in ASPECT_LABELS
    fun isOutputCountLabel(raw: CharSequence?): Boolean = normalizeLabel(raw) in OUTPUT_COUNT_LABELS

    /** Joined-label scan: Flow may split the sheet header across
     *  nodes ("Generating will use" / underlined "0" / "AI credits"),
     *  so single-label matching alone can miss a free image sheet. */
    fun joinedLabels(labels: List<String>, currentPrompt: String): String {
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        return labels.map { normalizeLabel(it) }.filter {
            it.isNotBlank() &&
                !(promptPrefix.isNotBlank() && promptPrefix in it) &&
                !isPromptEcho(it, currentPrompt)
        }.joinToString(" ")
    }

    /** Settings bottom sheet is open ("Generating will use N AI credits"). */
    fun isSettingsSheetPresent(labels: List<String>, currentPrompt: String): Boolean =
        containsAnyPhrase(labels, listOf(SETTINGS_SHEET_PHRASE), currentPrompt) ||
            SETTINGS_SHEET_PHRASE in joinedLabels(labels, currentPrompt) ||
            parseSettingsHeaderCredits(labels, currentPrompt) != null

    /** Sheet labels for Live Status on any sheet stop: exact reason
     *  plus what Flow actually showed (header/model/segments). */
    fun sheetDiagnostics(labels: List<String>): String {
        val relevant = labels.map { normalizeLabel(it) }.filter { l ->
            l.isNotBlank() && l.length <= 60 && (
                "generating will use" in l || "ai credits" in l ||
                "nano banana" in l || "veo" in l || "omni" in l ||
                l in ASPECT_LABELS || l in OUTPUT_COUNT_LABELS ||
                "credits" in l)
        }.distinct()
        return ("Sheet labels seen: " +
            (if (relevant.isEmpty()) "(none recognised)"
             else relevant.joinToString(" | "))).take(700)
    }

    /**
     * Parses the sheet header credit cost, e.g.
     * "Generating will use 10 AI credits" -> 10 (x4 shows 40).
     * Null when absent/unparseable; distinct conflicting values also
     * return null so the caller stops instead of guessing.
     */
    fun parseSettingsHeaderCredits(labels: List<String>, currentPrompt: String): Int? {
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        val pattern = Regex("""generating will use\s+(\d+)\s+ai credits""")
        val values = mutableSetOf<Int>()
        for (raw in labels) {
            val label = normalizeLabel(raw)
            if (label.isBlank()) continue
            if (promptPrefix.isNotBlank() && promptPrefix in label) continue
            if (isPromptEcho(label, currentPrompt)) continue
            for (m in pattern.findAll(label)) {
                m.groupValues[1].toIntOrNull()?.let { values.add(it) }
            }
        }
        // Split-node header: scan the joined labels too. A free
        // image sheet ("Generating will use 0 AI credits") parses
        // as 0 and passes the image gate even when image credits
        // were not confirmed.
        for (m in pattern.findAll(joinedLabels(labels, currentPrompt))) {
            m.groupValues[1].toIntOrNull()?.let { values.add(it) }
        }
        return if (values.size == 1) values.first() else null
    }

    /**
     * Count of failed/refunded generation cards visible, e.g.
     * "Failed. You will be refunded for this generation." Handles the
     * text as one label (evidence) or split across labels. Compared
     * against the pre-submit baseline so a pre-existing failed card
     * in an old project does not stop a new run.
     */
    fun failedRefundedCount(labels: List<String>, currentPrompt: String): Int {
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        val visible = labels.map { normalizeLabel(it) }.filter {
            it.isNotBlank() && !(promptPrefix.isNotBlank() && promptPrefix in it) &&
                !isPromptEcho(it, currentPrompt)
        }
        val combined = visible.count { "failed" in it && "refunded" in it }
        if (combined > 0) return combined
        val anyRefunded = visible.any { "refunded" in it }
        if (!anyRefunded) return 0
        return visible.count { "failed" in it }
    }

    /**
     * Generation in progress: a "Generating..." label and/or a percent
     * below 100 (Sheroz's screenshots show "5% / Generating..." and
     * "25% / Generating..."). A lone "100%" is completion, not progress.
     * Labels echoing our own prompt are excluded.
     */
    fun isGenerating(labels: List<String>, currentPrompt: String): Boolean {
        // The settings-sheet header "Generating will use N AI credits"
        // is NOT a generation in progress; it is handled by the
        // settings phase / sheet guard instead.
        val withoutSheetHeader = labels.filter {
            SETTINGS_SHEET_PHRASE !in normalizeLabel(it)
        }
        if (containsAnyPhrase(withoutSheetHeader, GENERATING_PHRASES, currentPrompt)) return true
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        val percent = Regex("""(\d{1,3})\s*%""")
        for (raw in withoutSheetHeader) {
            val label = normalizeLabel(raw)
            if (label.isBlank()) continue
            if (promptPrefix.isNotBlank() && promptPrefix in label) continue
            if (isPromptEcho(label, currentPrompt)) continue
            // Standalone percent only (red team: "50% off" promo labels
            // froze the run). Card evidence shows a bare "5%" label.
            val m = Regex("^\\s*(\\d{1,3})\\s*%\\s*$").find(label) ?: continue
            val value = m.groupValues[1].toIntOrNull() ?: continue
            if (value < 100) return true
        }
        return false
    }

    /**
     * Returns a stop reason if the visible screen is denylisted, else null.
     * [labels] must be visible, non-editable labels (the prompt box holds
     * our own prompt text, which may legitimately contain words like
     * "buy"), and labels echoing the current prompt are excluded.
     */
    fun denyReason(labels: List<String>, hasPasswordField: Boolean, currentPrompt: String): String? {
        if (hasPasswordField) return "a password field is on screen"
        // Red team: NO prompt-echo exemption for deny labels. A crafted
        // prompt embedding the exact long paywall label exempted the
        // real paywall. A false stop on a prompt-echo card is safe;
        // tapping through a paywall is not.
        val normalized = labels.map { normalizeLabel(it) }.filter { it.isNotBlank() }
        // Split-node evasion: "Sign"+"in" as separate labels. Also scan
        // adjacent pairs and the whole-screen join.
        val candidates = normalized.toMutableList()
        for (i in 0 until normalized.lastIndex) {
            candidates.add(normalized[i] + " " + normalized[i + 1])
            candidates.add(normalized[i] + normalized[i + 1])
        }
        if (normalized.isNotEmpty()) candidates.add(normalized.joinToString(" "))
        for (label in candidates) {
            if (label == "error" || label.startsWith("error:") || label.startsWith("error ")) {
                return "an error dialog is on screen"
            }
            for (phrase in DENY_PHRASES) {
                val hit = if (phrase == "buy" || phrase == "otp") {
                    Regex("\\b" + phrase + "\\b").containsMatchIn(label)
                } else {
                    phrase in label
                }
                if (hit) return "\"$phrase\" is on screen"
            }
        }
        return null
    }

    fun containsAnyPhrase(labels: List<String>, phrases: List<String>, currentPrompt: String): Boolean {
        val promptPrefix = currentPrompt.trim().take(30).lowercase()
        return labels.any { raw ->
            val label = normalizeLabel(raw)
            label.isNotBlank() &&
                !(promptPrefix.isNotBlank() && promptPrefix in label) &&
                !isPromptEcho(label, currentPrompt) &&
                phrases.any { it in label }
        }
    }

    // In-memory kill switch (red team): STOP works even if the
    // disarm write fails (storage full). Checked in tick/submit.
    @Volatile var killedArmedAt: Long = -1L
    fun isKilled(armedAt: Long): Boolean = armedAt != 0L && killedArmedAt == armedAt

    /**
     * Load-time validation (red team): arm() caps meant nothing if
     * disk state was tampered/corrupt — 100 shots, far-future expiry,
     * negative image ledger, done-stage with tapped=false all ran.
     * Any armed queue violating invariants loads DISARMED + visible.
     */
    fun validateLoaded(q: Queue): Queue {
        if (!q.armed) return q
        val now = System.currentTimeMillis()
        val phases = setOf(PHASE_WAIT_FOR_PROMPT, PHASE_ANIMATE, PHASE_VERIFY_SETTINGS,
            PHASE_FIND_SUBMIT, PHASE_WAIT_RESULT, PHASE_PACING, PHASE_DONE)
        val invalid = when {
            q.shots.size !in 1..MAX_SHOTS -> "shot count ${q.shots.size}"
            q.shots.map { it.index }.distinct().size != q.shots.size -> "duplicate shot ids"
            q.shots.any { it.index !in 1..99 } -> "shot id out of range"
            q.shots.any { it.prompt.isBlank() || it.prompt.length > 4000 ||
                it.imagePrompt.length > 4000 } -> "prompt blank/oversized"
            q.pos !in q.shots.indices -> "position out of range"
            q.armedAt <= 0L || q.armedAt > now + 60_000L -> "armed time invalid"
            q.expiresAt <= q.armedAt ||
                q.expiresAt > q.armedAt + ARM_EXPIRY_MS + 60_000L -> "expiry invalid"
            q.phase !in phases -> "unknown phase"
            q.imageCreditsSpent !in 0..MAX_IMAGE_CREDITS_PER_RUN -> "image ledger invalid"
            q.settingsVerifyCount !in 0..MAX_SETTINGS_VERIFICATIONS -> "settings count invalid"
            q.sheetCloseAttempts !in 0..SHEET_CLOSE_METHODS.size -> "sheet close attempts invalid"
            q.stepTrace.length > 1200 -> "step trace oversized"
            q.settingsVerified && !(q.settingsHeaderVerified && q.settingsAspectVerified) ->
                "settings verified flags inconsistent"
            q.shots.any { (it.stage == STAGE_VIDEO_DONE || it.stage == STAGE_FAILED) && !it.tapped } ->
                "done/failed shot without submit flag"
            q.shots.any { it.stage == STAGE_IMAGE_DONE && !it.imageTapped } ->
                "image_done without image submit flag"
            q.shots.any { it.imageSettingsVerified && it.imageHeaderCredits !in 0..MAX_IMAGE_CREDITS_PER_SHOT } ->
                "image header credits invalid"
            q.shots.any { it.failedBaselineCount !in -1..20 } -> "failed baseline invalid"
            q.phaseStartedAt > now + 60_000L || q.settingsStartedAt > now + 60_000L ||
                q.loadingSinceAt > now + 60_000L -> "future phase clock"
            else -> null
        }
        if (invalid != null) {
            return Queue(lastAction = "Auto queue data failed safety validation ($invalid) " +
                "and was disarmed. Nothing will be tapped. Re-arm in FlowMobile if you still want it.",
                stopReason = "invalid queue data: $invalid")
        }
        return q
    }

    // --- submitted ledger (red team: re-arm double-pay) ---
    const val KEY_LEDGER = "submitted_ledger_json"
    fun ledgerKey(shotIndex: Int, stage: String, prompt: String): String =
        "$shotIndex|$stage|${prompt.hashCode()}"
    fun recordSubmitted(context: Context, shotIndex: Int, stage: String, prompt: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val arr = try { JSONArray(prefs.getString(KEY_LEDGER, "[]")) } catch (e: Exception) { JSONArray() }
            val key = ledgerKey(shotIndex, stage, prompt)
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotBlank() && v != key) kept.put(v)
            }
            kept.put(key)
            while (kept.length() > 60) kept.remove(0)
            prefs.edit().putString(KEY_LEDGER, kept.toString()).commit()
        } catch (e: Exception) { /* arm-time warning is best-effort; caps still hold */ }
    }
    fun previouslySubmitted(context: Context, shots: List<Triple<Int, String, String>>,
                            continuityMode: Boolean): List<Int> {
        val keys = try {
            val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LEDGER, "[]"))
            (0 until arr.length()).map { arr.optString(it) }.toSet()
        } catch (e: Exception) { emptySet() }
        return shots.filter { (idx, video, image) ->
            ledgerKey(idx, STAGE_VIDEO_PENDING, video) in keys ||
                (continuityMode && ledgerKey(idx, STAGE_IMAGE_PENDING, image) in keys)
        }.map { it.first }
    }

    // --- persistence (private SharedPreferences, local only) ---

    fun load(context: Context): Queue {
        val raw = try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_QUEUE, null)
        } catch (e: Exception) {
            null
        }
        if (raw.isNullOrBlank()) return Queue()
        if (raw.length > 200_000) return Queue(lastAction = "Auto queue data was oversized and was ignored.", stopReason = "damaged queue data")
        return try {
            val j = JSONObject(raw)
            val shots = mutableListOf<AutoShot>()
            val arr = j.optJSONArray("shots") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                shots.add(
                    AutoShot(
                        s.getInt("index"), s.getString("prompt"),
                        s.optString("imagePrompt", ""),
                        s.optString("stage", STAGE_VIDEO_PENDING)
                            .takeIf { it in STAGES } ?: STAGE_VIDEO_PENDING,
                        s.optBoolean("imageTapped", false),
                        s.optBoolean("imageModeTapped", false),
                        s.optLong("imageModeTapAt", 0L),
                        s.optBoolean("imageModeVerified", false),
                        s.optBoolean("imageSettingsVerified", false),
                        s.optBoolean("imageFillVerified", false),
                        s.optBoolean("animateTapped", false),
                        s.optBoolean("imageSettingsOpenTapped", false),
                        s.optBoolean("imageSettingsCloseTapped", false),
                        s.optBoolean("imageSettingsCountTapped", false),
                        s.optBoolean("imageSettingsAspectTapped", false),
                        s.optLong("imageSettingsLastTapAt", 0L),
                        s.optBoolean("imageSettingsBackTapped", false),
                        s.optInt("imageHeaderCredits", -1),
                        s.optBoolean("tapped", false), s.optBoolean("downloadTapped", false),
                        s.optBoolean("createNavTapped", false),
                        s.optBoolean("sheetReopenTapped", false),
                        s.optBoolean("videoModeTapped", false),
                        s.optLong("videoModeTapAt", 0L),
                        s.optBoolean("videoModeVerified", false),
                        s.optBoolean("fillVerified", false),
                        s.optBoolean("sawGenerating", false),
                        s.optLong("generatingGoneAt", 0L),
                        s.optString("submitMethod", ""),
                        s.optInt("failedBaselineCount", -1),
                        s.optBoolean("failedBaselineNoted", false)
                    )
                )
            }
            val loadedQueue = Queue(
                armed = j.optBoolean("armed", false),
                armedAt = j.optLong("armedAt", 0L),
                expiresAt = j.optLong("expiresAt", 0L),
                armedElapsedMs = j.optLong("armedElapsedMs", 0L),
                expiresElapsedMs = j.optLong("expiresElapsedMs", 0L),
                pos = j.optInt("pos", 0),
                phase = j.optString("phase", PHASE_DONE),
                phaseStartedAt = j.optLong("phaseStartedAt", 0L),
                nextShotAt = j.optLong("nextShotAt", 0L),
                lastAction = j.optString("lastAction", ""),
                stopReason = j.optString("stopReason", ""),
                diagLabels = j.optString("diagLabels", ""),
                newProjectTapped = j.optBoolean("newProjectTapped", false),
                newProjectTapAt = j.optLong("newProjectTapAt", 0L),
                loadingSinceAt = j.optLong("loadingSinceAt", 0L),
                aspect = if (j.optString("aspect", "9:16") == "16:9") "16:9" else "9:16",
                settingsVerified = j.optBoolean("settingsVerified", false),
                settingsVerifyCount = j.optInt("settingsVerifyCount", 0),
                settingsStep = j.optString("settingsStep", SETTINGS_STEP_OPEN_SHEET),
                settingsStartedAt = j.optLong("settingsStartedAt", 0L),
                settingsLastTapAt = j.optLong("settingsLastTapAt", 0L),
                settingsOpenTapped = j.optBoolean("settingsOpenTapped", false),
                settingsAspectTapped = j.optBoolean("settingsAspectTapped", false),
                settingsCountTapped = j.optBoolean("settingsCountTapped", false),
                settingsModelDropdownTapped = j.optBoolean("settingsModelDropdownTapped", false),
                settingsModelRowTapped = j.optBoolean("settingsModelRowTapped", false),
                settingsCloseTapped = j.optBoolean("settingsCloseTapped", false),
                settingsBackTapped = j.optBoolean("settingsBackTapped", false),
                settingsHeaderVerified = j.optBoolean("settingsHeaderVerified", false),
                settingsAspectVerified = j.optBoolean("settingsAspectVerified", false),
                continuityMode = j.optBoolean("continuityMode", true),
                imageCreditsSpent = j.optInt("imageCreditsSpent", 0),
                useCurrentProject = j.optBoolean("useCurrentProject", false),
                watchKey = j.optString("watchKey", ""),
                watchSinceAt = j.optLong("watchSinceAt", 0L),
                homeSeenAt = j.optLong("homeSeenAt", 0L),
                imageCreditsConfirmed = j.optBoolean("imageCreditsConfirmed", false),
                sheetCloseAttempts = j.optInt("sheetCloseAttempts", 0),
                sheetCloseLastAt = j.optLong("sheetCloseLastAt", 0L),
                stepTrace = j.optString("stepTrace", ""),
                shots = shots
            )
            validateLoaded(loadedQueue)
        } catch (e: Exception) {
            // Damaged queue must never arm anything: report idle + reason.
            Queue(lastAction = "Auto queue data was damaged and was ignored.", stopReason = "damaged queue data")
        }
    }

    /** Returns false if the write was dropped/failed; credit taps
     *  must verify persistence before tapping (double-spend guard). */
    fun save(context: Context, q: Queue): Boolean {
        try {
            // STOP race guard: a tick holding a stale armed queue must
            // never resurrect a run the user just disarmed. Same
            // armedAt + disk disarmed + this copy armed = drop the write.
            if (q.armed) {
                val diskRaw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_QUEUE, null)
                if (!diskRaw.isNullOrBlank()) {
                    val disk = JSONObject(diskRaw)
                    if (!disk.optBoolean("armed", false) &&
                        disk.optLong("armedAt", 0L) == q.armedAt
                    ) return false
                }
            }
            val j = JSONObject().apply {
                put("armed", q.armed); put("armedAt", q.armedAt); put("expiresAt", q.expiresAt)
                put("armedElapsedMs", q.armedElapsedMs); put("expiresElapsedMs", q.expiresElapsedMs)
                put("pos", q.pos); put("phase", q.phase); put("phaseStartedAt", q.phaseStartedAt)
                put("nextShotAt", q.nextShotAt); put("lastAction", q.lastAction)
                put("stopReason", q.stopReason); put("diagLabels", q.diagLabels)
                put("newProjectTapped", q.newProjectTapped)
                put("newProjectTapAt", q.newProjectTapAt)
                put("loadingSinceAt", q.loadingSinceAt)
                put("aspect", q.aspect)
                put("settingsVerified", q.settingsVerified)
                put("settingsVerifyCount", q.settingsVerifyCount)
                put("settingsStep", q.settingsStep)
                put("settingsStartedAt", q.settingsStartedAt)
                put("settingsLastTapAt", q.settingsLastTapAt)
                put("settingsOpenTapped", q.settingsOpenTapped)
                put("settingsAspectTapped", q.settingsAspectTapped)
                put("settingsCountTapped", q.settingsCountTapped)
                put("settingsModelDropdownTapped", q.settingsModelDropdownTapped)
                put("settingsModelRowTapped", q.settingsModelRowTapped)
                put("settingsCloseTapped", q.settingsCloseTapped)
                put("settingsBackTapped", q.settingsBackTapped)
                put("settingsHeaderVerified", q.settingsHeaderVerified)
                put("settingsAspectVerified", q.settingsAspectVerified)
                put("continuityMode", q.continuityMode)
                put("imageCreditsSpent", q.imageCreditsSpent)
                put("useCurrentProject", q.useCurrentProject)
                put("watchKey", q.watchKey); put("watchSinceAt", q.watchSinceAt)
                put("homeSeenAt", q.homeSeenAt)
                put("imageCreditsConfirmed", q.imageCreditsConfirmed)
                put("sheetCloseAttempts", q.sheetCloseAttempts)
                put("sheetCloseLastAt", q.sheetCloseLastAt)
                put("stepTrace", q.stepTrace)
                put("shots", JSONArray().apply {
                    q.shots.forEach { s ->
                        put(JSONObject().apply {
                            put("index", s.index); put("prompt", s.prompt)
                            put("imagePrompt", s.imagePrompt); put("stage", s.stage)
                            put("imageTapped", s.imageTapped)
                            put("imageModeTapped", s.imageModeTapped)
                            put("imageModeTapAt", s.imageModeTapAt)
                            put("imageModeVerified", s.imageModeVerified)
                            put("imageSettingsVerified", s.imageSettingsVerified)
                            put("imageFillVerified", s.imageFillVerified)
                            put("animateTapped", s.animateTapped)
                            put("imageSettingsOpenTapped", s.imageSettingsOpenTapped)
                            put("imageSettingsCloseTapped", s.imageSettingsCloseTapped)
                            put("imageSettingsCountTapped", s.imageSettingsCountTapped)
                            put("imageSettingsAspectTapped", s.imageSettingsAspectTapped)
                            put("imageSettingsLastTapAt", s.imageSettingsLastTapAt)
                            put("imageSettingsBackTapped", s.imageSettingsBackTapped)
                            put("imageHeaderCredits", s.imageHeaderCredits)
                            put("tapped", s.tapped); put("downloadTapped", s.downloadTapped)
                            put("createNavTapped", s.createNavTapped)
                            put("sheetReopenTapped", s.sheetReopenTapped)
                            put("videoModeTapped", s.videoModeTapped)
                            put("videoModeTapAt", s.videoModeTapAt)
                            put("videoModeVerified", s.videoModeVerified)
                            put("fillVerified", s.fillVerified)
                            put("sawGenerating", s.sawGenerating)
                            put("generatingGoneAt", s.generatingGoneAt)
                            put("submitMethod", s.submitMethod)
                            put("failedBaselineCount", s.failedBaselineCount)
                            put("failedBaselineNoted", s.failedBaselineNoted)
                        })
                    }
                })
            }
            // commit(), not apply(): the tapped flag must be on disk before
            // the tap happens, or a crash could allow a second tap.
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_QUEUE, j.toString()).commit()
        } catch (e: Exception) {
            return false
        }
    }

    /**
     * Arms a fresh run. Caller (MainActivity) must already have shown the
     * credit + account-risk confirmation. Returns null on success, or a
     * visible error string. Never arms more than [MAX_SHOTS]/[MAX_CREDITS].
     */
    /**
     * [shots] are (index, videoPrompt, imagePrompt) triples. With
     * [continuityMode] each shot starts image_pending (first-frame
     * image first, then animate); without it, video_pending as before.
     */
    fun arm(
        context: Context, shots: List<Triple<Int, String, String>>,
        aspect: String = "9:16", continuityMode: Boolean = true,
        imageCreditsConfirmed: Boolean = false, useCurrentProject: Boolean = false,
        allowResubmit: Boolean = false
    ): String? {
        if (aspect != "9:16" && aspect != "16:9") {
            return "Auto-run aspect must be 9:16 or 16:9 (plan said '$aspect'). Nothing armed."
        }
        if (shots.isEmpty()) return "No shots to auto-run. Make a plan first."
        if (shots.size > MAX_SHOTS) return "Auto-run is capped at $MAX_SHOTS shots per run."
        if (shots.size * CREDITS_PER_SHOT > MAX_CREDITS) return "Auto-run is capped at $MAX_CREDITS credits per run."
        if (shots.any { it.second.isBlank() }) return "A shot prompt is empty — fix it before auto-run."
        if (shots.map { it.first }.distinct().size != shots.size) {
            return "Shot numbers are duplicated — make a fresh plan. Nothing armed."
        }
        if (shots.any { it.second.length > 4000 || it.third.length > 4000 }) {
            return "A prompt is over 4000 characters — shorten it before auto-run. Nothing armed."
        }
        if (continuityMode && shots.any { it.third.isBlank() }) {
            return "Continuity mode needs a first-frame image prompt for every shot. " +
                "Make a fresh plan, or turn Continuity mode off. Nothing armed."
        }
        // Content gate at the last step before spend (red team:
        // edited prompts bypassed every planner check).
        for ((idx, video, image) in shots) {
            val refusal = Planner.safetyRefusal(video, "", "") ?:
                Planner.safetyRefusal(image, "", "")
            if (refusal != null) return "Shot $idx prompt refused: $refusal Nothing armed."
        }
        val previous = load(context)
        if (previous.armed) {
            return "Auto-run is already armed. Tap STOP AUTO-RUN first, then re-arm. " +
                "Arming over a live run would reset submit flags and could double-spend."
        }
        if (!allowResubmit) {
            val done = previouslySubmitted(context, shots, continuityMode)
            if (done.isNotEmpty()) {
                return "Shot(s) ${done.joinToString(", ")} were already submitted in an " +
                    "earlier run with the same prompt. Re-arming could pay twice. Check Flow " +
                    "first; if you really want to submit again, confirm in the arm dialog."
            }
        }
        val now = maxOf(System.currentTimeMillis(), previous.armedAt + 1L)
        val elapsed = SystemClock.elapsedRealtime()
        val q = Queue(
            armed = true, armedAt = now, expiresAt = now + ARM_EXPIRY_MS,
            armedElapsedMs = elapsed, expiresElapsedMs = elapsed + ARM_EXPIRY_MS,
            pos = 0, phase = PHASE_WAIT_FOR_PROMPT, phaseStartedAt = now,
            lastAction = "Armed by you: ${shots.size} shot(s), up to ${shots.size * CREDITS_PER_SHOT} video credits, " +
                "aspect $aspect, continuity mode ${if (continuityMode) "ON (image first, then animate)" else "OFF (video only)"}. " +
                "$CREDIT_NOTE $IMAGE_CREDIT_NOTE " +
                (if (useCurrentProject)
                    "Use current project ON: inside a project it uses that project; " +
                    "on Flow home it still taps + New once for a fresh project. "
                 else
                    "Use current project OFF: starts from Flow home with + New once " +
                    "for a fresh project, never an existing project. ") +
                "Then tap Create to open the " +
                "composer if needed, switch Image to Video mode, verify settings in Flow's sheet " +
                "(Veo 3.1 - Lite, x1, aspect $aspect, header must say 10 AI credits; Omni is never " +
                "selected), then fill and submit each shot.",
            stopReason = "", diagLabels = "", aspect = aspect,
            continuityMode = continuityMode,
            imageCreditsConfirmed = imageCreditsConfirmed,
            useCurrentProject = useCurrentProject,
            shots = shots.map {
                AutoShot(it.first, it.second, it.third,
                    stage = if (continuityMode) STAGE_IMAGE_PENDING else STAGE_VIDEO_PENDING)
            }.toMutableList()
        )
        if (killedArmedAt == now) killedArmedAt = -1L
        save(context, q)
        val reloaded = load(context)
        if (!reloaded.armed || reloaded.armedAt != now || reloaded.shots.size != shots.size) {
            return "Arming failed: the queue could not be saved on this phone. Auto mode is OFF."
        }
        return null
    }

    /** Disarms immediately and records why, visibly. Safe to call anytime. */
    /** Returns true only if the disarm is persisted. Kill switch is
     *  set regardless, so STOP works even when storage is full. */
    fun disarm(context: Context, reason: String, lastAction: String = ""): Boolean {
        val q = load(context)
        if (q.armedAt != 0L) killedArmedAt = q.armedAt
        q.armed = false
        q.phase = PHASE_DONE
        q.stopReason = reason
        if (lastAction.isNotBlank()) q.lastAction = lastAction
        val saved = save(context, q)
        if (!saved) {
            // Retry once; kill switch above still blocks tick/submit.
            return save(context, q)
        }
        return true
    }

    fun heartbeat(context: Context) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_HEARTBEAT, SystemClock.elapsedRealtime()).apply()
        } catch (e: Exception) {
            // Self-test will report a stale heartbeat with the fix steps.
        }
    }

    /** Milliseconds since the accessibility service last proved it is alive; -1 if never. */
    fun heartbeatAgeMs(context: Context): Long {
        val last = try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_HEARTBEAT, 0L)
        } catch (e: Exception) {
            0L
        }
        if (last <= 0L) return -1L
        val age = SystemClock.elapsedRealtime() - last
        return if (age < 0L) -1L else age
    }

    fun serviceAlive(context: Context): Boolean {
        val age = heartbeatAgeMs(context)
        return age in 0..HEARTBEAT_FRESH_MS
    }

    /** Marks a project shot generated/downloaded so MainActivity stays in sync. */
    fun markProjectShot(context: Context, shotIndex: Int, status: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PROJECT, null) ?: return
            val j = JSONObject(raw)
            val arr = j.optJSONArray("shots") ?: return
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                if (s.optInt("index", -1) == shotIndex) s.put("status", status)
            }
            prefs.edit().putString(KEY_PROJECT, j.toString()).commit()
        } catch (e: Exception) {
            // Non-fatal: auto status still records what happened.
        }
    }

    fun statusText(context: Context): String {
        val q = load(context)
        val age = heartbeatAgeMs(context)
        val serviceLine = when {
            age < 0L -> "Accessibility service: never seen alive — enable FlowMobile Auto in Accessibility settings."
            age <= HEARTBEAT_FRESH_MS -> "Accessibility service: alive (heartbeat ${age / 1000}s ago)."
            else -> "Accessibility service: NOT alive (last heartbeat ${age / 1000}s ago) — " +
                "check Accessibility is still on and battery is Unrestricted for FlowMobile."
        }
        val runLine = if (q.armed) {
            val shot = q.currentShot
            val minsLeft = ((q.expiresAt - System.currentTimeMillis()) / 60000L).coerceAtLeast(0L)
            "Auto-run: ARMED, phase ${q.phase}" +
                (if (shot != null) ", shot ${shot.index} (${q.pos + 1} of ${q.shots.size}), stage ${shot.stage}" else "") +
                ", expires in ~${minsLeft} min. Tap STOP AUTO-RUN to disarm now."
        } else {
            "Auto-run: idle (off)."
        }
        return buildString {
            append(runLine).append("\n").append(serviceLine)
            append("\nCredit note: ").append(CREDIT_NOTE)
            if (q.continuityMode) append("\nContinuity: ON (image first, then animate). ")
                .append(IMAGE_CREDIT_NOTE)
            if (q.lastAction.isNotBlank()) append("\nLast action: ").append(q.lastAction)
            if (q.stopReason.isNotBlank()) append("\nLast stop reason: ").append(q.stopReason)
            if (q.stepTrace.isNotBlank()) {
                append("\nStep trace (last 5):\n").append(q.stepTrace)
            }
            if (q.diagLabels.isNotBlank()) {
                append("\nButtons seen on Flow screen (for calibration, local only): ").append(q.diagLabels)
            }
        }
    }
}
