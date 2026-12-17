package com.sheroz.flowmobile

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import kotlin.random.Random

/**
 * Optional full-auto submit tapping inside the official Google Flow app.
 *
 * Hard limits (red-teamed, see AUDIT.md):
 *  - Config XML restricts this service to the Flow app package ONLY, and
 *    every tick re-checks the window package before touching anything.
 *  - It only acts while a run is armed from MainActivity after a fresh
 *    confirmation (credits + account risk). No other app can arm it.
 *  - Denylist screens (sign-in, password, captcha, payment, subscribe,
 *    permission, account chooser, no credits, errors) disarm instantly.
 *    It never taps through them and never evades a captcha.
 *  - Screenshot-calibrated (Sheroz, 2026-12-17): "✦ Create" only opens
 *    the composer (navigation, max once per shot, never submit); the
 *    composer hint is "What do you want to make?", Image mode with model
 *    "Nano Banana 3" may be selected, and submit is an icon-only arrow
 *    (→) bottom-right. Submit is tapped only on an exact allowlist label
 *    (Submit/Send/Generate/Generate video/Create video) or, failing that,
 *    a guarded geometric fallback: armed + fill verified + Video mode
 *    verified + composer present + not generating + exactly one
 *    icon-only, roughly square candidate at the composer's bottom-right
 *    (x > 75% width, below the prompt text, right of the model/x1 row) —
 *    relative to the composer, not a fixed screen Y, because with the
 *    keyboard open the composer (and arrow, x ~87%) moves up to roughly
 *    55-60% of screen height; without keyboard it sits near 88%. The
 *    arrow is grey/disabled with an empty prompt and white/enabled once
 *    text is typed, so only an enabled submit node is ever tapped; a
 *    still-disabled submit after verified fill stops the run visibly.
 *    Zero/multiple candidates = stop, never guess.
 *  - Per-shot cycle (video evidence): Create on the project screen ->
 *    composer -> Video mode -> fill -> arrow -> back on the project
 *    screen with a "Generating... N%" card (play icon on video cards)
 *    -> wait until Generating/% disappears -> Create again for the
 *    next shot. The composer may also stay visible during generation;
 *    both layouts are handled. Project filter tabs All/Images/Videos
 *    under the title are NOT mode selectors and are never tapped; a
 *    "Videos" tab never confirms Video mode.
 *  - Home screen (recording evidence): "Google Flow" title, Edit
 *    video/Edit photo/Animate photo cards, "Projects" + "+ New".
 *    If a run lands there, auto mode taps exact "+ New"/"New" ONCE
 *    per run (persisted before the tap) to start a fresh project,
 *    waits through "Loading...", then follows the Create cycle. It
 *    never taps Edit/Animate cards, an existing project card, or the
 *    banner OK (the banner does not block + New in the evidence).
 *    "Loading..." anywhere = wait, tap nothing, visible timeout stop.
 *  - Video mode must be verified (selected "Video" tab and/or model
 *    "Veo 3.1 - Lite") before any fill; Image mode (selected "Image"
 *    / "Nano Banana 3") is switched via the video-camera icon in the
 *    mode pill (exact "Video" label if present, else the icon
 *    immediately right of the Image pill) and then verified, else the
 *    run stops for a manual tap. A selected Video tab is never tapped
 *    again. Credits are never spent in the wrong mode.
 *  - Settings sheet (recording-calibrated): tapping the composer
 *    model/settings row opens a bottom sheet headed "Generating will
 *    use 10 AI credits" with aspect 16:9|9:16, output x1|x2|x3|x4
 *    (x4 = 40 credits), and a model dropdown; the model list shows
 *    "Omni 1.2 Flash / 24 credits / video" vs "Veo 3.1 - Lite /
 *    10 credits / video". Before the first submit of a run (and
 *    whenever the composer shows x2/x3/x4, Omni, or an unknown
 *    model) auto mode verifies in that sheet: Veo 3.1 - Lite (Omni
 *    row is NEVER tapped), x1, plan aspect, header credits parsed
 *    and exactly 10 — else it stops and submits nothing. The sheet
 *    is closed (X / Back) and verified gone before fill/submit; a
 *    sheet open outside the settings phase is never filled/submitted
 *    through, and geometric arrow search excludes sheet nodes.
 *  - Failed generation: a "Failed. You will be refunded for this
 *    generation." card appearing after our submit (count compared
 *    with the pre-submit baseline, so a pre-existing failed card in
 *    an old project is ignored) marks the shot failed, disarms with
 *    a visible reason, and is never auto-retried; the failed card's
 *    undo/return icon is never tapped.
 *  - "Generating..." / a percent below 100 means generation is running:
 *    the next shot is never filled or submitted while that cue is shown,
 *    even though the composer stays visible during generation.
 *  - Download is tapped only on an exact allowlist label match, enabled,
 *    unambiguous, once per shot. The tapped flag is persisted before the
 *    submit tap; there is no automatic retry of a tapped submit.
 *  - Max 5 shots / 50 credits per armed run, 30-minute expiry, human
 *    pacing (25-70s) between shots.
 *  - Every stop writes a visible reason to the auto status in
 *    MainActivity, plus a toast and a best-effort notification.
 *  - Strong continuity (v0.3.0, Sheroz: "Add strong continuity first"):
 *    with Continuity mode ON each shot runs image_pending first — the
 *    first-frame image is generated in Image mode (Nano Banana verified,
 *    settings sheet read: stop before submit if it shows >0 AI credits
 *    and the user did not confirm image credits in the arm dialog) —
 *    then image_done, then the animate step. The animate/reference UI
 *    path is NOT yet calibrated: auto mode taps only an exact label
 *    (Animate / Animate photo / Turn into video / Make video / Use as
 *    reference / Add to prompt) if exactly one is visible; none or
 *    ambiguous = visible stop with diagnostics, shot stays image_done,
 *    no video credits spent. It never invents taps for unknown screens.
 *    After a successful animate tap the normal Veo/x1/10-credit video
 *    verification runs before any video submit.
 *  - Diagnostic labels (visible clickable button labels, filtered) are
 *    stored locally only, to calibrate exact Flow labels. Prompt text
 *    and account info are never recorded there.
 */
class FlowAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private var lastEventTickAt = 0L

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            AutoRun.heartbeat(this@FlowAccessibilityService)
            handler.postDelayed(this, 15_000L)
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 2_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Restart safety: if ColorOS killed/restarted this service (or
        // the phone rebooted) with a run armed, never silently resume
        // tapping. Tapped flags already prevent double-submit; the
        // user re-arms with eyes open.
        val existing = AutoRun.load(this)
        if (existing.armed) {
            stopRun("Accessibility service restarted, so the armed auto-run was " +
                "disarmed instead of resuming taps unseen. Check Flow, then re-arm " +
                "in FlowMobile if you still want it. Nothing was tapped after restart.")
        }
        handler.removeCallbacks(heartbeatRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
    }

    override fun onInterrupt() {
        val q = AutoRun.load(this)
        if (q.armed) stopRun("Accessibility service was interrupted. Auto-run disarmed; nothing else will be tapped.")
    }

    override fun onDestroy() {
        handler.removeCallbacks(heartbeatRunnable)
        handler.removeCallbacks(pollRunnable)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Config already restricts events to the Flow app; check again.
        val pkg = event?.packageName?.toString()
        if (pkg != null && pkg != AutoRun.FLOW_PACKAGE) return
        val now = System.currentTimeMillis()
        if (now - lastEventTickAt < 1_000L) return
        lastEventTickAt = now
        tick()
    }

    // --- state machine ---

    private fun tick() {
        if (ticking) return
        ticking = true
        try {
            val q = AutoRun.load(this)
            if (q.armed && AutoRun.isKilled(q.armedAt)) return
            if (!q.armed) { AutoRun.heartbeat(this); return }
            val now = System.currentTimeMillis()
            if (now > q.expiresAt ||
                (q.expiresElapsedMs > 0L && SystemClock.elapsedRealtime() > q.expiresElapsedMs)) {
                stopRun("Auto-run expired (60-minute limit). No more taps. Re-arm in FlowMobile if you still want it.")
                return
            }
            val shot = q.currentShot
            if (shot == null) {
                finishRun(q, "Auto-run finished: all queued shots are done.")
                return
            }

            if (q.phase == AutoRun.PHASE_PACING) {
                if (now < q.nextShotAt) {
                    q.lastAction = "Shot ${shot.index} is next. Human pacing pause, " +
                        "about ${(q.nextShotAt - now) / 1000L}s left. Stay in Flow; auto mode will open the composer (Create) if needed."
                    AutoRun.save(this, q)
                    return
                }
                q.phase = AutoRun.PHASE_WAIT_FOR_PROMPT
                q.phaseStartedAt = now
                q.lastAction = "Pacing done. Waiting for the prompt box for shot ${shot.index}."
                AutoRun.save(this, q)
                return
            }

            val root = flowRoot()
            if (root == null || root.packageName?.toString() != AutoRun.FLOW_PACKAGE) {
                // E.g. a Google sign-in/account screen in another package,
                // or the user left Flow. Never tap there; say so visibly.
                // The 30-minute expiry and prompt timeout still apply via
                // the phase clock once Flow is back, and STOP always works.
                val msg = "Auto-run armed, but the Flow app is not in front. " +
                    "Auto mode taps nothing outside Flow. Return to Flow, or STOP AUTO-RUN in FlowMobile."
                if (q.lastAction != msg) {
                    q.lastAction = msg
                    AutoRun.save(this, q)
                }
                return
            }
            val rootBounds = boundsOf(root)
            if (rootBounds.width() < screenWidth() * 90 / 100 ||
                rootBounds.height() < screenHeight() * 90 / 100) {
                stopRun("Stopped: Flow is not full-screen (split-screen or a small " +
                    "window), so auto mode will not tap. Make Flow full-screen, then re-arm.")
                return
            }
            val nodes = mutableListOf<AccessibilityNodeInfo>()
            try {
                collect(root, nodes)
                if (collectTruncated) {
                    stopRun("Stopped: Flow's screen tree is too large to scan safely, " +
                        "so auto mode will not tap blind. Nothing was tapped.")
                    return
                }

                // Denylist first, before any fill or tap, on every screen.
                // Include labels from ALL Flow windows (popup/sheet as a
                // separate window must not hide a paywall).
                val labels = visibleNonEditableLabels(nodes) + otherFlowWindowLabels(root)
                val hasPassword = nodes.any { n ->
                    n.isVisibleToUser && (n.isPassword ||
                        (n.isEditable && listOf("password", "otp", "pin code", "passcode")
                            .any { it in AutoRun.normalizeLabel(n.hintText) ||
                                it in AutoRun.normalizeLabel(n.contentDescription) }))
                }
                // Exempt echoes of ANY shot's prompts (previous cards
                // stay visible), not only the current stage's.
                val allPrompts = q.shots.joinToString("\n") { it.prompt + "\n" + it.imagePrompt }
                val deny = AutoRun.denyReason(labels, hasPassword, allPrompts)
                if (deny != null) {
                    stopRun("Stopped for safety: $deny. Auto-run disarmed — handle this screen by hand, " +
                        "then re-arm in FlowMobile only if it is safe.")
                    return
                }

                // "Loading..." (after + New / opening a project): wait,
                // tap nothing, visible stop if it never finishes.
                if (AutoRun.isLoading(labels, activePrompt(shot))) {
                    if (q.loadingSinceAt == 0L) {
                        q.loadingSinceAt = now
                        q.lastAction = "Flow is loading (\"Loading...\" on screen). " +
                            "Waiting; auto mode taps nothing while Flow loads."
                        AutoRun.save(this, q)
                    } else if (now - q.loadingSinceAt > AutoRun.LOADING_WAIT_TIMEOUT_MS) {
                        stopRun("Stopped: Flow stayed on \"Loading...\" for over " +
                            "${AutoRun.LOADING_WAIT_TIMEOUT_MS / 1000L}s, so nothing was filled or " +
                            "submitted for shot ${shot.index}. Check Flow by hand, then re-arm if it is safe.")
                    }
                    return
                }
                if (q.loadingSinceAt != 0L) {
                    q.loadingSinceAt = 0L
                    AutoRun.save(this, q)
                }

                // No-progress watchdog (v0.6.2): never sit silent.
                // Generating/loading/result/pacing are legit waits
                // with their own timeouts; everything else unchanged
                // for 30s stops visibly with state + labels seen.
                val watchKey = "${q.phase}|${q.pos}|${shot.stage}|${q.settingsStep}|${q.lastAction}"
                if (q.watchKey != watchKey) {
                    q.watchKey = watchKey; q.watchSinceAt = now
                    AutoRun.save(this, q)
                } else if (q.phase != AutoRun.PHASE_WAIT_RESULT &&
                    !AutoRun.isGenerating(labels, activePrompt(shot)) &&
                    AutoRun.watchdogExpired(watchKey, q.watchKey, q.watchSinceAt, now)
                ) {
                    q.diagLabels = diagnosticLabels(nodes)
                    AutoRun.save(this, q)
                    stopRun("Stopped: no progress for over " +
                        "${AutoRun.NO_PROGRESS_TIMEOUT_MS / 1000L}s in state ${q.phase} " +
                        "(shot ${shot.index}, stage ${shot.stage}). Last step: ${q.lastAction} " +
                        "Nothing more was tapped. Screenshot Live Status in FlowMobile " +
                        "(buttons seen are listed there) and send it to Spark.")
                    return
                }

                // Failed-card baseline, captured on project/home screens
                // before submit, so a pre-existing failed card is ignored.
                captureFailedBaseline(q, shot, labels)

                // Settings-sheet guard: a sheet open outside the settings
                // phase is never filled or submitted through.
                if (AutoRun.isSettingsSheetPresent(labels, activePrompt(shot)) &&
                    q.phase != AutoRun.PHASE_VERIFY_SETTINGS
                ) {
                    if (shot.stage == AutoRun.STAGE_IMAGE_PENDING && !shot.imageTapped &&
                        q.phase == AutoRun.PHASE_WAIT_FOR_PROMPT
                    ) {
                        // Image-mode settings sheet (may be pre-open
                        // from a previous run: verify in place,
                        // whoever opened it). Read the credit header
                        // there; never assume images are free.
                        if (!shot.imageSettingsAspectTapped &&
                            !shot.imageSettingsCountTapped &&
                            q.sheetCloseAttempts == 0) {
                            trace(q, "settings sheet seen (pre-open ok); " +
                                "verifying in place shot ${shot.index}")
                        }
                        imageSettingsSheet(q, shot, nodes, labels, now)
                    } else if ((shot.stage != AutoRun.STAGE_IMAGE_PENDING && shot.tapped) ||
                        q.phase == AutoRun.PHASE_WAIT_RESULT) {
                        stopRun("Stopped: Flow's settings sheet (\"Generating will use…\") is open " +
                            "after shot ${shot.index} was submitted, so auto mode will not tap " +
                            "through it. Close it by hand and check Flow; submit was tapped only once.")
                    } else {
                        enterSettingsVerification(q, shot, now, sheetAlreadyOpen = true)
                    }
                    return
                }

                when (q.phase) {
                    AutoRun.PHASE_WAIT_FOR_PROMPT -> waitForPrompt(q, shot, nodes, labels, now)
                    AutoRun.PHASE_ANIMATE -> animateStep(q, shot, nodes, labels, now)
                    AutoRun.PHASE_VERIFY_SETTINGS -> verifySettings(q, shot, nodes, labels, now)
                    AutoRun.PHASE_FIND_SUBMIT -> findSubmit(q, shot, nodes, labels, now)
                    AutoRun.PHASE_WAIT_RESULT -> waitResult(q, shot, nodes, labels, now)
                    else -> stopRun("Stopped: unknown auto phase '${q.phase}'. Auto-run disarmed.")
                }
            } finally {
                recycleAll(nodes)
            }
        } catch (e: Throwable) {
            // Visible failure, never silent, never keep tapping after a crash.
            try {
                stopRun("Stopped: auto-run hit an error (${e.message}). Auto-run disarmed; check Flow by hand.")
            } catch (ignored: Exception) {
                // Status write failed too; MainActivity heartbeat/status will show stale state.
            }
        } finally {
            ticking = false
        }
        // Heartbeat = last successful tick (red team: periodic
        // heartbeat stayed green even if the poll loop died).
        AutoRun.heartbeat(this)
    }

    private enum class VideoModeState { CONFIRMED, IMAGE, UNKNOWN }
    private enum class ImageModeState { CONFIRMED, VIDEO, UNKNOWN }

    /** Prompt for the shot's current stage (image first, then video). */
    private fun activePrompt(shot: AutoRun.AutoShot): String =
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) shot.imagePrompt else shot.prompt

    /** Flow home: tap + New once (any toggle), or stop visibly. */
    private fun handleFlowHome(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, now: Long
    ) {
        if (q.homeSeenAt == 0L) q.homeSeenAt = now
        if (q.pos > 0 || shot.tapped || shot.imageTapped) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow returned to its home screen mid-run (shot " +
                "${shot.index}), so auto mode will not start another project or " +
                "open an existing one. Check Flow by hand, then re-arm.")
            return
        }
        if (q.newProjectTapped) {
            q.lastAction = "Seen Flow home after tapping + New; waiting for Flow to " +
                "leave home (Loading, then project screen with Create)."
            AutoRun.save(this, q)
            if (now - q.newProjectTapAt > AutoRun.HOME_WAIT_TIMEOUT_MS) {
                q.diagLabels = diagnosticLabels(nodes)
                AutoRun.save(this, q)
                stopRun("Stopped: tapped + New once but Flow stayed on its home " +
                    "screen for over ${AutoRun.HOME_WAIT_TIMEOUT_MS / 1000L}s, so shot " +
                    "${shot.index} was never filled or submitted. Auto mode will not " +
                    "tap + New again or open an existing project. Tap + New by hand " +
                    "in Flow, then re-arm. Screenshot Live Status for Spark.")
            }
            return
        }
        q.lastAction = "Seen Flow home (Projects screen). Looking for the + New " +
            "button to start a fresh project" +
            (if (q.useCurrentProject)
                " (Use current project is ON, but on home there is no current " +
                "project, so + New is still tapped)." else ".")
        AutoRun.save(this, q)
        val newCandidates = newProjectCandidates(nodes)
        if (newCandidates.size != 1) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow is on its home screen but the + New button is " +
                "not uniquely identifiable (${newCandidates.size} candidate(s) on " +
                "the right side of the Projects row), so auto mode will not guess " +
                "and will not open an existing project. Buttons seen are listed in " +
                "Live Status — screenshot it for Spark. Tap + New by hand in Flow, " +
                "then re-arm. Nothing was tapped.")
            return
        }
        // Persist before the tap: once per RUN, never per shot.
        q.newProjectTapped = true
        q.newProjectTapAt = now
        q.lastAction = "Seen Flow home; tapping + New once to start a fresh " +
            "project for this film (never an existing project, never Edit/Animate cards)."
        AutoRun.save(this, q)
        if (!tapNode(newCandidates.first())) {
            stopRun("Stopped: the + New tap did not land, so no fresh project was " +
                "started. Auto mode will not retry it or open an existing project. " +
                "Tap + New by hand in Flow, then re-arm. Nothing was submitted.")
        }
    }

    /**
     * Robust +New candidates: text OR contentDescription variants,
     * icon+text combined children ("+" icon beside "New"), bounded
     * to the right side of the screen (Projects row), button-sized,
     * de-duplicated; stacked same-bounds = ambiguous, removed.
     */
    private fun newProjectCandidates(
        nodes: List<AccessibilityNodeInfo>
    ): List<AccessibilityNodeInfo> {
        val byBounds = linkedMapOf<String, AccessibilityNodeInfo>()
        val stacked = mutableSetOf<String>()
        for (n in nodes) {
            if (!n.isVisibleToUser || !n.isEnabled || n.isEditable || n.isPassword) continue
            val own = listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
            val childLabels = (0 until n.childCount).mapNotNull { i ->
                val c = n.getChild(i) ?: return@mapNotNull null
                listOfNotNull(c.text?.toString(), c.contentDescription?.toString())
                    .firstOrNull { it.isNotBlank() }
            }
            val combined = (own + childLabels).joinToString(" ")
            val labelsToCheck = own + combined
            if (labelsToCheck.none { AutoRun.isNewProjectLabel(it) }) continue
            if (labelsToCheck.any { AutoRun.isNeverTapHomeLabel(it) }) continue
            val clickNode = when {
                n.isClickable -> n
                n.parent?.isClickable == true && n.parent?.isEnabled == true -> n.parent
                else -> null
            } ?: continue
            val bounds = boundsOf(clickNode)
            if (bounds.isEmpty) continue
            // Right side of the Projects row, button-sized only: an
            // old project card named "New" on the left never qualifies.
            if (bounds.centerX() < screenWidth() * 45 / 100) continue
            if (bounds.width() > screenWidth() * 50 / 100 ||
                bounds.height() > screenHeight() * 15 / 100) continue
            val key = "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
            val existing = byBounds[key]
            if (existing != null && existing !== clickNode) stacked.add(key)
            else if (existing == null) byBounds[key] = clickNode
        }
        stacked.forEach { byBounds.remove(it) }
        return byBounds.values.toList()
    }

    private fun waitForPrompt(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        // Generation already running (composer stays visible during it,
        // per Sheroz's screenshot): never fill/submit the next shot yet.
        if (AutoRun.isGenerating(labels, activePrompt(shot))) {
            q.lastAction = "Flow is still generating (\"Generating...\" / percent on screen). " +
                "Waiting before touching shot ${shot.index}; nothing will be filled or submitted yet."
            AutoRun.save(this, q)
            if (now - q.phaseStartedAt > AutoRun.RESULT_WAIT_TIMEOUT_MS) {
                stopRun("Stopped: Flow still shows Generating after 5 minutes, so shot ${shot.index} " +
                    "was never filled or submitted. Check Flow by hand, then re-arm if it is safe.")
            }
            return
        }

        // Wrong-project guard: a fresh run that did not create its
        // project via + New must not silently submit into whatever
        // project Flow happens to be in, unless the user ticked
        // "use current project" when arming.
        if (q.pos == 0 && !q.newProjectTapped && !q.useCurrentProject &&
            !shot.tapped && !shot.imageTapped &&
            !AutoRun.isHomeScreen(labels) &&
            labels.any { AutoRun.isCreateNavLabel(it) || AutoRun.isProjectFilterTabLabel(it) }
        ) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow is already inside a project, and \"use current " +
                "project\" was not ticked when arming, so auto mode will not submit " +
                "into an existing project. Go to Flow home (auto mode taps + New for " +
                "a fresh project), or re-arm with \"use current project\" ticked. " +
                "Nothing was tapped or spent.")
            return
        }

        // Image done: the next step is the (uncalibrated) animate
        // entry point on the finished image card/detail screen.
        if (shot.stage == AutoRun.STAGE_IMAGE_DONE) {
            animateStep(q, shot, nodes, labels, now)
            return
        }

        // Flow HOME first, before any editable check (home can carry
        // a search box; v0.6.2 stuck because home sat behind the
        // no-editables branch and its label match was too narrow).
        // + New is tapped regardless of Use-current-project: that
        // toggle only means "don't force fresh when already inside
        // a project" — on home there is no current project to use.
        if (AutoRun.isHomeScreen(labels)) {
            handleFlowHome(q, shot, nodes, now)
            return
        }

        val editables = nodes.filter {
            it.isVisibleToUser && it.isEditable && !it.isPassword && it.isEnabled
        }
        if (editables.isEmpty()) {
            // Project screen: exact "Create" pill opens the composer.
            // Navigation only, max once per shot, denylist already checked.
            val createNav = exactLabelCandidates(nodes) { AutoRun.isCreateNavLabel(it) }
            // Back closing the settings sheet can also close the
            // composer to the project screen: tap Create once to
            // reopen and continue, without re-verifying settings.
            val sheetWasVerified = shot.imageSettingsVerified ||
                (shot.imageSettingsBackTapped && shot.imageHeaderCredits >= 0) ||
                q.settingsVerified
            val reopenAfterSheet = shot.createNavTapped && sheetWasVerified &&
                !shot.sheetReopenTapped
            if (createNav.size == 1 && (!shot.createNavTapped || reopenAfterSheet)) {
                if (reopenAfterSheet) shot.sheetReopenTapped = true
                shot.createNavTapped = true
                q.lastAction = if (reopenAfterSheet)
                    "Back closed the composer with the settings sheet; tapping Create " +
                        "once to reopen it for shot ${shot.index} (settings already " +
                        "verified, no re-check loop)."
                else "Tapping Create once to open the composer for shot ${shot.index} " +
                    "(navigation only; Create is never the submit button)."
                AutoRun.save(this, q)
                if (!tapNode(createNav.first())) {
                    stopRun("Stopped: the Create tap to open the composer for shot ${shot.index} did not land. " +
                        "Open the composer by hand in Flow, then re-arm. Nothing was submitted.")
                }
                return
            }
            if (createNav.size > 1) {
                q.diagLabels = diagnosticLabels(nodes)
                AutoRun.save(this, q)
                stopRun("Stopped: ${createNav.size} buttons are labelled Create and there is no prompt box, " +
                    "so auto mode will not guess which opens the composer. Nothing was tapped.")
                return
            }
            q.diagLabels = diagnosticLabels(nodes)
            q.lastAction = "Waiting for the composer for shot ${shot.index}. " +
                "In the Flow app, tap + New on the home screen or Create in a project so \"What do you want to make?\" is on screen."
            AutoRun.save(this, q)
            if (now - q.phaseStartedAt > AutoRun.PROMPT_WAIT_TIMEOUT_MS) {
                stopRun("Stopped: no composer/prompt box found in the Flow app for shot ${shot.index} " +
                    "within 3 minutes. Send Spark a screenshot of the Flow screen so it can be calibrated.")
            }
            return
        }
        val target = pickPromptBox(editables)
        if (target == null) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: found ${editables.size} text boxes in Flow and could not tell which is the prompt box. " +
                "Nothing was filled or tapped. Send Spark a screenshot of this Flow screen.")
            return
        }

        // Composer-presence guard (red team: a search box qualified as
        // the prompt box and got filled). Require composer cues.
        val composerCues = AutoRun.COMPOSER_HINT in AutoRun.normalizeLabel(target.hintText) ||
            labels.any { AutoRun.isImageModelLabel(it) || AutoRun.isVeoModelLabel(it) ||
                AutoRun.isOmniModelLabel(it) || AutoRun.isImageTabLabel(it) ||
                AutoRun.isVideoTabLabel(it) }
        if (!composerCues) {
            q.diagLabels = diagnosticLabels(nodes)
            q.lastAction = "A text box is visible but no Flow composer cues " +
                "(hint/model/mode tabs), so auto mode will not fill it. Open the " +
                "composer with Create in Flow."
            AutoRun.save(this, q)
            if (now - q.phaseStartedAt > AutoRun.PROMPT_WAIT_TIMEOUT_MS) {
                stopRun("Stopped: no verified Flow composer found for shot ${shot.index} " +
                    "within 3 minutes. Nothing was filled or submitted.")
            }
            return
        }

        // Strong continuity Phase A: first-frame image in Image mode.
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            imageComposer(q, shot, target, nodes, labels, now)
            return
        }

        // Wrong-model / wrong-count composer (Omni 24 credits, or
        // x2/x3/x4): fix it in the settings sheet before anything else.
        // Omni's row is never tapped; Veo 3.1 - Lite x1 is enforced there.
        val omniPresent = labels.any { AutoRun.isOmniModelLabel(it) }
        val badOutputCount = AutoRun.combinedCountTokens(labels).any { it in 2..4 }
        if (omniPresent || badOutputCount) {
            enterSettingsVerification(q, shot, now, sheetAlreadyOpen = false)
            return
        }

        // Video mode must be verified BEFORE filling, so credits can
        // never be spent on an image. Screenshots show Image mode with
        // model "Nano Banana 3" selected by default.
        when (videoModeState(nodes, labels)) {
            VideoModeState.CONFIRMED -> {
                if (!shot.videoModeVerified) {
                    shot.videoModeVerified = true
                    AutoRun.save(this, q)
                }
            }
            VideoModeState.IMAGE, VideoModeState.UNKNOWN -> {
                if (shot.videoModeTapped) {
                    if (now - shot.videoModeTapAt > AutoRun.VIDEO_MODE_WAIT_TIMEOUT_MS) {
                        q.diagLabels = diagnosticLabels(nodes)
                        AutoRun.save(this, q)
                        stopRun("Stopped: tapped the Video tab for shot ${shot.index} but could not verify " +
                            "Video mode (model still looks like an image model, or no video cue appeared). " +
                            "Tap the video-camera icon in Flow yourself so the model shows Veo 3.1 - Lite, " +
                            "then re-arm. Nothing was filled or submitted; no credits spent.")
                    } else {
                        q.lastAction = "Video tab tapped for shot ${shot.index}; waiting to verify Video mode " +
                            "before filling anything."
                        AutoRun.save(this, q)
                    }
                    return
                }
                val videoTab = findVideoTab(nodes)
                if (videoTab == null) {
                    q.diagLabels = diagnosticLabels(nodes)
                    AutoRun.save(this, q)
                    stopRun("Stopped: Flow does not look like it is in Video mode for shot ${shot.index} " +
                        "(Image / Nano Banana cues, or mode unknown) and the Video tab could not be found " +
                        "safely. Tap the video-camera icon in Flow yourself so the model shows " +
                        "Veo 3.1 - Lite, then re-arm. Nothing was filled or submitted; no credits spent.")
                    return
                }
                // Persist before the tap: one Video-tab tap per shot maximum.
                shot.videoModeTapped = true
                shot.videoModeTapAt = now
                q.lastAction = "Flow is in Image mode; tapping the Video tab once for shot ${shot.index}, " +
                    "then verifying Video mode before filling."
                AutoRun.save(this, q)
                if (!tapNode(videoTab)) {
                    stopRun("Stopped: the Video tab tap for shot ${shot.index} did not land. " +
                        "Tap the video icon in Flow yourself, then re-arm. Nothing was submitted.")
                }
                return
            }
        }

        // Settings verification before the first submit of a run, and
        // again whenever the composer summary is not Veo + x1.
        val veoPresent = labels.any { AutoRun.isVeoModelLabel(it) }
        val x1Present = AutoRun.combinedCountProof(labels) == 1
        if (!q.settingsVerified || !veoPresent || !x1Present) {
            enterSettingsVerification(q, shot, now, sheetAlreadyOpen = false)
            return
        }

        if (fillPrompt(target, shot.prompt)) {
            shot.fillVerified = true
            q.phase = AutoRun.PHASE_FIND_SUBMIT
            q.phaseStartedAt = now
            q.lastAction = "Video mode verified and prompt filled for shot ${shot.index}. " +
                "Looking for the submit arrow (bottom-right)."
            AutoRun.save(this, q)
            handler.postDelayed({ tick() }, 1_500L)
        } else {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: the prompt could not be filled for shot ${shot.index} " +
                "(set-text and paste both failed verification). Nothing was generated; no credits spent by auto mode.")
        }
    }

    // --- settings-sheet verification (Veo / x1 / aspect / header = 10) ---

    // --- strong continuity Phase A: first-frame image, then animate ---

    private fun imageModeState(
        nodes: List<AccessibilityNodeInfo>, labels: List<String>
    ): ImageModeState {
        val imageModel = labels.any { AutoRun.isImageModelLabel(it) }
        val videoModel = labels.any { AutoRun.isVeoModelLabel(it) || AutoRun.isOmniModelLabel(it) }
        var imageSelected = false
        var videoSelected = false
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            if (AutoRun.isImageTabLabel(nodeLabel(n)) && isSelectedDeep(n)) imageSelected = true
            if (AutoRun.isVideoTabLabel(nodeLabel(n)) && isSelectedDeep(n)) videoSelected = true
        }
        if (videoModel || videoSelected) return ImageModeState.VIDEO
        if (imageModel || imageSelected) return ImageModeState.CONFIRMED
        return ImageModeState.UNKNOWN
    }

    /**
     * The Image tab, called only when Image mode is NOT confirmed.
     * Exact "Image" label first; else the clickable icon-only node
     * immediately LEFT of the selected Video pill, same row
     * ([image icon][Video][sparkle] in Sheroz's recording).
     */
    private fun findImageTab(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val exact = exactLabelCandidates(nodes) { AutoRun.isImageTabLabel(it) }
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return null
        val videoPill = nodes.firstOrNull {
            it.isVisibleToUser && !it.isEditable && AutoRun.isVideoTabLabel(nodeLabel(it))
        } ?: return null
        val pillBounds = boundsOf(videoPill.parent?.takeIf { it.isClickable } ?: videoPill)
        if (pillBounds.isEmpty) return null
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || !n.isEnabled || !n.isClickable) return@filter false
            if (n.isEditable || n.isPassword) return@filter false
            if (!n.text.isNullOrBlank()) return@filter false
            if (!n.contentDescription.isNullOrBlank()) return@filter false
            val b = boundsOf(n)
            if (b.isEmpty) return@filter false
            val sameRow = b.centerY() >= pillBounds.top - pillBounds.height() / 4 &&
                b.centerY() <= pillBounds.bottom + pillBounds.height() / 4
            val immediatelyLeft = b.right <= pillBounds.left + 8 &&
                pillBounds.left - b.right <= pillBounds.width()
            val pillSized = b.width() <= pillBounds.width() &&
                b.height() <= pillBounds.height() * 2
            sameRow && immediatelyLeft && pillSized
        }.sortedByDescending { boundsOf(it).right }
        return candidates.firstOrNull()
    }

    private fun imageComposer(
        q: AutoRun.Queue, shot: AutoRun.AutoShot, target: AccessibilityNodeInfo,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        // Image mode must be verified before filling: the first-frame
        // image anchors continuity, a video here would waste credits.
        when (imageModeState(nodes, labels)) {
            ImageModeState.CONFIRMED -> {
                if (!shot.imageModeVerified) {
                    shot.imageModeVerified = true
                    AutoRun.save(this, q)
                }
            }
            ImageModeState.VIDEO, ImageModeState.UNKNOWN -> {
                if (shot.imageModeTapped) {
                    if (now - shot.imageModeTapAt > AutoRun.VIDEO_MODE_WAIT_TIMEOUT_MS) {
                        q.diagLabels = diagnosticLabels(nodes)
                        AutoRun.save(this, q)
                        stopRun("Stopped: tapped the Image tab for shot ${shot.index} but could not " +
                            "verify Image mode (Nano Banana). Tap the image icon in Flow yourself " +
                            "so the model shows Nano Banana 3, then re-arm. Nothing was filled " +
                            "or submitted; no credits spent.")
                    } else {
                        q.lastAction = "Image tab tapped for shot ${shot.index}; waiting to verify " +
                            "Image mode before filling the first-frame prompt."
                        AutoRun.save(this, q)
                    }
                    return
                }
                val imageTab = findImageTab(nodes)
                if (imageTab == null) {
                    q.diagLabels = diagnosticLabels(nodes)
                    AutoRun.save(this, q)
                    stopRun("Stopped: Flow does not look like it is in Image mode for shot " +
                        "${shot.index} and the Image tab could not be found safely. Tap the " +
                        "image icon in Flow yourself so the model shows Nano Banana 3, then " +
                        "re-arm. Nothing was filled or submitted; no credits spent.")
                    return
                }
                // Persist before the tap: one Image-tab tap per shot.
                shot.imageModeTapped = true
                shot.imageModeTapAt = now
                q.lastAction = "Continuity mode: tapping the Image tab once for shot " +
                    "${shot.index}'s first-frame image, then verifying Image mode."
                AutoRun.save(this, q)
                if (!tapNode(imageTab)) {
                    stopRun("Stopped: the Image tab tap for shot ${shot.index} did not land. " +
                        "Tap the image icon in Flow yourself, then re-arm. Nothing submitted.")
                }
                return
            }
        }

        // Image cost is unknown until the settings sheet is read.
        // Never assume first-frame images are free.
        if (!shot.imageSettingsVerified) {
            imageSettingsSheet(q, shot, nodes, labels, now)
            return
        }

        if (fillPrompt(target, shot.imagePrompt)) {
            shot.imageFillVerified = true
            q.phase = AutoRun.PHASE_FIND_SUBMIT
            q.phaseStartedAt = now
            q.lastAction = "Image mode verified and first-frame prompt filled for shot " +
                "${shot.index}. Looking for the submit arrow (bottom-right)."
            AutoRun.save(this, q)
            handler.postDelayed({ tick() }, 1_500L)
        } else {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: the first-frame image prompt could not be filled for shot " +
                "${shot.index}. Nothing was generated; no credits spent by auto mode.")
        }
    }

    /**
     * Image-mode settings sheet: read "Generating will use N AI
     * credits" before any image submit. N > 0 stops the run unless
     * the user confirmed image credits in the arm dialog. Also
     * enforces x1 and plan aspect when those controls are present.
     * Sheet must be closed and verified gone before filling.
     */
    private fun imageSettingsSheet(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        val sheetPresent = AutoRun.isSettingsSheetPresent(labels, activePrompt(shot))
        if (!sheetPresent) {
            if (shot.imageSettingsCloseTapped && shot.imageHeaderCredits >= 0) {
                // Sheet gone and composer present (this branch runs
                // from the composer): verified, continue to fill.
                shot.imageSettingsVerified = true
                q.sheetCloseAttempts = 0; q.sheetCloseLastAt = 0L
                trace(q, "image sheet closed+verified shot ${shot.index}")
                q.lastAction = "Image settings verified and sheet closed: Nano Banana, " +
                    "${shot.imageHeaderCredits} AI credits for shot ${shot.index}'s " +
                    "first-frame image. Continuing."
                AutoRun.save(this, q)
                handler.postDelayed({ tick() }, 800L)
                return
            }
            if (shot.imageSettingsOpenTapped) {
                if (now - q.phaseStartedAt > AutoRun.SETTINGS_WAIT_TIMEOUT_MS) {
                    q.diagLabels = diagnosticLabels(nodes)
                    AutoRun.save(this, q)
                    stopRun("Stopped: Flow's Image-mode settings sheet never appeared, so " +
                        "the image credit cost for shot ${shot.index} is unknown and auto " +
                        "mode will not submit. Open the settings sheet by hand in Flow, " +
                        "check the credit header, then re-arm. No credits spent.")
                } else {
                    q.lastAction = "Opening Flow's settings sheet to read the image " +
                        "credit cost for shot ${shot.index} (never assumed free)."
                    AutoRun.save(this, q)
                }
                return
            }
            val anchor = findSettingsAnchor(nodes)
            if (anchor == null) {
                q.diagLabels = diagnosticLabels(nodes)
                AutoRun.save(this, q)
                stopRun("Stopped: the composer model/settings row could not be found, so " +
                    "the image credit cost for shot ${shot.index} cannot be read and auto " +
                    "mode will not submit. Open the settings sheet by hand in Flow, check " +
                    "the header, then re-arm. No credits spent.")
                return
            }
            shot.imageSettingsOpenTapped = true
            q.lastAction = "Continuity mode: opening the settings sheet once to read " +
                "the first-frame image cost for shot ${shot.index}."
            AutoRun.save(this, q)
            if (!tapNode(anchor)) {
                stopRun("Stopped: the settings-row tap for shot ${shot.index} did not land, " +
                    "so the image cost is unknown and nothing was submitted. Check Flow by hand.")
            }
            return
        }

        // Sheet open: read the header first. Unknown cost = stop.
        val headerCredits = AutoRun.parseSettingsHeaderCredits(labels, activePrompt(shot))
        if (headerCredits == null) {
            stopSheet(q, labels, "Stopped: the Image-mode settings header credit cost could not be read " +
                "for shot ${shot.index}, so auto mode will not submit an image of unknown " +
                "cost. Read the sheet by hand in Flow, then re-arm. No credits spent.")
            return
        }
        shot.imageHeaderCredits = headerCredits
        if (labels.any { AutoRun.isOmniModelLabel(it) }) {
            stopSheet(q, labels, "Stopped: Omni is showing in the Image-mode " +
                "settings sheet for shot ${shot.index}, so nothing was submitted. " +
                "Select Nano Banana by hand, then re-arm.")
            return
        }
        // Settle after a geometric/label segment tap before
        // re-reading token+header proof.
        if (shot.imageSettingsLastTapAt != 0L &&
            now - shot.imageSettingsLastTapAt < AutoRun.SETTINGS_SETTLE_MS) {
            q.lastAction = "Image settings updated after a tap; waiting a " +
                "moment, then re-reading count token + credit header."
            AutoRun.save(this, q)
            return
        }
        // Output count proof (v0.6.4): segment labels are not
        // exposed; the combined label "nano banana 3 x1" token is
        // the proof. x2/x3/x4 (or no token) -> tap x1 cell once
        // (label node if exposed, else geometric leftmost count
        // cell), then require token x1 + header gate on re-read.
        val countProof = AutoRun.combinedCountProof(labels)
        if (countProof != 1) {
            if (shot.imageSettingsCountTapped) {
                stopSheet(q, labels, "Stopped: tapped x1 once in the image " +
                    "settings sheet but the count proof is still " +
                    "${countProof?.let { "x$it" } ?: "missing"} (header " +
                    "$headerCredits AI credits), so shot ${shot.index} was " +
                    "not submitted (multi-output multiplies credits). Set x1 by hand in Flow, then re-arm.")
                return
            }
            shot.imageSettingsCountTapped = true
            shot.imageSettingsLastTapAt = now
            val x1Node = sheetSegmentCandidate(nodes, "x1")
            q.lastAction = "Image settings: count proof " +
                "${countProof?.let { "x$it" } ?: "missing"}; tapping x1 once " +
                "(${if (x1Node != null) "label" else "geometric cell"}) for " +
                "shot ${shot.index}, then re-reading token + header."
            if (!AutoRun.save(this, q)) {
                stopSheet(q, labels, "Stopped: could not save the x1 tap " +
                    "guard, so auto mode will not tap. Free storage, re-arm.")
                return
            }
            val outcome = if (x1Node != null) {
                SheetTapOutcome(tapNode(x1Node, allowGesture = false),
                    "x1 label node")
            } else {
                tapSheetCellGeometric(nodes, AutoRun.SHEET_COUNT_CELLS, 0,
                    AutoRun.SHEET_ROW_COUNT)
            }
            if (!outcome.tapped) {
                stopSheet(q, labels, "Stopped: the x1 tap in image settings " +
                    "did not land safely, so shot ${shot.index} was not " +
                    "submitted. Set x1 by hand, then re-arm.", outcome.diag)
                return
            }
            q.diagLabels = outcome.diag
            AutoRun.save(this, q)
            handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
            return
        }
        // Plan aspect: image sheet row is 5 cells
        // [16:9,4:3,1:1,3:4,9:16]; labels unexposed, so tap the
        // desired cell geometrically once (idempotent), then
        // re-read header before Back-close. Label node wins if
        // Flow ever exposes it selected/tappable.
        val aspectNode = sheetSegmentCandidate(nodes, q.aspect)
        val aspectSelected = aspectNode != null && isSelectedDeep(aspectNode)
        if (!aspectSelected && !shot.imageSettingsAspectTapped) {
            val idx = AutoRun.IMAGE_SHEET_ASPECTS.indexOf(q.aspect)
            if (idx < 0) {
                stopSheet(q, labels, "Stopped: aspect ${q.aspect} is not an " +
                    "image-sheet aspect. Set it by hand, then re-arm.")
                return
            }
            shot.imageSettingsAspectTapped = true
            shot.imageSettingsLastTapAt = now
            q.lastAction = "Image settings: x1 proven by combined-label " +
                "token; tapping aspect ${q.aspect} cell ${idx + 1}/5 once " +
                "(${if (aspectNode != null) "label" else "geometric"}) for " +
                "shot ${shot.index}, then re-reading the header."
            if (!AutoRun.save(this, q)) {
                stopSheet(q, labels, "Stopped: could not save the aspect " +
                    "tap guard, so auto mode will not tap. Free storage, re-arm.")
                return
            }
            val outcome = if (aspectNode != null) {
                SheetTapOutcome(tapNode(aspectNode, allowGesture = false),
                    "aspect label node")
            } else {
                tapSheetCellGeometric(nodes,
                    AutoRun.IMAGE_SHEET_ASPECTS.size, idx,
                    AutoRun.SHEET_ROW_ASPECT)
            }
            if (!outcome.tapped) {
                stopSheet(q, labels, "Stopped: the aspect ${q.aspect} tap " +
                    "in image settings did not land safely, so shot " +
                    "${shot.index} was not submitted. Set aspect " +
                    "${q.aspect} by hand, then re-arm.", outcome.diag)
                return
            }
            q.diagLabels = outcome.diag
            AutoRun.save(this, q)
            handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
            return
        }
        // Header gate AFTER count+aspect taps (re-read this tick):
        // Nano Banana + x1 token + header. Header 0 (free image)
        // passes even if image credits were not confirmed.
        if (headerCredits > AutoRun.MAX_IMAGE_CREDITS_PER_SHOT ||
            q.imageCreditsSpent + headerCredits > AutoRun.MAX_IMAGE_CREDITS_PER_RUN) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow will charge $headerCredits AI credits for shot " +
                "${shot.index}'s first-frame image, over the image cap " +
                "(${AutoRun.MAX_IMAGE_CREDITS_PER_SHOT} per image, " +
                "${AutoRun.MAX_IMAGE_CREDITS_PER_RUN} per run; already spent " +
                "${q.imageCreditsSpent}). Nothing was submitted.")
            return
        }
        if (headerCredits > 0 && !q.imageCreditsConfirmed) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow will charge $headerCredits AI credits for shot " +
                "${shot.index}'s first-frame image, and image credits were not confirmed " +
                "in the arm dialog. Nothing was submitted. Re-arm with image credits " +
                "confirmed, or turn Continuity mode off for video-only.")
            return
        }
        if (q.sheetCloseAttempts == 0) trace(q, "image proof ok: " +
            "x1 token, aspect ${q.aspect}, header $headerCredits")
        q.lastAction = "Image settings proof: Nano Banana, x1 by " +
            "combined-label token, aspect ${q.aspect} cell tapped, header " +
            "$headerCredits AI credits after taps. Closing sheet via Back."
        // Verified: close via ladder (Back -> composer-row toggle
        // -> swipe down), settle grace after each attempt, sheet
        // verified gone before filling. Composer X never tapped.
        // If a close also closes the composer, waitForPrompt taps
        // Create once to reopen without re-verifying.
        shot.imageSettingsCloseTapped = true
        shot.imageSettingsBackTapped = true
        if (!closeSheetStep(q, shot, nodes, now, "image")) {
            stopSheet(q, labels, "Stopped: the image settings sheet is still " +
                "open after Back, composer-row tap and swipe-down, so shot " +
                "${shot.index} was not filled or submitted. Close it by hand " +
                "(tap the Nano Banana row), then re-arm.")
        }
    }

    /**
     * Animate step (uncalibrated UI): exact labels only, exactly one
     * candidate, one persisted tap. None/ambiguous after a short
     * settle wait = visible stop with diagnostics; the shot stays
     * image_done and no video credits are spent. This is the safe
     * first-Oppo-test behaviour until Sheroz screenshots the options
     * on a finished image card and the composer "+" attach menu.
     */
    private fun animateStep(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        if (shot.animateTapped) {
            // Already tapped once: the video composer should follow.
            shot.stage = AutoRun.STAGE_VIDEO_PENDING
            q.phase = AutoRun.PHASE_WAIT_FOR_PROMPT
            q.phaseStartedAt = now
            q.lastAction = "Animate was already tapped for shot ${shot.index}; waiting " +
                "for the video composer (Veo settings will be verified before submit)."
            AutoRun.save(this, q)
            return
        }
        // Home-screen trap: "Animate photo" is also a Flow HOME card.
        // Never tap it there; it must be on the finished image itself.
        if (AutoRun.isHomeScreen(labels)) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: first-frame image for shot ${shot.index} is done, but Flow " +
                "is on its home screen, where \"Animate photo\" is a home card, not this " +
                "image's animate option. Open the project and the finished image by hand, " +
                "screenshot its options for Spark, then re-arm. No video credits spent.")
            return
        }
        // Project-list trap (red team: a project named "Animate").
        if (labels.any { AutoRun.isProjectFilterTabLabel(it) ||
                AutoRun.normalizeLabel(it) == AutoRun.HOME_PROJECTS_LABEL }) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: first-frame image for shot ${shot.index} is done, but Flow " +
                "shows a project list, where an exact animate label could be a project " +
                "name. Open the finished image by hand and screenshot its options. " +
                "No video credits spent.")
            return
        }
        val candidates = exactLabelCandidates(nodes) { AutoRun.isAnimateLabel(it) }
            .filter { !AutoRun.isNeverTapHomeLabel(nodeLabel(it)) }
        if (candidates.size == 1) {
            // Persist before the tap: one animate tap per shot maximum.
            shot.animateTapped = true
            shot.stage = AutoRun.STAGE_VIDEO_PENDING
            shot.createNavTapped = false
            // Settings verification budget is per shot: continuity
            // re-verifies after every animate, so a per-run cap of 2
            // made shot 3 impossible.
            q.settingsVerifyCount = 0
            shot.videoModeTapped = false
            shot.videoModeVerified = false
            shot.fillVerified = false
            q.settingsVerified = false
            q.phase = AutoRun.PHASE_WAIT_FOR_PROMPT
            q.phaseStartedAt = now
            q.lastAction = "First-frame image done for shot ${shot.index}; tapping the " +
                "exact animate option once, then verifying Veo 3.1 - Lite + x1 + " +
                "10 credits before any video submit."
            if (!AutoRun.save(this, q)) {
                stopRun("Stopped: could not save the animate tap guard for shot " +
                    "${shot.index}, so auto mode will not tap. Free storage, re-arm.")
                return
            }
            if (!tapNode(candidates.first(), allowGesture = false)) {
                shot.stage = AutoRun.STAGE_IMAGE_DONE
                AutoRun.save(this, q)
                stopRun("Stopped: the animate tap for shot ${shot.index} did not land. " +
                    "The first-frame image is done (stage image_done); no video credits " +
                    "were spent. Tap animate by hand in Flow, then re-arm.")
            }
            return
        }
        // Give the project/detail screen a short settle window, then
        // stop visibly instead of inventing taps for unknown screens.
        if (now - q.phaseStartedAt < 30_000L) {
            q.lastAction = "First-frame image done for shot ${shot.index}. Looking for an " +
                "exact animate option (Animate / Animate photo / Turn into video / " +
                "Make video / Use as reference / Add to prompt) on the finished image."
            AutoRun.save(this, q)
            return
        }
        q.diagLabels = diagnosticLabels(nodes)
        AutoRun.save(this, q)
        stopRun("Stopped: first-frame image for shot ${shot.index} is done (stage " +
            "image_done), but no exact animate option was found " +
            "(${candidates.size} candidate(s)), so auto mode will not guess and no " +
            "video credits were spent. In Flow, tap the finished image card and " +
            "screenshot its options for Spark; also tap + in the composer and " +
            "screenshot the attach options. Then re-arm.")
    }

    private fun captureFailedBaseline(
        q: AutoRun.Queue, shot: AutoRun.AutoShot, labels: List<String>
    ) {
        if (shot.tapped || shot.imageTapped || shot.failedBaselineCount >= 0) return
        // Project screen only (not home: failed cards are not visible
        // there, and a fresh + New project must get its own baseline).
        val onProjectScreen = labels.any {
            AutoRun.isCreateNavLabel(it) || AutoRun.isProjectFilterTabLabel(it)
        }
        if (!onProjectScreen) return
        shot.failedBaselineCount = AutoRun.failedRefundedCount(labels, activePrompt(shot))
        if (shot.failedBaselineCount > 0 && !shot.failedBaselineNoted) {
            shot.failedBaselineNoted = true
            q.lastAction = "Note: ${shot.failedBaselineCount} pre-existing failed/refunded card(s) " +
                "already in this project before shot ${shot.index}; auto mode ignores those and " +
                "only stops if a NEW failed card appears after its submit."
        }
        AutoRun.save(this, q)
    }

    private fun enterSettingsVerification(
        q: AutoRun.Queue, shot: AutoRun.AutoShot, now: Long, sheetAlreadyOpen: Boolean
    ) {
        if (q.settingsVerifyCount >= AutoRun.MAX_SETTINGS_VERIFICATIONS) {
            stopRun("Stopped: Flow settings (Veo 3.1 - Lite, x1, aspect ${q.aspect}, " +
                "10 AI credits) could not be kept verified after " +
                "${AutoRun.MAX_SETTINGS_VERIFICATIONS} checks, so shot ${shot.index} was not " +
                "submitted. Set Veo 3.1 - Lite, x1 and aspect ${q.aspect} by hand in Flow's " +
                "settings sheet, then re-arm. No credits spent by auto mode.")
            return
        }
        q.settingsVerifyCount += 1
        q.settingsVerified = false
        q.settingsStep = if (sheetAlreadyOpen) AutoRun.SETTINGS_STEP_CHECK_SHEET
            else AutoRun.SETTINGS_STEP_OPEN_SHEET
        q.settingsStartedAt = now
        q.settingsLastTapAt = 0L
        q.settingsOpenTapped = false
        q.settingsAspectTapped = false
        q.settingsCountTapped = false
        q.settingsModelDropdownTapped = false
        q.settingsModelRowTapped = false
        q.settingsCloseTapped = false
        q.settingsBackTapped = false
        q.settingsHeaderVerified = false
        q.settingsAspectVerified = false
        q.sheetCloseAttempts = 0; q.sheetCloseLastAt = 0L
        trace(q, "verify video settings shot ${shot.index}" +
            if (sheetAlreadyOpen) " (sheet pre-open)" else "")
        q.phase = AutoRun.PHASE_VERIFY_SETTINGS
        q.phaseStartedAt = now
        q.lastAction = "Verifying Flow settings for shot ${shot.index} before submitting: " +
            "Veo 3.1 - Lite (never Omni), x1, aspect ${q.aspect}, header must say 10 AI credits."
        AutoRun.save(this, q)
        handler.postDelayed({ tick() }, 800L)
    }

    private fun settingsTap(
        q: AutoRun.Queue, node: AccessibilityNodeInfo, what: String,
        mark: () -> Unit
    ): Boolean {
        // Persist the tap flag BEFORE tapping: one tap per control per
        // verification, even across a crash/restart.
        mark()
        q.settingsLastTapAt = System.currentTimeMillis()
        q.lastAction = "Settings check: tapping $what once, then re-verifying the sheet."
        if (!AutoRun.save(this, q)) {
            stopRun("Stopped: could not save the settings tap guard ($what), so auto " +
                "mode will not tap (a crash could repeat it). Free storage, re-arm.")
            return false
        }
        if (!tapNode(node, allowGesture = false)) {
            stopRun("Stopped: the settings tap ($what) did not land, so auto mode will not " +
                "submit. Set Veo 3.1 - Lite, x1 and aspect ${q.aspect} by hand in Flow's " +
                "settings sheet, then re-arm. No credits spent.")
            return false
        }
        handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
        return true
    }

    private fun verifySettings(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        if (now - q.settingsStartedAt > AutoRun.SETTINGS_WAIT_TIMEOUT_MS) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Flow settings could not be verified within " +
                "${AutoRun.SETTINGS_WAIT_TIMEOUT_MS / 1000L}s (need Veo 3.1 - Lite, x1, " +
                "aspect ${q.aspect}, header 10 AI credits), so shot ${shot.index} was not " +
                "submitted. Check the settings sheet by hand, then re-arm. No credits spent.")
            return
        }
        val sheetPresent = AutoRun.isSettingsSheetPresent(labels, shot.prompt)
        val settling = q.settingsLastTapAt != 0L &&
            now - q.settingsLastTapAt < AutoRun.SETTINGS_SETTLE_MS

        when (q.settingsStep) {
            AutoRun.SETTINGS_STEP_OPEN_SHEET -> {
                if (sheetPresent) {
                    q.settingsStep = AutoRun.SETTINGS_STEP_CHECK_SHEET
                    q.lastAction = "Settings sheet is open; checking model, output count, " +
                        "aspect and the credit header."
                    AutoRun.save(this, q)
                    return
                }
                if (q.settingsOpenTapped) {
                    q.lastAction = "Tapped the composer model/settings row once; waiting for " +
                        "the settings sheet (\"Generating will use…\") to appear."
                    AutoRun.save(this, q)
                    return
                }
                val anchor = findSettingsAnchor(nodes)
                if (anchor == null) {
                    q.diagLabels = diagnosticLabels(nodes)
                    AutoRun.save(this, q)
                    stopRun("Stopped: the composer model/settings row could not be found uniquely, " +
                        "so settings (Veo/x1/aspect/10 credits) cannot be verified and shot " +
                        "${shot.index} was not submitted. Open the settings sheet by hand in " +
                        "Flow, check Veo 3.1 - Lite + x1, then re-arm.")
                    return
                }
                settingsTap(q, anchor, "the model/settings row to open the sheet") {
                    q.settingsOpenTapped = true
                }
            }
            AutoRun.SETTINGS_STEP_CHECK_SHEET -> {
                if (!sheetPresent) {
                    if (q.settingsHeaderVerified && q.settingsAspectVerified) {
                        q.settingsVerified = true
                        q.phase = AutoRun.PHASE_WAIT_FOR_PROMPT
                        q.phaseStartedAt = now
                        q.lastAction = "Settings verified and sheet closed: Veo 3.1 - Lite, x1, " +
                            "aspect ${q.aspect}, 10 AI credits. Continuing with shot ${shot.index}."
                        AutoRun.save(this, q)
                        handler.postDelayed({ tick() }, 800L)
                    } else if (q.settingsHeaderVerified && !q.settingsAspectVerified) {
                        // Back closed the whole sheet before aspect was
                        // checked: reopen once to verify aspect + header.
                        q.settingsStep = AutoRun.SETTINGS_STEP_OPEN_SHEET
                        q.settingsOpenTapped = false
                        q.settingsCloseTapped = false
                        q.settingsBackTapped = false
                        q.lastAction = "Settings header verified (10 AI credits) but aspect " +
                            "${q.aspect} is not checked yet; reopening the sheet to verify it."
                        AutoRun.save(this, q)
                        handler.postDelayed({ tick() }, 800L)
                    } else if (settling || q.settingsOpenTapped) {
                        q.lastAction = "Waiting for the settings sheet to appear for verification."
                        AutoRun.save(this, q)
                    } else {
                        stopRun("Stopped: the settings sheet disappeared before verification, so " +
                            "shot ${shot.index} was not submitted. Re-arm when Flow shows the composer.")
                    }
                    return
                }
                if (settling) {
                    q.lastAction = "Settings sheet updated after a tap; waiting a moment, then re-checking."
                    AutoRun.save(this, q)
                    return
                }
                val headerCredits = AutoRun.parseSettingsHeaderCredits(labels, shot.prompt)
                val omniPresent = labels.any { AutoRun.isOmniModelLabel(it) }
                val veoPresent = labels.any { AutoRun.isVeoModelLabel(it) }
                val modelListPresent = labels.any {
                    val l = AutoRun.normalizeLabel(it)
                    "24 credits" in l || "10 credits" in l
                } || (omniPresent && veoPresent)

                if (headerCredits == AutoRun.CREDITS_PER_SHOT) {
                    q.settingsHeaderVerified = true
                }

                // Model list open: aspect/count controls are not visible
                // in this layout, so handle the model first. Omni's row
                // is never tapped; Veo row only, once.
                if (modelListPresent) {
                    if (headerCredits != AutoRun.CREDITS_PER_SHOT) {
                        if (q.settingsModelRowTapped) {
                            stopRun("Stopped: tapped the Veo 3.1 - Lite row once but the settings " +
                                "header still does not say 10 AI credits (header: " +
                                "${headerCredits ?: "unreadable"}), so shot ${shot.index} was not " +
                                "submitted. Select Veo 3.1 - Lite + x1 by hand, then re-arm.")
                            return
                        }
                        val veoRow = findVeoModelRow(nodes)
                        if (veoRow == null) {
                            q.diagLabels = diagnosticLabels(nodes)
                            AutoRun.save(this, q)
                            stopRun("Stopped: the Veo 3.1 - Lite row in the model list could not " +
                                "be found uniquely (Omni 1.2 Flash is never tapped), so shot " +
                                "${shot.index} was not submitted. Select Veo 3.1 - Lite by hand, then re-arm.")
                            return
                        }
                        settingsTap(q, veoRow, "the Veo 3.1 - Lite model row (never Omni)") {
                            q.settingsModelRowTapped = true
                        }
                        return
                    }
                    // Header 10 in the list = Veo x1 selected. Return to
                    // the sheet (Back once) to verify aspect, unless aspect
                    // is already verified, then close the sheet.
                    if (q.settingsAspectVerified) {
                        q.settingsStep = AutoRun.SETTINGS_STEP_CLOSE_SHEET
                        q.lastAction = "Settings verified: header 10 AI credits, Veo 3.1 - Lite, " +
                            "x1, aspect ${q.aspect}. Closing the sheet before filling."
                        AutoRun.save(this, q)
                        handler.postDelayed({ tick() }, 800L)
                        return
                    }
                    if (!q.settingsBackTapped) {
                        q.settingsBackTapped = true
                        q.settingsLastTapAt = now
                        q.lastAction = "Model list shows Veo 3.1 - Lite at 10 AI credits; " +
                            "going Back once to the settings sheet to verify aspect ${q.aspect}."
                        AutoRun.save(this, q)
                        if (!backInFlow()) {
                            stopRun("Stopped: could not go Back from the model list to verify " +
                                "aspect, so shot ${shot.index} was not submitted. Check settings by hand, then re-arm.")
                        }
                        return
                    }
                    q.settingsStep = AutoRun.SETTINGS_STEP_CLOSE_SHEET
                    q.lastAction = "Settings header verified (10 AI credits); closing the sheet " +
                        "to re-verify aspect from the composer if needed."
                    AutoRun.save(this, q)
                    handler.postDelayed({ tick() }, 800L)
                    return
                }

                // Wrong model first: Omni present (not model list,
                // handled above). Open dropdown; NEVER tap Omni.
                if (omniPresent) {
                    if (q.settingsModelDropdownTapped) {
                        q.lastAction = "Tapped the model dropdown once; waiting for the model list."
                        AutoRun.save(this, q)
                        return
                    }
                    val dropdown = findSettingsAnchor(nodes)
                    if (dropdown == null) {
                        q.diagLabels = diagnosticLabels(nodes)
                        AutoRun.save(this, q)
                        stopRun("Stopped: Omni is selected and the model dropdown could not be " +
                            "found uniquely, so shot ${shot.index} was not submitted. Select " +
                            "Veo 3.1 - Lite by hand (Omni is 24 credits), then re-arm.")
                        return
                    }
                    settingsTap(q, dropdown, "the model dropdown to open the model list") {
                        q.settingsModelDropdownTapped = true
                    }
                    return
                }

                // Output count proof (v0.6.4): segment labels are
                // not exposed; combined label token ("veo 3.1 lite
                // x1") is proof. x2/x3/x4 or missing -> tap x1 cell
                // once (label if exposed, else geometric leftmost
                // count cell), then require token x1 + header 10.
                val countProof = AutoRun.combinedCountProof(labels)
                if (countProof != 1) {
                    if (q.settingsCountTapped) {
                        stopSheet(q, labels, "Stopped: tapped x1 once in the " +
                            "settings sheet but count proof is still " +
                            "${countProof?.let { "x$it" } ?: "missing"} " +
                            "(header ${headerCredits ?: "unreadable"} AI " +
                            "credits), so shot ${shot.index} was not " +
                            "submitted. Set x1 by hand, then re-arm.")
                        return
                    }
                    q.settingsCountTapped = true
                    q.settingsLastTapAt = now
                    val x1Node = sheetSegmentCandidate(nodes, "x1")
                    q.lastAction = "Settings check: count proof " +
                        "${countProof?.let { "x$it" } ?: "missing"}; tapping " +
                        "x1 once (${if (x1Node != null) "label" else "geometric cell"}), " +
                        "then re-reading token + header."
                    if (!AutoRun.save(this, q)) {
                        stopSheet(q, labels, "Stopped: could not save the " +
                            "x1 tap guard, so auto mode will not tap. " +
                            "Free storage, re-arm.")
                        return
                    }
                    val outcome = if (x1Node != null) {
                        SheetTapOutcome(tapNode(x1Node, allowGesture = false),
                            "x1 label node")
                    } else {
                        tapSheetCellGeometric(nodes,
                            AutoRun.SHEET_COUNT_CELLS, 0,
                            AutoRun.SHEET_ROW_COUNT)
                    }
                    if (!outcome.tapped) {
                        stopSheet(q, labels, "Stopped: the x1 tap in the " +
                            "settings sheet did not land safely, so shot " +
                            "${shot.index} was not submitted. Set x1 by " +
                            "hand, then re-arm.", outcome.diag)
                        return
                    }
                    q.diagLabels = outcome.diag
                    AutoRun.save(this, q)
                    handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
                    return
                }

                // Aspect: video sheet row is 2 cells [16:9,9:16];
                // labels unexposed, tap desired cell geometrically
                // once (idempotent), then re-read header. Label
                // node wins if Flow ever exposes it.
                val aspectNode = sheetSegmentCandidate(nodes, q.aspect)
                val aspectSelected = aspectNode != null && isSelectedDeep(aspectNode)
                if (aspectSelected || q.settingsAspectTapped) {
                    q.settingsAspectVerified = true
                } else {
                    val idx = AutoRun.VIDEO_SHEET_ASPECTS.indexOf(q.aspect)
                    if (idx < 0) {
                        stopSheet(q, labels, "Stopped: aspect ${q.aspect} " +
                            "is not a video-sheet aspect. Set it by hand, " +
                            "then re-arm.")
                        return
                    }
                    q.settingsAspectTapped = true
                    q.settingsLastTapAt = now
                    q.lastAction = "Settings check: x1 proven by combined-" +
                        "label token; tapping aspect ${q.aspect} cell " +
                        "${idx + 1}/2 once " +
                        "(${if (aspectNode != null) "label" else "geometric"}), " +
                        "then re-reading the header."
                    if (!AutoRun.save(this, q)) {
                        stopSheet(q, labels, "Stopped: could not save the " +
                            "aspect tap guard, so auto mode will not tap. " +
                            "Free storage, re-arm.")
                        return
                    }
                    val outcome = if (aspectNode != null) {
                        SheetTapOutcome(tapNode(aspectNode, allowGesture = false),
                            "aspect label node")
                    } else {
                        tapSheetCellGeometric(nodes,
                            AutoRun.VIDEO_SHEET_ASPECTS.size, idx,
                            AutoRun.SHEET_ROW_ASPECT)
                    }
                    if (!outcome.tapped) {
                        stopSheet(q, labels, "Stopped: the aspect " +
                            "${q.aspect} tap in the settings sheet did not " +
                            "land safely, so shot ${shot.index} was not " +
                            "submitted. Set aspect ${q.aspect} by hand, " +
                            "then re-arm.", outcome.diag)
                        return
                    }
                    q.diagLabels = outcome.diag
                    AutoRun.save(this, q)
                    handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
                    return
                }

                // Header gate AFTER count+aspect taps (re-read this
                // tick): exactly 10 + Veo + x1 token = proven.
                if (headerCredits == AutoRun.CREDITS_PER_SHOT && veoPresent) {
                    q.settingsStep = AutoRun.SETTINGS_STEP_CLOSE_SHEET
                    q.lastAction = "Settings proof: Veo 3.1 - Lite, x1 by " +
                        "combined-label token, aspect ${q.aspect} cell " +
                        "tapped, header 10 AI credits after taps. " +
                        "Closing the sheet before filling."
                    AutoRun.save(this, q)
                    handler.postDelayed({ tick() }, 800L)
                    return
                }
                stopSheet(q, labels, "Stopped: settings header does not say 10 AI credits " +
                    "(header: ${headerCredits ?: "unreadable"}; Veo present: $veoPresent; " +
                    "x1 token proven), so shot ${shot.index} was not submitted. Check " +
                    "Veo 3.1 - Lite + x1 + aspect ${q.aspect} in Flow's settings " +
                    "sheet by hand, then re-arm.")
            }
            AutoRun.SETTINGS_STEP_CLOSE_SHEET -> {
                if (!sheetPresent) {
                    // Aspect must also be verified; if the model-list
                    // path closed the sheet first, re-verify from the
                    // composer instead of claiming full verification.
                    q.settingsVerified = q.settingsAspectVerified && q.settingsHeaderVerified
                    q.sheetCloseAttempts = 0; q.sheetCloseLastAt = 0L
                    trace(q, "video sheet closed shot ${shot.index}")
                    q.phase = AutoRun.PHASE_WAIT_FOR_PROMPT
                    q.phaseStartedAt = now
                    q.lastAction = if (q.settingsVerified) {
                        "Settings verified and sheet closed: Veo 3.1 - Lite, x1, " +
                            "aspect ${q.aspect}, 10 AI credits. Continuing with shot ${shot.index}."
                    } else {
                        "Settings sheet closed but aspect ${q.aspect} is not verified yet; " +
                            "re-checking settings before shot ${shot.index} is filled."
                    }
                    AutoRun.save(this, q)
                    handler.postDelayed({ tick() }, 800L)
                    return
                }
                if (settling) {
                    q.lastAction = "Closing the settings sheet; waiting to verify it is gone " +
                        "before filling or submitting."
                    AutoRun.save(this, q)
                    return
                }
                // Close ladder (Back -> composer-row -> swipe
                // down) with settle grace; composer X never tapped.
                q.settingsCloseTapped = true
                q.settingsBackTapped = true
                if (!closeSheetStep(q, shot, nodes, now, "video")) {
                    stopSheet(q, labels, "Stopped: the settings sheet is still open " +
                        "after Back, composer-row tap and swipe-down, so shot " +
                        "${shot.index} was not filled or submitted. Close it by " +
                        "hand (tap the Veo row), then re-arm.")
                }
            }
            else -> stopRun("Stopped: unknown settings step '${q.settingsStep}'. Auto-run disarmed.")
        }
    }

    /**
     * v0.6.4 geometric sheet segment tap. Segment labels are
     * custom-drawn (not in the accessibility tree — Sheroz's sheet
     * exposed only "nano banana 3 x1 | generating will use | 0 ai
     * credits | nano banana 3"), so derive the cell centre from the
     * exposed header + model-row anchors. Caller must persist its
     * one-tap flag BEFORE calling. Returns diagnostic text; tapped
     * false = geometry unsafe or gesture refused, caller stops
     * visibly with labels+bounds, never guesses outside the sheet.
     */
    private data class SheetTapOutcome(val tapped: Boolean, val diag: String)

    private fun tapSheetCellGeometric(
        nodes: List<AccessibilityNodeInfo>, cells: Int, index: Int, row: Int
    ): SheetTapOutcome {
        // Header anchor: union of header-part nodes ("generating
        // will use" / "0" / "ai credits" may be split nodes).
        var header: Rect? = null
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            val l = AutoRun.normalizeLabel(nodeLabel(n))
            if ("generating will use" in l || "ai credits" in l) {
                val b = boundsOf(n)
                if (b.isEmpty) continue
                header = if (header == null) Rect(b) else Rect(header).apply { union(b) }
            }
        }
        val h = header ?: return measuredFallback(cells, index, row,
            "header anchor not found")
        // Model-row anchor: lowest model label BELOW the header
        // (the sheet's model row, not the composer combined label
        // above the sheet).
        var model: Rect? = null
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            val label = nodeLabel(n)
            if (!AutoRun.isImageModelLabel(label) &&
                !AutoRun.isVeoModelLabel(label) &&
                !AutoRun.isOmniModelLabel(label)) continue
            val b = boundsOf(n)
            if (b.isEmpty || b.centerY() <= h.bottom) continue
            if (model == null || b.centerY() > model!!.centerY()) model = Rect(b)
        }
        val m = model ?: return measuredFallback(cells, index, row,
            "no model row below header ${h.centerY() * 100 / screenHeight()}%")
        val point = AutoRun.sheetSegmentPoint(
            screenWidth(), screenHeight(),
            h.top, h.bottom, m.top, m.bottom, cells, index, row)
            ?: return measuredFallback(cells, index, row,
                "anchors implausible header ${h.centerY() * 100 / screenHeight()}%" +
                    " model ${m.centerY() * 100 / screenHeight()}%")
        if (!tapPointInFlow(point.x, point.y)) {
            return SheetTapOutcome(false,
                "sheet segment gesture refused (${point.diag}).")
        }
        return SheetTapOutcome(true, point.diag)
    }

    /** v0.6.5: anchor geometry unavailable but header/token/model
     *  proof already passed by caller gates: tap the measured
     *  screen-fraction cell (Sheroz frames) instead of dead-stopping.
     *  Caller re-reads header+token after settle, so a wrong tap
     *  still cannot spend credits. */
    private fun measuredFallback(cells: Int, index: Int, row: Int,
                                 why: String): SheetTapOutcome {
        val point = AutoRun.sheetSegmentPointMeasured(
            screenWidth(), screenHeight(), cells, index, row)
            ?: return SheetTapOutcome(false, "sheet geometry unsafe: $why.")
        if (!tapPointInFlow(point.x, point.y)) {
            return SheetTapOutcome(false,
                "sheet segment gesture refused (${point.diag}; $why).")
        }
        return SheetTapOutcome(true, point.diag + " ($why)")
    }

    /**
     * v0.6.5 sheet-close ladder. Root cause of Sheroz's v0.6.4 stop:
     * image-sheet Back had NO settle grace (next tick, sheet labels
     * still present during close, stopped "still open after Back")
     * and Back alone may not collapse Flow's inline settings card.
     * Ladder, each persisted before acting + settle grace after:
     * 1 Back, 2 tap composer model row above sheet (toggle),
     * 3 swipe down on sheet. Composer X is never tapped. Returns
     * true when a close attempt was made or grace is running;
     * false when all methods exhausted (caller stops exactly).
     */
    private fun closeSheetStep(q: AutoRun.Queue, shot: AutoRun.AutoShot,
                               nodes: List<AccessibilityNodeInfo>,
                               now: Long, context: String): Boolean {
        if (q.sheetCloseAttempts > 0 &&
            now - q.sheetCloseLastAt < AutoRun.SETTINGS_SETTLE_MS) {
            q.lastAction = "Closing $context settings sheet (attempt " +
                "${q.sheetCloseAttempts}/${AutoRun.SHEET_CLOSE_METHODS.size}); " +
                "waiting to verify it is gone before filling."
            AutoRun.save(this, q)
            return true
        }
        val method = AutoRun.nextSheetCloseMethod(q.sheetCloseAttempts)
            ?: return false
        q.sheetCloseAttempts += 1
        q.sheetCloseLastAt = now
        trace(q, "close $context sheet via $method " +
            "(attempt ${q.sheetCloseAttempts}) shot ${shot.index}")
        q.lastAction = "Settings proof ok; closing $context sheet via " +
            "$method (attempt ${q.sheetCloseAttempts}/" +
            "${AutoRun.SHEET_CLOSE_METHODS.size}), then verifying gone."
        if (!AutoRun.save(this, q)) return false
        val acted = when (method) {
            "back" -> backInFlow()
            "composer-row" -> tapComposerModelRow(nodes)
            else -> swipeDownSheet(nodes)
        }
        if (!acted) {
            trace(q, "close method $method did not land")
            AutoRun.save(this, q)
        }
        handler.postDelayed({ tick() }, AutoRun.SETTINGS_SETTLE_MS)
        return true
    }

    /** Tap composer model/settings row ABOVE the sheet header
     *  (toggle that opened it). Measured row centre 60.6%H. */
    private fun tapComposerModelRow(nodes: List<AccessibilityNodeInfo>): Boolean {
        var headerTop = Int.MAX_VALUE
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            val l = AutoRun.normalizeLabel(nodeLabel(n))
            if ("generating will use" in l || "ai credits" in l) {
                headerTop = minOf(headerTop, boundsOf(n).top)
            }
        }
        val anchor = exactLabelCandidates(nodes, maxWidthFrac = 95,
            maxHeightFrac = 25) {
            AutoRun.isImageModelLabel(it) || AutoRun.isVeoModelLabel(it) ||
                AutoRun.isOmniModelLabel(it)
        }.filter { boundsOf(it).centerY() < headerTop }
            .minByOrNull { boundsOf(it).centerY() }
        if (anchor != null) return tapNode(anchor, allowGesture = true)
        // Measured fallback: composer row centre 60.6%H, model text
        // around 45%W (left of aspect icon/x1/arrow, right of +).
        return tapPointInFlow(screenWidth() * 45 / 100,
            screenHeight() * 606 / 1000)
    }

    /** Swipe down starting on the sheet header area. */
    private fun swipeDownSheet(nodes: List<AccessibilityNodeInfo>): Boolean {
        if (rootInActiveWindow?.packageName?.toString() != AutoRun.FLOW_PACKAGE) {
            return false
        }
        var headerCenterY = screenHeight() * 698 / 1000
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            val l = AutoRun.normalizeLabel(nodeLabel(n))
            if ("generating will use" in l) {
                headerCenterY = boundsOf(n).centerY(); break
            }
        }
        return try {
            val x = screenWidth() / 2f
            val path = Path().apply {
                moveTo(x, headerCenterY.toFloat())
                lineTo(x, screenHeight() * 95 / 100f)
            }
            dispatchGesture(GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 300L))
                .build(), null, null)
        } catch (e: Exception) { false }
    }

    /** Single gesture tap at a point, Flow foreground only. */
    private fun tapPointInFlow(x: Int, y: Int): Boolean {
        if (rootInActiveWindow?.packageName?.toString() != AutoRun.FLOW_PACKAGE) {
            return false
        }
        if (x <= 0 || y <= 0 || x >= screenWidth() || y >= screenHeight()) return false
        return try {
            val path = Path().apply {
                moveTo(x.toFloat(), y.toFloat())
                lineTo(x + 1f, y + 1f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Desired segment (aspect / x1) inside the settings sheet.
     * Selected state may not be exposed, and the same label can
     * appear twice (sheet segment + composer row, e.g. x1), so
     * uniqueness must not dead-stop the run: tapping the desired
     * segment once is safe and idempotent. Candidates are bounded
     * to the sheet region (below the composer header, above the
     * composer bottom row); the topmost sheet segment wins.
     */
    private fun sheetSegmentCandidate(
        nodes: List<AccessibilityNodeInfo>, label: String
    ): AccessibilityNodeInfo? {
        val h = screenHeight()
        val candidates = exactLabelCandidates(nodes) {
            AutoRun.normalizeLabel(it) == label
        }.filter {
            val b = boundsOf(it)
            b.centerY() > h * 30 / 100 && b.centerY() < h * 90 / 100 &&
                b.width() < screenWidth() * 60 / 100
        }
        return candidates.minWithOrNull(
            compareBy<AccessibilityNodeInfo> { boundsOf(it).centerY() }
                .thenBy { boundsOf(it).height() })
    }

    /**
     * Composer model/settings row anchor: the clickable row holding the
     * model label (Veo/Omni/Nano Banana) and/or xN. Prefer a unique
     * model-label candidate; else a unique anchor overall. Null = stop.
     */
    private fun findSettingsAnchor(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val modelCandidates = exactLabelCandidates(nodes, maxWidthFrac = 95, maxHeightFrac = 25) {
            AutoRun.isVeoModelLabel(it) || AutoRun.isOmniModelLabel(it) ||
                AutoRun.isImageModelLabel(it)
        }
        if (modelCandidates.size == 1) return modelCandidates.first()
        if (modelCandidates.size > 1) return null
        val countCandidates = exactLabelCandidates(nodes, maxWidthFrac = 95, maxHeightFrac = 25) { AutoRun.isOutputCountLabel(it) }
        return if (countCandidates.size == 1) countCandidates.first() else null
    }

    /**
     * Veo row in the model list. The bottom bar also says
     * "Veo 3.1 - Lite" (with X at right), so rows must be wide or
     * carry the "10 credits" text and sit above the bottom bar.
     * Omni's row is never a candidate.
     */
    private fun findVeoModelRow(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val w = screenWidth()
        val h = screenHeight()
        val byBounds = linkedMapOf<String, AccessibilityNodeInfo>()
        for (n in nodes) {
            if (!n.isVisibleToUser || !n.isEnabled || n.isEditable || n.isPassword) continue
            val label = nodeLabel(n)
            if (!AutoRun.isVeoModelLabel(label)) continue
            if (AutoRun.isOmniModelLabel(label)) continue
            val clickNode = when {
                n.isClickable -> n
                n.parent?.isClickable == true && n.parent?.isEnabled == true -> n.parent
                else -> null
            } ?: continue
            val b = boundsOf(clickNode)
            if (b.isEmpty) continue
            val rowLike = b.width() > w * 35 / 100 ||
                "10 credits" in AutoRun.normalizeLabel(label)
            val aboveBottomBar = b.centerY() < h * 85 / 100
            if (!rowLike || !aboveBottomBar) continue
            val key = "${b.left},${b.top},${b.right},${b.bottom}"
            if (!byBounds.containsKey(key)) byBounds[key] = clickNode
        }
        return if (byBounds.size == 1) byBounds.values.first() else null
    }

    // Sheet close is Back-only (v0.6.3): the only visible X is the
    // composer top-left X, which closes the composer, not the sheet.
    // Never tap it; never geometric-arrow while a sheet is open.

    private fun findSubmit(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        if (if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) shot.imageTapped else shot.tapped) {
            // Persisted guard: this stage was already submitted once. Never again.
            q.phase = AutoRun.PHASE_WAIT_RESULT
            q.phaseStartedAt = now
            q.lastAction = "Shot ${shot.index} was already submitted once; waiting for its result instead of tapping again."
            AutoRun.save(this, q)
            return
        }
        // Sheet guard (also enforced in tick): never submit through it.
        if (AutoRun.isSettingsSheetPresent(labels, activePrompt(shot))) {
            if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
                imageSettingsSheet(q, shot, nodes, labels, now)
            } else {
                enterSettingsVerification(q, shot, now, sheetAlreadyOpen = true)
            }
            return
        }
        // Never submit while a generation is still running.
        if (AutoRun.isGenerating(labels, activePrompt(shot))) {
            q.lastAction = "Flow is still generating, so shot ${shot.index} will not be submitted yet."
            AutoRun.save(this, q)
            if (now - q.phaseStartedAt > AutoRun.RESULT_WAIT_TIMEOUT_MS) {
                stopRun("Stopped: Flow still shows Generating after 5 minutes; shot ${shot.index} was " +
                    "not submitted. Check Flow by hand, then re-arm if it is safe.")
            }
            return
        }
        // Geometric fallback guards, re-checked on this exact screen:
        // fill still verified in the composer, Video mode still verified.
        val composer = composerNode(nodes, shot)
        val fillOk = if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            shot.imageFillVerified && shot.imageSettingsVerified
        } else {
            shot.fillVerified
        }
        if (!fillOk || composer == null) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: the filled prompt for shot ${shot.index} could no longer be verified in the " +
                "composer, so auto mode will not submit. Check Flow by hand; no credits spent by auto mode.")
            return
        }
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            if (!shot.imageModeVerified || imageModeState(nodes, labels) != ImageModeState.CONFIRMED) {
                q.diagLabels = diagnosticLabels(nodes)
                AutoRun.save(this, q)
                stopRun("Stopped: Image mode could no longer be verified for shot ${shot.index}, so " +
                    "auto mode will not submit the first-frame image. Tap the image icon in Flow " +
                    "yourself so the model shows Nano Banana 3, then re-arm.")
                return
            }
        } else if (!shot.videoModeVerified || videoModeState(nodes, labels) != VideoModeState.CONFIRMED) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: Video mode could no longer be verified for shot ${shot.index}, so auto mode " +
                "will not submit (credits must never be spent in Image mode). Tap the video icon in Flow " +
                "yourself so the model shows Veo 3.1 - Lite, then re-arm.")
            return
        }

        // Settings can go stale between fill and submit (user tap,
        // Flow reset): re-check wrong model/count on THIS screen.
        // Token-based recheck on THIS screen, both stages (red team:
        // combined "Veo · x4" summary evaded exact-label checks, and
        // the image branch had no recheck at all).
        val omniNow = labels.any { AutoRun.isOmniModelLabel(it) }
        val badCountNow = AutoRun.combinedCountTokens(labels).any { it in 2..4 }
        val aspectNow = AutoRun.aspectTokens(labels)
        if (aspectNow.isNotEmpty() && q.aspect !in aspectNow) {
            stopRun("Stopped: aspect on screen (${aspectNow.joinToString()}) no longer " +
                "matches plan aspect ${q.aspect} for shot ${shot.index}, so auto mode " +
                "will not submit. Check Flow settings by hand, then re-arm.")
            return
        }
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            if (omniNow || badCountNow ||
                shot.imageHeaderCredits !in 0..AutoRun.MAX_IMAGE_CREDITS_PER_SHOT ||
                (shot.imageHeaderCredits > 0 && !q.imageCreditsConfirmed) ||
                q.imageCreditsSpent + shot.imageHeaderCredits >
                    AutoRun.MAX_IMAGE_CREDITS_PER_RUN) {
                stopRun("Stopped: image settings for shot ${shot.index} are no longer " +
                    "verified within caps on this screen (Omni: $omniNow, multi-output: " +
                    "$badCountNow, header: ${shot.imageHeaderCredits}), so auto mode will " +
                    "not submit. Check Flow by hand, then re-arm.")
                return
            }
        }
        if (shot.stage != AutoRun.STAGE_IMAGE_PENDING) {
            if (omniNow || badCountNow || !q.settingsVerified ||
                AutoRun.combinedCountProof(labels) != 1 ||
                labels.none { AutoRun.isVeoModelLabel(it) }) {
                q.diagLabels = diagnosticLabels(nodes)
                AutoRun.save(this, q)
                stopRun("Stopped: settings for shot ${shot.index} are no longer " +
                    "verified Veo 3.1 - Lite + x1 on this screen (Omni visible: " +
                    "$omniNow, multi-output visible: $badCountNow), so auto mode " +
                    "will not submit. Check Flow's settings sheet by hand, then re-arm.")
                return
            }
        }
        // Region-scope exact submit to the composer band (red team: a
        // project/banner named "Generate"/"Send" qualified anywhere).
        val composerBounds = boundsOf(composer)
        val exact = exactLabelCandidates(nodes) { AutoRun.isSubmitLabel(it) }
            .filter { n ->
                val b = boundsOf(n)
                b.centerX() > screenWidth() * 50 / 100 &&
                    b.centerY() > composerBounds.centerY() &&
                    b.centerY() <= composerBounds.bottom + screenHeight() * 25 / 100
            }
        if (exact.size > 1) {
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Stopped: ${exact.size} buttons match the submit labels for shot ${shot.index}, " +
                "so auto mode will not guess. Tap the right one by hand; send Spark a screenshot.")
            return
        }
        if (exact.size == 1) {
            submitOnce(q, shot, exact.first(), "exact submit label", labels)
            return
        }

        // No labelled submit: Sheroz's Flow app uses an icon-only arrow,
        // grey/disabled when empty, white/enabled once text is typed.
        // Geometric fallback only under every guard checked above, and
        // only an ENABLED arrow is ever tapped.
        val geometric = geometricSubmitCandidates(nodes, composer, requireEnabled = true)
        if (geometric.size == 1) {
            submitOnce(q, shot, geometric.first(),
                "geometric arrow (unique enabled icon-only composer bottom-right button)", labels)
            return
        }
        val disabledGeometric = geometricSubmitCandidates(nodes, composer, requireEnabled = false)
        q.diagLabels = diagnosticLabels(nodes)
        q.lastAction = "Prompt is in for shot ${shot.index}, but the submit arrow is not uniquely " +
            "identifiable yet (${geometric.size} enabled geometric candidate(s), " +
            "${disabledGeometric.size} disabled; need exactly 1 enabled)."
        AutoRun.save(this, q)
        if (now - q.phaseStartedAt > AutoRun.SUBMIT_SETTLE_MS) {
            if (geometric.isEmpty() && disabledGeometric.isNotEmpty()) {
                stopRun("Stopped: the prompt for shot ${shot.index} is filled and verified, but the " +
                    "submit arrow is still disabled (grey), so auto mode will not tap it. Check Flow " +
                    "by hand — the prompt may not have registered — then re-arm. No credits spent.")
            } else {
                stopRun("Stopped: submit button not uniquely found for shot ${shot.index} " +
                    "(${geometric.size} enabled geometric candidate(s), no exact Submit/Send/Generate label). " +
                    "Auto mode will not guess. The prompt is filled; tap the arrow by hand if Video mode " +
                    "and the prompt look right. Buttons seen (with bounds) are listed in FlowMobile.")
            }
        }
    }

    private fun submitOnce(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        candidate: AccessibilityNodeInfo, method: String, labels: List<String>
    ) {
        // Failed-card baseline at submit if project screen was never seen.
        if (shot.failedBaselineCount < 0) {
            shot.failedBaselineCount = AutoRun.failedRefundedCount(labels, activePrompt(shot))
        }
        // Credit guard: persist tapped + method BEFORE the tap. If the app
        // or phone dies mid-tap, this stage can never be submitted twice.
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            shot.imageTapped = true
        } else {
            shot.tapped = true
        }
        shot.submitMethod = method
        q.phase = AutoRun.PHASE_WAIT_RESULT
        q.phaseStartedAt = System.currentTimeMillis()
        q.lastAction = if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            "Submitting shot ${shot.index}'s first-frame image once via $method " +
                "(Image mode + settings header verified: Nano Banana, x1, aspect " +
                "${q.aspect}, ${shot.imageHeaderCredits} AI credits)."
        } else {
            "Submitting shot ${shot.index} once via $method " +
                "(Flow settings header verified: Veo 3.1 - Lite, x1, aspect ${q.aspect}, " +
                "${AutoRun.CREDITS_PER_SHOT} AI credits)."
        }
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING && shot.imageHeaderCredits > 0) {
            q.imageCreditsSpent += shot.imageHeaderCredits
        }
        val saved = AutoRun.save(this, q)
        // Persisted-flag proof: if the tapped flag is not on disk, a
        // crash could re-submit and double-spend. Abort before tap.
        val persisted = AutoRun.load(this).currentShot
        val flagOnDisk = if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            persisted?.imageTapped == true
        } else {
            persisted?.tapped == true
        }
        if (!saved || !flagOnDisk) {
            stopRun("Stopped: the submit guard for shot ${shot.index} could not be " +
                "saved on this phone, so auto mode will not tap submit (a crash " +
                "could otherwise double-spend). Free some storage, check Flow, re-arm.")
            return
        }
        AutoRun.recordSubmitted(this, shot.index,
            if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) AutoRun.STAGE_IMAGE_PENDING
            else AutoRun.STAGE_VIDEO_PENDING,
            activePrompt(shot))
        // STOP race: if the user disarmed while this tick was working,
        // the save guard kept disk disarmed; do not tap now.
        val diskNow = AutoRun.load(this)
        if (!diskNow.armed || diskNow.armedAt != q.armedAt) {
            stopRun("Stopped by you before the submit tap for shot ${shot.index}; " +
                "nothing was submitted.")
            return
        }
        if (!tapNode(candidate, allowGesture = false)) {
            stopRun("Stopped: the submit tap for shot ${shot.index} ($method) did not land. " +
                "Auto mode will not retry it (credit guard). Check Flow by hand before doing anything else.")
        }
    }

    private fun waitResult(
        q: AutoRun.Queue, shot: AutoRun.AutoShot,
        nodes: List<AccessibilityNodeInfo>, labels: List<String>, now: Long
    ) {
        val elapsed = now - q.phaseStartedAt
        // Failed/refunded card NEW since submit (baseline compared, so a
        // pre-existing failed card is ignored): mark failed, disarm,
        // never auto-retry, never tap the card's undo/return icon.
        val failedNow = AutoRun.failedRefundedCount(labels, activePrompt(shot))
        val failedBaseline = if (shot.failedBaselineCount < 0) 0 else shot.failedBaselineCount
        if (failedNow > failedBaseline) {
            shot.stage = AutoRun.STAGE_FAILED
            AutoRun.save(this, q)
            AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_FAILED)
            stopRun("Flow failed this generation and refunded credits. Auto-run stopped — " +
                "check Flow, then re-arm if you want to retry. Shot ${shot.index} is marked " +
                "failed; auto mode will not retry it or tap the failed card's undo icon.")
            return
        }
        // Screenshot cue: "Generating..." and/or a percent below 100.
        val generating = AutoRun.isGenerating(labels, activePrompt(shot))
        if (generating && (!shot.sawGenerating || shot.generatingGoneAt != 0L)) {
            shot.sawGenerating = true
            shot.generatingGoneAt = 0L
            AutoRun.save(this, q)
        }
        val resultCue = AutoRun.containsAnyPhrase(labels, AutoRun.RESULT_PHRASES, activePrompt(shot))
        val downloads = exactLabelCandidates(nodes) { AutoRun.isDownloadLabel(it) }
        // A Download button alone proves nothing (it could belong to a
        // previous clip): only trust it after we actually saw this shot
        // generating, or a result cue appeared.
        val completionProven = shot.sawGenerating || resultCue

        // Sustained-gone: generating must stay gone 10s (not a flicker
        // or scroll-off) before any completion branch fires.
        if (shot.sawGenerating && !generating && shot.generatingGoneAt == 0L) {
            shot.generatingGoneAt = now
            AutoRun.save(this, q)
        }
        val sustainedGone = !generating && (resultCue ||
            (shot.generatingGoneAt != 0L && now - shot.generatingGoneAt >= 10_000L))
        if (elapsed >= AutoRun.RESULT_MIN_WAIT_MS && sustainedGone && completionProven &&
            shot.stage == AutoRun.STAGE_IMAGE_PENDING
        ) {
            completeStage(q, shot, "Shot ${shot.index}'s first-frame image finished generating.")
            return
        }
        if (elapsed >= AutoRun.RESULT_MIN_WAIT_MS && sustainedGone && completionProven &&
            downloads.size == 1 && !shot.downloadTapped
        ) {
            val candidate = downloads.first()
            shot.downloadTapped = true
            if (!AutoRun.save(this, q)) {
                stopRun("Shot ${shot.index} looks generated, but the download tap " +
                    "guard could not be saved, so auto mode will not tap Download. " +
                    "Download by hand in Flow.")
                return
            }
            if (tapNode(candidate)) {
                AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_DOWNLOADED)
                completeStage(q, shot, "Shot ${shot.index} generated and Download tapped once. Check your gallery/downloads.")
            } else {
                AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_GENERATED)
                stopRun("Shot ${shot.index} looks generated, but the Download tap did not land. " +
                    "Download it by hand in Flow. Auto-run disarmed; submit was tapped only once.")
            }
            return
        }
        if (elapsed >= AutoRun.RESULT_MIN_WAIT_MS && sustainedGone && completionProven && downloads.size > 1) {
            AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_GENERATED)
            q.diagLabels = diagnosticLabels(nodes)
            AutoRun.save(this, q)
            stopRun("Shot ${shot.index} looks generated, but ${downloads.size} Download/Save buttons are visible, " +
                "so auto mode will not guess. Download by hand in Flow. Auto-run disarmed.")
            return
        }
        // Video-evidence cycle: after submit the app returns to the
        // project screen with a "Generating... N%" card. That card
        // disappearing (sustained 10s, not a UI flicker) is completion,
        // even with no Download label on the project screen.
        val onProjectOrComposer = labels.any {
            AutoRun.isCreateNavLabel(it) || AutoRun.isProjectFilterTabLabel(it) ||
                AutoRun.COMPOSER_HINT in AutoRun.normalizeLabel(it)
        } || downloads.isNotEmpty() || resultCue
        if (shot.sawGenerating && !generating && elapsed >= AutoRun.RESULT_MIN_WAIT_MS &&
            onProjectOrComposer) {
            if (shot.generatingGoneAt == 0L) {
                shot.generatingGoneAt = now
                AutoRun.save(this, q)
            } else if (now - shot.generatingGoneAt >= 10_000L && downloads.isEmpty()) {
                AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_GENERATED)
                completeStage(q, shot, "Shot ${shot.index} finished generating (Generating/% card gone on " +
                    "the project screen). Download it by hand in Flow later; auto mode taps Create " +
                    "again for the next shot.")
                return
            }
        }
        if (!generating && elapsed > 90_000L && shot.sawGenerating &&
            (resultCue || downloads.isNotEmpty())) {
            AutoRun.markProjectShot(this, shot.index, ShotPlan.STATUS_GENERATED)
            completeStage(q, shot, "Shot ${shot.index} submitted and no longer shows Generating. " +
                "Download was not auto-tapped (no unambiguous completion + Download cue), " +
                "so download it by hand in Flow later.")
            return
        }
        q.lastAction = "Waiting for shot ${shot.index} to finish generating (${elapsed / 1000L}s). " +
            "Do not tap submit again."
        AutoRun.save(this, q)
        if (elapsed > AutoRun.RESULT_WAIT_TIMEOUT_MS) {
            // Do NOT mark generated: outcome is unknown, not proven.
            stopRun("Stopped: shot ${shot.index} did not show a finished result within 5 minutes. " +
                "Submit was tapped once and will not be retried. Check Flow by hand and download manually if it finished.")
        }
    }

    /**
     * Stage completion: image -> image_done + animate step (same shot,
     * no pacing, generating/baseline flags reset for the video stage);
     * video -> video_done + advance to next shot.
     */
    private fun completeStage(q: AutoRun.Queue, shot: AutoRun.AutoShot, message: String) {
        if (shot.stage == AutoRun.STAGE_IMAGE_PENDING) {
            shot.stage = AutoRun.STAGE_IMAGE_DONE
            shot.sawGenerating = false
            shot.generatingGoneAt = 0L
            shot.failedBaselineCount = -1
            q.phase = AutoRun.PHASE_ANIMATE
            q.phaseStartedAt = System.currentTimeMillis()
            q.lastAction = "$message First-frame image done for shot ${shot.index} " +
                "(stage image_done). Now looking for the exact animate option."
            AutoRun.save(this, q)
            handler.postDelayed({ tick() }, 1_500L)
            return
        }
        shot.stage = AutoRun.STAGE_VIDEO_DONE
        AutoRun.save(this, q)
        advance(q, shot, message)
    }

    private fun advance(q: AutoRun.Queue, finished: AutoRun.AutoShot, message: String) {
        if (q.pos >= q.shots.lastIndex) {
            finishRun(q, "$message Auto-run complete: ${q.shots.size} shot(s), " +
                "up to ${q.totalCredits} credits. Import the clips in FlowMobile.")
            return
        }
        q.settingsVerifyCount = 0
        q.settingsVerified = false
        val pacing = AutoRun.PACING_MIN_MS + Random.nextLong(AutoRun.PACING_MAX_MS - AutoRun.PACING_MIN_MS + 1L)
        q.pos += 1
        q.phase = AutoRun.PHASE_PACING
        q.phaseStartedAt = System.currentTimeMillis()
        q.nextShotAt = System.currentTimeMillis() + pacing
        q.lastAction = "$message Next is shot ${q.currentShot?.index} after a ${pacing / 1000L}s pacing pause. " +
            "Stay in Flow; auto mode will open the composer (Create) if needed, then verify Video mode."
        AutoRun.save(this, q)
        toast("FlowMobile: shot ${finished.index} done. Next shot after pacing pause.")
    }

    private fun finishRun(q: AutoRun.Queue, message: String) {
        q.armed = false
        q.phase = AutoRun.PHASE_DONE
        q.lastAction = message
        q.stopReason = ""
        AutoRun.save(this, q)
        toast("FlowMobile auto-run finished.")
        notifyUser("FlowMobile auto-run finished", message)
    }

    /** v0.6.5 step trace: last 5 timestamped steps in Live Status. */
    private fun trace(q: AutoRun.Queue, step: String) {
        val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        q.stepTrace = AutoRun.appendStepTrace(q.stepTrace, clock, step)
    }

    private fun stopRun(reason: String) {
        // Record exact reason in trace, toast shows it (v0.6.5:
        // generic "open for the reason" hid the real stop).
        try {
            val q = AutoRun.load(this)
            trace(q, "STOP: " + AutoRun.shortStopReason(reason))
            AutoRun.save(this, q)
        } catch (ignored: Exception) { }
        AutoRun.disarm(this, reason, reason)
        toast(AutoRun.shortStopReason(reason))
        notifyUser("FlowMobile auto-run stopped", reason)
    }

    /** Sheet stop: Live Status records exact reason + sheet labels. */
    private fun stopSheet(q: AutoRun.Queue, labels: List<String>,
                          reason: String, extraDiag: String = "") {
        q.diagLabels = AutoRun.sheetDiagnostics(labels) +
            if (extraDiag.isNotBlank()) " $extraDiag" else ""
        AutoRun.save(this, q)
        stopRun(reason + " " + q.diagLabels)
    }

    // --- node helpers ---

    private var collectTruncated = false
    private fun collect(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        collectTruncated = false
        collectDepth(node, out, 0)
    }

    private fun collectDepth(
        node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, depth: Int
    ) {
        if (depth > 60 || out.size > 4000) { collectTruncated = true; return }
        out.add(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectDepth(child, out, depth + 1)
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleAll(nodes: List<AccessibilityNodeInfo>) {
        // recycle() is deprecated on newer Android but harmless; node
        // objects from traversal should still be released on older ones.
        for (n in nodes.asReversed()) {
            try {
                n.recycle()
            } catch (e: Exception) {
                // Already recycled/invalid: nothing to do.
            }
        }
    }

    private fun nodeLabel(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) return text
        return node.contentDescription?.toString()?.trim().orEmpty()
    }

    private fun visibleNonEditableLabels(nodes: List<AccessibilityNodeInfo>): List<String> =
        // Text + contentDescription + hint as separate labels (red
        // team: text "Continue" + CD "Sign in" hid the denylist).
        nodes.filter { it.isVisibleToUser }
            .flatMap { n ->
                listOfNotNull(
                    n.text?.toString()?.takeIf { it.isNotBlank() && !n.isEditable },
                    n.contentDescription?.toString()?.takeIf { it.isNotBlank() },
                    n.hintText?.toString()?.takeIf { it.isNotBlank() }
                )
            }


    /**
     * The Flow app's window root, even when the keyboard (a different
     * package) is the active window on top of it. With the keyboard open
     * the composer moves up above it; ACTION_SET_TEXT may not open the
     * keyboard at all, so both layouts must work. Requires
     * flagRetrieveInteractiveWindows in the service config. Returns null
     * when no Flow window exists (user left Flow / sign-in elsewhere).
     */
    private fun flowRoot(): AccessibilityNodeInfo? {
        // Window discipline (red team): act only when Flow is the
        // active window, or the keyboard (IME) is active over Flow.
        // Notification shade / permission dialog / another app in
        // split-screen = tap nothing (previously ACTION_CLICK fired
        // on covered Flow nodes behind them).
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() == AutoRun.FLOW_PACKAGE) {
            return active
        }
        return try {
            val activeWindow = windows.firstOrNull { it.isActive }
            if (activeWindow?.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                return null
            }
            windows.firstNotNullOfOrNull { window ->
                val root = window.root
                if (root != null && root.packageName?.toString() == AutoRun.FLOW_PACKAGE) root else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun otherFlowWindowLabels(mainRoot: AccessibilityNodeInfo): List<String> {
        val out = mutableListOf<String>()
        try {
            for (window in windows) {
                val root = window.root ?: continue
                if (root.packageName?.toString() != AutoRun.FLOW_PACKAGE) continue
                if (boundsOf(root) == boundsOf(mainRoot) && root.windowId == mainRoot.windowId) continue
                val nodes = mutableListOf<AccessibilityNodeInfo>()
                try {
                    collect(root, nodes)
                    out.addAll(visibleNonEditableLabels(nodes))
                } finally { recycleAll(nodes) }
            }
        } catch (e: Exception) { /* main-window scan already done */ }
        return out
    }

    private fun flowForegroundOrKeyboard(): Boolean {
        val active = rootInActiveWindow
        if (active?.packageName?.toString() == AutoRun.FLOW_PACKAGE) return true
        return try {
            windows.firstOrNull { it.isActive }?.type ==
                AccessibilityWindowInfo.TYPE_INPUT_METHOD
        } catch (e: Exception) { false }
    }

    private fun boundsOf(node: AccessibilityNodeInfo): Rect {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        return bounds
    }

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels.coerceAtLeast(1)
    private fun screenHeight(): Int = resources.displayMetrics.heightPixels.coerceAtLeast(1)

    /** Coarse bounds as screen percents, e.g. "[82%,84%,12%x6%]" — calibration only. */
    private fun coarseBounds(node: AccessibilityNodeInfo): String {
        val b = boundsOf(node)
        val w = screenWidth()
        val h = screenHeight()
        return "[${b.centerX() * 100 / w}%,${b.centerY() * 100 / h}%," +
            "${b.width() * 100 / w}%x${b.height() * 100 / h}%]"
    }

    /**
     * Visible clickable labels + contentDescriptions + coarse bounds for
     * calibration, local only. Icon-only buttons are recorded as
     * "(icon-only)" with bounds — that is how the submit arrow and the
     * video tab can be identified from evidence. Filtered: no editable
     * text, no e-mail-like labels, nothing long enough to be
     * prompt/account content.
     */
    private fun diagnosticLabels(nodes: List<AccessibilityNodeInfo>): String {
        val seen = linkedSetOf<String>()
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable || n.isPassword) continue
            if (!n.isClickable && n.parent?.isClickable != true) continue
            val label = nodeLabel(n)
            if (label.length > 40 || "@" in label) continue
            val shown = if (label.isBlank()) "(icon-only)" else label
            seen.add("$shown ${coarseBounds(n)}")
            if (seen.size >= 20) break
        }
        return seen.joinToString(" | ").take(700)
    }

    private fun pickPromptBox(editables: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        if (editables.size == 1) return editables.first()
        fun score(n: AccessibilityNodeInfo): Int {
            val hint = (n.hintText?.toString() ?: "").lowercase()
            val label = nodeLabel(n).lowercase()
            val id = (n.viewIdResourceName ?: "").lowercase()
            var s = 0
            if (AutoRun.COMPOSER_HINT in hint || AutoRun.COMPOSER_HINT in label) s += 10
            for (word in listOf("describe", "prompt", "create", "idea", "story", "video")) {
                if (word in hint || word in label || word in id) s += 2
            }
            val bounds = Rect()
            n.getBoundsInScreen(bounds)
            if (bounds.width() > 600) s += 1
            return s
        }
        val scored = editables.map { it to score(it) }.sortedByDescending { it.second }
        val best = scored.first()
        val second = scored.getOrNull(1)
        return if (best.second > 0 && (second == null || best.second > second.second)) best.first else null
    }

    private fun fillPrompt(target: AccessibilityNodeInfo, prompt: String): Boolean {
        if (target.isPassword) return false
        try {
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, prompt
                )
            }
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) &&
                verifyPromptLanded(prompt)
            ) {
                return true
            }
        } catch (e: Exception) {
            // Fall through to clipboard paste fallback below.
        }
        // Fallback only: clipboard paste into the same verified editable,
        // non-password node. The prompt stays on the clipboard afterwards;
        // README tells the user this.
        return try {
            if (target.isPassword || !target.isEditable) return false
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("flowmobile prompt", prompt))
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            // Clear first (red team: SET_TEXT landed but verify failed,
            // paste appended -> doubled prompt submitted).
            val clearArgs = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, clearArgs)
            val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            val landed = pasted && verifyPromptLanded(prompt)
            // Do not leave the prompt on the clipboard for other apps.
            try { cm.setPrimaryClip(ClipData.newPlainText("", "")) } catch (e: Exception) { }
            landed
        } catch (e: Exception) {
            false
        }
    }

    private fun verifyPromptLanded(prompt: String): Boolean {
        val root = flowRoot() ?: return false
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        return try {
            if (root.packageName?.toString() != AutoRun.FLOW_PACKAGE) return false
            collect(root, nodes)
            // Full-prompt check, not just the prefix: if Flow truncates
            // a long prompt, dialogue/continuity at the end would be
            // lost silently. Suffix + length must also be present.
            val want = prompt.trim().replace(Regex("\\s+"), " ")
            nodes.any {
                val text = (it.text?.toString() ?: "").trim()
                    .replace(Regex("\\s+"), " ")
                it.isVisibleToUser && it.isEditable && !it.isPassword && text == want
            }
        } catch (e: Exception) {
            false
        } finally {
            recycleAll(nodes)
        }
    }

    private fun isSelectedDeep(node: AccessibilityNodeInfo): Boolean =
        node.isSelected || node.isChecked ||
            node.parent?.isSelected == true || node.parent?.isChecked == true

    /**
     * Video-mode verdict from COMPOSER cues only (this is called only
     * when the composer prompt box is present). Recording-calibrated:
     * Image selected = icon+text "Image", model "Nano Banana 3";
     * Video selected = icon+text "Video", model "Veo 3.1 - Lite".
     * CONFIRMED needs a selected exact "Video" tab and/or a Veo 3.1
     * model label (Omni alone never confirms). Image cues win. The project filter
     * tabs All/Images/Videos are a trap: exact-match means "Videos"
     * never counts as the "Video" tab, and they are never tapped. A
     * bare duration label ("8s") no longer confirms anything.
     */
    private fun videoModeState(
        nodes: List<AccessibilityNodeInfo>, labels: List<String>
    ): VideoModeState {
        val imageModel = labels.any { AutoRun.isImageModelLabel(it) }
        // Omni alone never confirms a submittable state (24 credits);
        // selected Video tab + Omni still confirms MODE, and settings
        // verification then switches the model to Veo before submit.
        val videoModel = labels.any { AutoRun.isVeoModelLabel(it) }
        var imageSelected = false
        var videoSelected = false
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            if (AutoRun.isImageTabLabel(nodeLabel(n)) && isSelectedDeep(n)) imageSelected = true
            if (AutoRun.isVideoTabLabel(nodeLabel(n)) && isSelectedDeep(n)) videoSelected = true
        }
        if (imageModel || imageSelected) return VideoModeState.IMAGE
        if (videoModel || videoSelected) return VideoModeState.CONFIRMED
        return VideoModeState.UNKNOWN
    }

    /**
     * The Video tab, called only when Video mode is NOT confirmed, so
     * a selected "Video" tab is never tapped again. When Image is
     * selected the video tab is an icon-only video-camera (middle of
     * the pill); exact "Video" label first (variant layouts), else the
     * clickable icon-only node immediately right of the Image pill on
     * the same row ([Image][video icon][sparkle] — nearest right
     * neighbour is the video icon, sparkle is farther). The project
     * "Videos" filter tab never matches exact "video". Only when the
     * Image pill is present for geometry. Null = do not guess.
     */
    private fun findVideoTab(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val exact = exactLabelCandidates(nodes) { AutoRun.isVideoTabLabel(it) }
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return null

        val imagePill = nodes.firstOrNull {
            it.isVisibleToUser && !it.isEditable && AutoRun.isImageTabLabel(nodeLabel(it))
        } ?: return null
        val pillBounds = boundsOf(imagePill.parent?.takeIf { it.isClickable } ?: imagePill)
        if (pillBounds.isEmpty) return null

        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || !n.isEnabled || !n.isClickable) return@filter false
            if (n.isEditable || n.isPassword) return@filter false
            // Icon-only: no text, and no contentDescription other than
            // an exact Video label (already handled above).
            if (!n.text.isNullOrBlank()) return@filter false
            if (!n.contentDescription.isNullOrBlank()) return@filter false
            val b = boundsOf(n)
            if (b.isEmpty) return@filter false
            val sameRow = b.centerY() >= pillBounds.top - pillBounds.height() / 4 &&
                b.centerY() <= pillBounds.bottom + pillBounds.height() / 4
            val immediatelyRight = b.left >= pillBounds.right - 8 &&
                b.left - pillBounds.right <= pillBounds.width()
            val pillSized = b.width() <= pillBounds.width() &&
                b.height() <= pillBounds.height() * 2
            sameRow && immediatelyRight && pillSized
        }.sortedBy { boundsOf(it).left }
        // Nearest right neighbour only; sparkle etc. sit farther right.
        return candidates.firstOrNull()
    }

    /** Composer editable node with our prompt still filled in it, or null. */
    private fun composerNode(
        nodes: List<AccessibilityNodeInfo>, shot: AutoRun.AutoShot
    ): AccessibilityNodeInfo? {
        val want = activePrompt(shot).trim().replace(Regex("\\s+"), " ")
        if (want.isBlank()) return null
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || !n.isEditable || n.isPassword) return@firstOrNull false
            val text = (n.text?.toString() ?: "").trim().replace(Regex("\\s+"), " ")
            text == want
        }
    }

    private fun composerFillPresent(
        nodes: List<AccessibilityNodeInfo>, shot: AutoRun.AutoShot
    ): Boolean = composerNode(nodes, shot) != null

    /**
     * Geometric submit-arrow candidates (Sheroz's screenshots/video:
     * circular icon-only arrow at the composer's bottom-right, right of
     * the model / "x1" row; grey/disabled when the prompt is empty,
     * white/enabled once text is typed). Geometry is COMPOSER-RELATIVE,
     * not a fixed screen Y: with the keyboard open the composer moves up
     * and the arrow sits at x ~87%, y ~55-60% of screen height; without
     * keyboard, y ~88%. ACTION_SET_TEXT may not open the keyboard, so
     * both layouts must pass. Every guard matters; see AUDIT.md:
     *  - enabled state must match [requireEnabled]: only an enabled
     *    submit is ever tapped; disabled lookalikes are collected
     *    separately so a still-disabled arrow stops the run visibly
     *  - clickable, visible, icon-only (no text, no contentDescription —
     *    a described button would match the exact allowlist or be
     *    something else entirely, e.g. More options)
     *  - roughly square, button-sized relative to the screen
     *  - centre x > 75% width (excludes "+" bottom-left, model selector
     *    centre, aspect icon x ~69%, mode-pill icons, X close, undo)
     *  - below the prompt text and within the composer band: centre Y
     *    below the prompt node's centre and no more than 25% of screen
     *    height below the prompt node's bottom (excludes project-screen
     *    upload/search/Create, which also fail the composer, fill,
     *    video-mode, and anchor guards before geometry is even tried)
     *  - same row as, and right of, a model/"x1" anchor label (the
     *    anchor row moves with the composer, keyboard or not)
     * Caller requires exactly one enabled candidate; 0 or >1 = stop.
     */
    private fun geometricSubmitCandidates(
        nodes: List<AccessibilityNodeInfo>,
        composer: AccessibilityNodeInfo,
        requireEnabled: Boolean = true
    ): List<AccessibilityNodeInfo> {
        // Sheet-open guard: arrow search never runs through sheet nodes.
        val sheetOpen = nodes.any { n ->
            n.isVisibleToUser && !n.isEditable &&
                AutoRun.SETTINGS_SHEET_PHRASE in AutoRun.normalizeLabel(nodeLabel(n))
        }
        if (sheetOpen) return emptyList()
        val w = screenWidth()
        val h = screenHeight()
        val promptBounds = boundsOf(composer)
        if (promptBounds.isEmpty) return emptyList()
        val anchors = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val label = AutoRun.normalizeLabel(nodeLabel(n))
            Regex("""^x\d+$""").matches(label) ||
                AutoRun.isImageModelLabel(label) || AutoRun.isVideoModelLabel(label)
        }.map { boundsOf(it) }.filter { !it.isEmpty }
        if (anchors.isEmpty()) return emptyList()

        val byBounds = linkedMapOf<String, AccessibilityNodeInfo>()
        for (n in nodes) {
            if (!n.isVisibleToUser || !n.isClickable) continue
            if (n.isEnabled != requireEnabled) continue
            if (n.isEditable || n.isPassword) continue
            if (!n.text.isNullOrBlank() || !n.contentDescription.isNullOrBlank()) continue
            val b = boundsOf(n)
            if (b.isEmpty) continue
            val roughlySquare = b.width() * 10 >= b.height() * 7 &&
                b.height() * 10 >= b.width() * 7
            val buttonSized = b.width() >= w * 4 / 100 && b.width() <= w * 25 / 100 &&
                b.height() >= h * 2 / 100 && b.height() <= h * 15 / 100
            val composerBottomRight = b.centerX() > w * 75 / 100 &&
                b.centerY() > promptBounds.centerY() &&
                b.centerY() <= promptBounds.bottom + h * 25 / 100
            val rightOfAnchorRow = anchors.any { a ->
                b.left > a.right &&
                    kotlin.math.abs(b.centerY() - a.centerY()) <= maxOf(b.height(), a.height())
            }
            if (!roughlySquare || !buttonSized || !composerBottomRight || !rightOfAnchorRow) continue
            val key = "${b.left},${b.top},${b.right},${b.bottom}"
            if (!byBounds.containsKey(key)) byBounds[key] = n
        }
        return byBounds.values.toList()
    }

    /**
     * Clickable, enabled, visible nodes whose whole label exactly matches
     * the allowlist. A labelled child of a clickable parent counts as that
     * parent button. Results are de-duplicated by screen bounds.
     */
    private fun exactLabelCandidates(
        nodes: List<AccessibilityNodeInfo>,
        maxWidthFrac: Int = 70,
        maxHeightFrac: Int = 20,
        matches: (String) -> Boolean
    ): List<AccessibilityNodeInfo> {
        // Size caps (red team: label child of a screen-sized clickable
        // parent qualified as a "button" for every exact label).
        val byBounds = linkedMapOf<String, AccessibilityNodeInfo>()
        val stacked = mutableSetOf<String>()
        for (n in nodes) {
            if (!n.isVisibleToUser || !n.isEnabled || n.isEditable || n.isPassword) continue
            if (!matches(nodeLabel(n))) continue
            val clickNode = when {
                n.isClickable -> n
                n.parent?.isClickable == true && n.parent?.isEnabled == true -> n.parent
                else -> null
            } ?: continue
            val bounds = Rect()
            clickNode.getBoundsInScreen(bounds)
            if (bounds.isEmpty) continue
            if (bounds.width() > screenWidth() * maxWidthFrac / 100 ||
                bounds.height() > screenHeight() * maxHeightFrac / 100) continue
            val key = "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
            val existing = byBounds[key]
            if (existing != null && existing !== clickNode) stacked.add(key)
            else if (existing == null) byBounds[key] = clickNode
        }
        // Same-bounds stacked buttons are ambiguous, never dedup-guess.
        stacked.forEach { byBounds.remove(it) }
        return byBounds.values.toList()
    }

    private fun tapNode(node: AccessibilityNodeInfo, allowGesture: Boolean = true): Boolean {
        if (!flowForegroundOrKeyboard()) return false
        try {
            if (node.isClickable && node.isEnabled &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return true
            }
        } catch (e: Exception) {
            // Fall through to gesture at the node's bounds.
        }
        // No gesture fallback for credit/settings taps (red team:
        // ACTION_CLICK false-but-delivered + gesture = double tap).
        if (!allowGesture) return false
        if (rootInActiveWindow?.packageName?.toString() != AutoRun.FLOW_PACKAGE) {
            return false
        }
        return try {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.isEmpty) return false
            val path = Path().apply {
                moveTo(bounds.exactCenterX(), bounds.exactCenterY())
                lineTo(bounds.exactCenterX() + 1f, bounds.exactCenterY() + 1f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            false
        }
    }

    // --- user-visible stop/finish signals ---

    /** Back acts on the active window: only press it inside Flow. */
    private fun backInFlow(): Boolean {
        if (rootInActiveWindow?.packageName?.toString() != AutoRun.FLOW_PACKAGE) {
            return false
        }
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun toast(message: String) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            // Status in MainActivity is the durable record.
        }
    }

    private fun notifyUser(title: String, body: String) {
        // Best-effort: FlowMobile does not request POST_NOTIFICATIONS, so on
        // Android 13+ this may not display. The durable record is the auto
        // status line in MainActivity; the toast fires immediately.
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "flowmobile_auto"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "FlowMobile auto-run", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                this, 7, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = Notification.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle(title)
                .setContentText(body.take(180))
                .setStyle(Notification.BigTextStyle().bigText(body.take(500)))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .build()
            manager.notify(41, notification)
        } catch (e: Exception) {
            // Notification is best-effort only; status + toast already fired.
        }
    }
}
