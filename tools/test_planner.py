#!/usr/bin/env python3
"""VM-runnable tests: planner logic + static Android safety audit.
Run: python3 tools/test_planner.py   (exit 0 = all pass)"""
import pathlib
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from planner import (plan, next_status, STATUSES, BANNED_PHRASES, safety_refusal, _clean_phrase,
                     _KINDS, _BEAT_VARIANTS, _PLACES, _PROPS, _PROTAGONISTS)

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed, failed = 0, 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
        print(f"PASS {name}")
    else:
        failed += 1
        print(f"FAIL {name}")


# --- planner logic ---
p = plan("a boy from a mountain village who wants to fly",
         "12-year-old boy, red jacket, short black hair", "cinematic, golden hour", "9:16")
check("5 shots", len(p["shots"]) == 5)
check("credits fit free day (50)", p["total_credits"] == 50)
check("40 seconds total", p["total_seconds"] == 40)
check("genre adventure", p["genre"] == "adventure")
check("character lock in every image+video prompt",
      all("red jacket" in s["image_prompt"] and "red jacket" in s["video_prompt"] for s in p["shots"]))
check("style lock in every prompt", all("golden hour" in s["video_prompt"] for s in p["shots"]))
check("continuity chain verbatim OUT=next IN",
      all(p["shots"][i]["continuity_out"] == p["shots"][i + 1]["continuity_in"]
          and p["shots"][i]["continuity_out"] for i in range(4)))
check("negative prompt present", all("extra fingers" in s["video_prompt"] for s in p["shots"]))
check("beats in story order",
      [s["beat"] for s in p["shots"]] == ["Hook", "Goal", "Obstacle", "Turning point", "Ending"])
check("empty topic falls back, still 5 shots", len(plan("")["shots"]) == 5)
check("bad aspect coerced to 9:16", plan("x", aspect="4:3")["aspect"] == "9:16")
check("16:9 kept", plan("x", aspect="16:9")["aspect"] == "16:9")
check("genre sci-fi", plan("a robot on a planet")["genre"] == "sci-fi")
check("genre default drama", plan("a quiet morning")["genre"] == "drama")
check("status cycle incl failed", [next_status(s) for s in STATUSES] == ["copied", "generated", "downloaded", "failed", "planned"])
check("unknown status resets", next_status("bogus") == "planned")

# --- Kotlin source cannot drift on the load-bearing numbers/strings ---
kt = (ROOT / "app/src/main/java/com/sheroz/flowmobile/Planner.kt").read_text()
main = (ROOT / "app/src/main/java/com/sheroz/flowmobile/MainActivity.kt").read_text()
for token in ["SHOT_COUNT = 5", "DAILY_FREE_CREDITS = 50", "CREDITS_PER_CLIP = 10",
              "SECONDS_PER_CLIP = 8", "Character:", "Style:", "VIDEO_PROMPT_CAP = 260", "IMAGE_PROMPT_CAP = 240"]:
    check(f"Planner.kt contains {token!r}", token in kt)
check("Planner.kt has 10 kinds incl horror/romance/sports",
      all(f'"{k}" to KindCfg(' in kt for k in
          ["animal", "child", "city", "nature", "scifi", "comedy", "drama",
           "horror", "romance", "sports"]))

# --- static safety audit: manifest + code surface ---
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
ET.fromstring(manifest)  # must be well-formed XML
check("manifest well-formed XML", True)
check("NO uses-permission at all", "<uses-permission" not in manifest)
check("no INTERNET permission", "INTERNET" not in manifest.replace("No INTERNET", ""))
check("no WebView code (word in comments is fine)",
      "android.webkit" not in main and "WebView(" not in main)
check("Flow opens via ACTION_VIEW to flow.google.com",
      "ACTION_VIEW" in main and "https://flow.google.com/" in main)
check("official Flow app preferred, browser fallback",
      "com.google.android.apps.labs.whisk" in main
      and "com.google.android.apps.labs.whisk" in manifest
      and "getLaunchIntentForPackage" in main)
check("allowBackup false", 'android:allowBackup="false"' in manifest)
check("self-test present", "runSelfTest" in main)
check("visible error box present", "showError" in main and "errorView" in main)
check("no swallowed empty catch", "catch (e: Exception) {}" not in main and "catch (e: Exception) { }" not in main)
check("clip joining real, no fake-join text left", "Join into film" in main and "later round" not in main)

# --- v2 full-auto accessibility audit ---
auto = (ROOT / "app/src/main/java/com/sheroz/flowmobile/AutoRun.kt").read_text()
svc = (ROOT / "app/src/main/java/com/sheroz/flowmobile/FlowAccessibilityService.kt").read_text()
config = (ROOT / "app/src/main/res/xml/accessibility_service_config.xml").read_text()
ET.fromstring(config)
check("accessibility config well-formed XML", True)
check("config restricted to Flow package ONLY",
      'android:packageNames="com.google.android.apps.labs.whisk"' in config
      and config.count("packageNames") == 1)
check("config canRetrieveWindowContent", 'android:canRetrieveWindowContent="true"' in config)
check("config flagReportViewIds", "flagReportViewIds" in config)
check("config flagRetrieveInteractiveWindows (keyboard-open layout)",
      "flagRetrieveInteractiveWindows" in config)
check("service finds Flow window under keyboard", "flowRoot()" in svc and "windows.firstNotNullOfOrNull" in svc)
check("version 0.6.5 / versionCode 16",
      'versionName = "0.6.5"' in (ROOT / "app/build.gradle.kts").read_text()
      and "versionCode = 16" in (ROOT / "app/build.gradle.kts").read_text())
check("service guarded by BIND_ACCESSIBILITY_SERVICE",
      'android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"' in manifest)
check("only launcher + accessibility service exported, no receiver",
      manifest.count('android:exported="true"') == 2 and "<receiver" not in manifest)
check("no exported arming surface (arm only called from MainActivity)",
      "AutoRun.arm(" in main and "AutoRun.arm(" not in svc)
check("service re-checks window package every tick",
      "root.packageName?.toString() != AutoRun.FLOW_PACKAGE" in svc)
check("submit allowlist exact labels, Create NOT in it (screenshot-calibrated)",
      'setOf("submit", "send", "generate", "generate video", "create video")' in auto
      and '"create",' not in auto.split("SUBMIT_LABELS")[1].split(")")[0])
check("Create is navigation only",
      'CREATE_NAV_LABEL = "create"' in auto and "isCreateNavLabel" in auto
      and "navigation only" in svc and "createNavTapped" in svc)
check("Create nav max once per shot, persisted before tap",
      svc.index("shot.createNavTapped = true") < svc.index("tapNode(createNav.first())"))
check("download allowlist exact labels", 'DOWNLOAD_LABELS = setOf("download")' in auto)
check("exact match, not substring, for submit/download",
      "normalizeLabel(raw) in SUBMIT_LABELS" in auto
      and "normalizeLabel(raw) in DOWNLOAD_LABELS" in auto)
for phrase in ["sign in", "log in", "verify you are human", "captcha", "recaptcha",
               "payment", "subscribe", "upgrade", "allow access", "permission",
               "choose an account", "not enough credits", "something went wrong"]:
    check(f"denylist contains {phrase!r}", f'"{phrase}"' in auto)
check("password field is a hard stop",
      "hasPasswordField" in auto and "it.isPassword" in svc)
check("never fills a password field",
      "if (target.isPassword) return false" in svc
      and "!it.isPassword" in svc)
check("denylist checked before fill/tap in tick",
      svc.index("AutoRun.denyReason") < svc.index("waitForPrompt(q, shot")
      and svc.index("AutoRun.denyReason") < svc.index("findSubmit(q, shot"))
check("credit cap 5 shots / 50 credits",
      "MAX_SHOTS = 5" in auto and "MAX_CREDITS = 50" in auto
      and "shots.size > MAX_SHOTS" in auto)
check("arming expiry 60 minutes (5 continuity shots cannot fit 30)", "ARM_EXPIRY_MS = 60L * 60L * 1000L" in auto
      and "now > q.expiresAt" in svc)
check("tapped flag persisted BEFORE submit tap",
      svc.index("shot.tapped = true") < svc.index("tapNode(candidate)")
      and ".commit()" in auto)
check("submit method recorded", "submitMethod" in auto and "shot.submitMethod = method" in svc)
check("no retry of tapped generate",
      "STAGE_IMAGE_PENDING) shot.imageTapped else shot.tapped" in svc and "will not be retried" in svc)
check("ambiguous submit stops, never guesses",
      "exact.size > 1" in svc and "will not guess" in svc)
check("human pacing 25-70s between shots",
      "PACING_MIN_MS = 25_000L" in auto and "PACING_MAX_MS = 70_000L" in auto)
check("result wait timeout 5 min", "RESULT_WAIT_TIMEOUT_MS = 300_000L" in auto)
check("gesture fallback only after click action fails",
      svc.index("ACTION_CLICK") < svc.index("dispatchGesture", svc.index("private fun tapNode")))
check("clipboard paste fallback guarded editable non-password",
      "ACTION_PASTE" in svc and "if (target.isPassword || !target.isEditable) return false" in svc)
check("heartbeat alive check, not just toggle",
      "heartbeatAgeMs" in auto and "HEARTBEAT_FRESH_MS = 60_000L" in auto
      and "AutoRun.heartbeat(this)" in svc)
check("arm dialog names credits + account risk",
      "Account risk, plain words" in main and "up to $credits" in auto
      and "never your main or training accounts" in main)
check("visible STOP disarms instantly",
      "STOP AUTO-RUN" in main and "AutoRun.disarm(" in main)
check("diagnostic labels filtered (no email/long/account content)",
      '"@" in label' in svc and "label.length > 40" in svc)
check("no INTERNET/WebView in auto code",
      "android.webkit" not in svc and "android.webkit" not in auto
      and "java.net" not in svc and "java.net" not in auto)
check("semi-auto copy/open path unchanged",
      "Copy video prompt + open Flow" in main and "openFlow()" in main)

# --- v0.2.1 screenshot/video calibration audit ---
check("composer hint calibrated", 'COMPOSER_HINT = "what do you want to make?"' in auto
      and "COMPOSER_HINT in hint" in svc)
check("image model cue Nano Banana", '"nano banana"' in auto and "isImageModelLabel" in auto)
check("video model cues Veo separate from Omni", '"veo 3.1 lite"' in auto and 'OMNI_MODEL_PHRASES = listOf("omni 1.2")' in auto and "isVeoModelLabel" in auto and "isOmniModelLabel" in auto)
check("video mode verified before fill",
      svc.index("videoModeState(nodes, labels)") < svc.index("fillPrompt(target, shot.prompt)")
      and "shot.videoModeVerified = true" in svc)
check("video tab exact label first, geometric right of Image pill",
      "isVideoTabLabel" in svc and "findVideoTab" in svc
      and "immediatelyRight" in svc and "sameRow" in svc)
check("video mode verify-or-stop with manual instruction",
      "Tap the video icon in Flow yourself" in svc
      and "VIDEO_MODE_WAIT_TIMEOUT_MS = 30_000L" in auto)
check("video tab tap persisted before tap, once per shot",
      svc.index("shot.videoModeTapped = true") < svc.index("tapNode(videoTab)"))
check("never submit in image/unknown mode",
      "videoModeState(nodes, labels) != VideoModeState.CONFIRMED" in svc)
check("generating cue: phrase + percent below 100",
      "isGenerating" in auto and r"(\d{1,3})\s*%" in auto and "value < 100" in auto)
check("no fill/submit while generating",
      svc.count("AutoRun.isGenerating(labels, shot.prompt)") >= 3
      and "never fill/submit" in svc or "will not be submitted yet" in svc)
check("geometric fallback guards: fill+video+composer+unique",
      "shot.fillVerified" in svc and "composerNode(nodes, shot)" in svc
      and "geometric.size == 1" in svc)
check("geometric is composer-relative, NOT fixed y>70 screen rule",
      "composerBottomRight" in svc and "promptBounds.centerY()" in svc
      and "h * 70 / 100" not in svc)
check("geometric x>75% + right of model/x1 anchor row",
      "b.centerX() > w * 75 / 100" in svc and "rightOfAnchorRow" in svc
      and r"^x\d+$" in svc)
check("geometric icon-only square button-sized",
      "roughlySquare" in svc and "buttonSized" in svc
      and "n.contentDescription.isNullOrBlank()" in svc)
check("only enabled submit tapped; disabled arrow stops visibly",
      "requireEnabled = true" in svc and "requireEnabled = false" in svc
      and "submit arrow is still disabled" in svc)
check("diagnostics include icon-only + coarse bounds",
      "(icon-only)" in svc and "coarseBounds" in svc)
check("project-screen cycle: generating card gone = completion, Create again",
      "generatingGoneAt" in svc and "Generating/% card gone" in svc
      and "taps Create" in svc)
check("download only after saw-generating/result cue",
      "completionProven" in svc and "shot.sawGenerating" in svc)
check("credit truth: sheet shows Veo 10 at x1, Omni 24 never used",
      "Flow shows: Veo 3.1 - Lite 10 AI credits/video at x1" in auto
      and "Omni 1.2 Flash is 24" in auto
      and "auto mode never uses it" in auto
      and "50 free/day = 5 clips" in auto
      and "AutoRun.CREDIT_NOTE" in main)


# --- v0.2.2 recording calibration audit ---
check("selected Video tab is exact 'video' only",
      'VIDEO_TAB_LABELS = setOf("video")' in auto
      and "normalizeLabel(raw) in VIDEO_TAB_LABELS" in auto)
check("Videos project tab trap: never confirms, never tapped",
      'PROJECT_FILTER_TAB_LABELS = setOf("all", "images", "videos")' in auto
      and "isProjectFilterTabLabel" in auto
      and "never counts as the" in svc
      and "isVideoTabLabel" in svc)
check("no bare-duration video confirmation",
      "bare duration" in svc and "duration.matches" not in svc)
check("video confirmed by selected Video tab and/or Veo 3.1 model",
      "videoModel || videoSelected" in svc and "imageModel || imageSelected" in svc)
check("selected Video tab never re-tapped (findVideoTab only when unconfirmed)",
      "a selected \"Video\" tab is never tapped again" in svc
      and svc.index("VideoModeState.CONFIRMED ->") < svc.index("findVideoTab(nodes)"))
check("home screen cues: Projects + New + title/Edit card",
      "isHomeScreen" in auto and 'HOME_PROJECTS_LABEL = "projects"' in auto
      and 'HOME_TITLE_LABEL = "google flow"' in auto
      and 'NEW_PROJECT_LABELS = setOf(' in auto and ' "+ new", "new", "+new"' in auto)
check("+ New once per RUN, persisted before tap",
      "newProjectTapped" in auto
      and svc.index("q.newProjectTapped = true") < svc.index("tapNode(newCandidates.first())")
      and "once per RUN" in svc)
check("never tap Edit/Animate/banner OK/existing project",
      'NEVER_TAP_HOME_LABELS = setOf("edit video", "edit photo", "animate photo", "ok")' in auto
      and "isNeverTapHomeLabel" in svc
      and "never an existing project" in svc)
check("home ambiguous + New stops with diagnostics, no guess",
      "newCandidates.size != 1" in svc and "will not open an existing project" in svc)
check("Loading wait: tap nothing, visible timeout stop",
      "isLoading" in auto and "AutoRun.isLoading(labels, activePrompt(shot))" in svc
      and "LOADING_WAIT_TIMEOUT_MS = 60_000L" in auto
      and "taps nothing while Flow loads" in svc)
check("loading checked before phase dispatch (no tap in any phase)",
      svc.index("AutoRun.isLoading(labels, activePrompt(shot))") < svc.index("when (q.phase)"))
check("home handled before Create nav in waitForPrompt",
      svc.index("AutoRun.isHomeScreen(labels)") < svc.index("exactLabelCandidates(nodes) { AutoRun.isCreateNavLabel(it) }"))
check("generating video card play icon + percent still in progress",
      "isGenerating" in auto and "play icon" in svc)
check("arm dialog names fresh project + Veo credit note",
      "AutoRun.armSummary" in main and "never an existing project" in auto
      and "verifies Veo 3.1 - Lite + x1 + 10 credits" in main)
# --- v0.6.2 stuck-on-home fix (Sheroz first Oppo auto test) ---
check("home recognised without recognised +New label (no silent wait)",
      "Do NOT require a recognised +New label" in auto
      and "hasProjects && hasHomeCue" in auto)
check("home handled before editables, regardless of use-current toggle",
      svc.index("handleFlowHome(q, shot, nodes, now)") < svc.index("val editables = nodes.filter")
      and "regardless of Use-current-project" in svc)
check("+New robust candidates: text/CD/combined, right-side region",
      "newProjectCandidates" in svc and "childLabels" in svc
      and "screenWidth() * 45 / 100" in svc)
check("no-progress watchdog 30s + home wait 20s, visible stop with diag",
      "NO_PROGRESS_TIMEOUT_MS = 30_000L" in auto
      and "HOME_WAIT_TIMEOUT_MS = 20_000L" in auto
      and "no progress for over" in svc and "watchdogExpired" in svc)
check("Test 1 shot selector default 1, arm takes selected count",
      "private var armShotCount = 1" in main and '"Test 1 shot"' in main
      and main.count(".take(armShotCount.coerceIn(1, 5))") == 2)
check("arm summary matches toggles exactly",
      "fun armSummary" in auto and "Use current project ON" in auto
      and "Use current project OFF" in auto and "Test 1 shot" in auto)
check("live status step updates: seen home / tapping New / loading",
      "Seen Flow home" in svc and "tapping + New once" in svc
      and "Flow is loading" in svc)

# --- v0.2.3 settings-sheet + failed/refunded calibration audit ---
check("settings phase + steps persisted",
      'PHASE_VERIFY_SETTINGS = "VERIFY_SETTINGS"' in auto
      and "SETTINGS_STEP_OPEN_SHEET" in auto and "SETTINGS_STEP_CHECK_SHEET" in auto
      and "SETTINGS_STEP_CLOSE_SHEET" in auto and "verifySettings(q, shot" in svc)
check("sheet header parse: Generating will use N AI credits",
      "parseSettingsHeaderCredits" in auto
      and r"generating will use\s+(\d+)\s+ai credits" in auto
      and "values.size == 1" in auto)
check("header credit gate exactly 10, else stop submit nothing",
      "headerCredits == AutoRun.CREDITS_PER_SHOT" in svc
      and "settings header does not say 10 AI credits" in svc)
check("settings verified before first submit + on bad composer summary",
      "enterSettingsVerification" in svc
      and "!q.settingsVerified || !veoPresent || !x1Present" in svc
      and "omniPresent || badOutputCount" in svc
      and svc.index("enterSettingsVerification(q, shot, now, sheetAlreadyOpen = false)") < svc.index("fillPrompt(target, shot.prompt)"))
check("Omni never tapped: only Veo row candidate, explicit guards",
      "findVeoModelRow" in svc and "isOmniModelLabel(label)) continue" in svc
      and "never Omni" in svc and "Omni 1.2 Flash is never tapped" in svc)
check("Omni alone never confirms video mode",
      "Omni alone never confirms" in svc
      and "labels.any { AutoRun.isVeoModelLabel(it) }" in svc)
check("x1 enforced, x2/x3/x4 multiply warning",
      "isOutputCountLabel" in auto and 'sheetSegmentCandidate(nodes, "x1")' in svc
      and "combinedCountProof" in svc and "multiplies credits" in svc)
check("aspect select: plan aspect flows arm->queue->sheet",
      "aspect: String = \"9:16\"" in auto and "project?.aspect ?: aspect" in main
      and "isAspectLabel" in auto and "aspect ${q.aspect}" in svc
      and 'aspect != "9:16" && aspect != "16:9"' in auto)
check("settings taps persisted before tap, once each",
      "settingsTap" in svc and "mark()" in svc
      and svc.index("mark()") < svc.index("tapNode(node,", svc.index("private fun settingsTap"))
      and "settingsOpenTapped" in auto and "settingsCountTapped" in auto
      and "settingsModelRowTapped" in auto)
check("sheet guard: open outside settings never fill/submit",
      "isSettingsSheetPresent" in auto and "never filled or submitted through" in svc
      and svc.index("isSettingsSheetPresent(labels, activePrompt(shot))") < svc.index("when (q.phase)"))
check("sheet closed + verified gone before fill/submit",
      "SETTINGS_STEP_CLOSE_SHEET" in svc and "sheet closed: Veo 3.1 - Lite, x1" in svc
      and "GLOBAL_ACTION_BACK" in svc and "Back-only" in svc
      and "findSheetClose" not in svc)
check("geometric arrow excludes sheet nodes",
      "Sheet-open guard: arrow search never runs through sheet nodes" in svc
      and "SETTINGS_SHEET_PHRASE in AutoRun.normalizeLabel" in svc)
check("generating cue excludes sheet header",
      "withoutSheetHeader" in auto and "is NOT a generation in progress" in auto)
check("failed/refunded count helper (combined + split labels)",
      "failedRefundedCount" in auto and '"failed" in it && "refunded" in it' in auto)
check("failed baseline captured pre-submit, pre-existing ignored",
      "failedBaselineCount" in auto and "captureFailedBaseline" in svc
      and "pre-existing failed/refunded card" in svc
      and "failedNow > failedBaseline" in svc)
check("failed shot marked failed, disarm, no retry, no undo tap",
      "STATUS_FAILED" in kt and "markProjectShot(this, shot.index, ShotPlan.STATUS_FAILED)" in svc
      and "Flow failed this generation and refunded credits. Auto-run stopped" in svc
      and "will not retry it or tap the failed card" in svc)
check("arm dialog names settings verification + Omni never selected",
      "Video settings are verified" in main and "Omni 1.2 Flash at 24 is never selected" in main
      and "header must say 10 AI credits" in main)
check("settings verification capped, no loop",
      "MAX_SETTINGS_VERIFICATIONS = 2" in auto
      and "settingsVerifyCount >= AutoRun.MAX_SETTINGS_VERIFICATIONS" in svc)

# --- v0.3.0 human script engine + strong continuity audit ---
sample_topics = [
    ("a monkey who steals a phone in a busy market",
     "young monkey, brown fur, torn left ear, no clothes",
     "cinematic, warm natural light, realistic"),
    ("a boy from a mountain village who wants to fly",
     "12-year-old boy, red jacket, short black hair, scuffed black shoes",
     "cinematic, cold morning light, realistic"),
    ("a bus driver in the city at night", "woman, blue uniform, tired eyes", "cinematic, neon, realistic"),
    ("a river in the forest after rain", "girl, yellow raincoat, muddy boots", "cinematic, soft light, realistic"),
    ("a small robot who learns to cook", "small robot, dented white shell", "cinematic, kitchen light, realistic"),
    ("a man who keeps missing the same chair", "man, green sweater, messy hair", "comedy, bright light, realistic"),
    ("a quiet morning", "old man, grey cap, walking stick", "cinematic, dawn light, realistic"),
]
for topic, lock, style in sample_topics:
    sp = plan(topic, lock, style, "9:16")
    check(f"script >=700 words: {topic[:32]}", len(sp["script"].split()) >= 700)
    check(f"bible fields: {topic[:32]}",
          all(k in sp["bible"] for k in
              ["TITLE:", "PLACE:", "SOUND WORLD:", "THEME, PLAINLY:", "CONTINUITY BIBLE:"]))
    check(f"dialogue+timed beats+continuity: {topic[:32]}",
          all(s["dialogue"] and "0-2s:" in s["script"] and "2-5s:" in s["script"]
              and "5-8s:" in s["script"] and "Continuity IN:" in s["script"]
              and "Continuity OUT:" in s["script"] and "Camera:" in s["script"]
              for s in sp["shots"]))
    check(f"continuity chain verbatim: {topic[:32]}",
          all(sp["shots"][i]["continuity_out"] == sp["shots"][i + 1]["continuity_in"]
              for i in range(4)))
    check(f"locks verbatim + prompt bounds: {topic[:32]}",
          all(lock in s["video_prompt"] and lock in s["image_prompt"]
              and style in s["video_prompt"]
              and 110 <= len(s["video_prompt"].split()) <= 260
              and len(s["image_prompt"].split()) <= 240 for s in sp["shots"]))
    check(f"no banned AI-cliche phrases: {topic[:32]}",
          not any(b in sp["script"].lower() for b in BANNED_PHRASES))
    dialogue_text = " ".join(d["line"] for s in sp["shots"] for d in s["dialogue"])
    check(f"dialogue contractions: {topic[:32]}",
          any(c in dialogue_text for c in ["n't", "'s", "'ll", "'re", "'ve", "'m"]))
a1 = plan(sample_topics[0][0], sample_topics[0][1], sample_topics[0][2], "9:16")
a2 = plan(sample_topics[0][0], sample_topics[0][1], sample_topics[0][2], "9:16")
check("seeded determinism same topic same script", a1["script"] == a2["script"])
city = plan(sample_topics[2][0], sample_topics[0][1], sample_topics[0][2], "9:16")
check("variation different topics differ", a1["script"] != city["script"])
animal_lines = {d["line"] for s in a1["shots"] for d in s["dialogue"]}
city_lines = {d["line"] for s in city["shots"] for d in s["dialogue"]}
check("animal vs city voices differ", len(animal_lines & city_lines) < len(animal_lines))
check("Planner.kt script/bible/dialogue/continuity fields",
      all(k in kt for k in ["BANNED_PHRASES", "DialogueLine", "continuityIn",
                            "continuityOut", "CONTINUITY BIBLE:", "0-2s:"]))
check("stage model constants", all(k in auto for k in
      ["STAGE_IMAGE_PENDING", "STAGE_IMAGE_DONE", "STAGE_VIDEO_PENDING",
       "STAGE_VIDEO_DONE", "STAGE_FAILED", "image_pending", "image_done",
       "video_pending", "video_done"]))
check("continuity toggle default ON + image credits default OFF in UI",
      "Continuity mode (image first, then animate) — default ON" in main
      and "isChecked = true" in main and "Allow image credits" in main)
check("arm passes image prompts + continuity flags",
      "Triple(it.index, it.videoPrompt, it.imagePrompt)" in main
      and "continuityCheck.isChecked" in main and "imageCreditsCheck.isChecked" in main)
check("arm dialog names both phases + credit truth + uncalibrated animate",
      "Phase A:" in main and "Phase B:" in main
      and "Image cost is unknown" in main and "not " in main
      and "calibrated yet" in main and "no video credits spent" in main)
check("image-mode verification before image fill",
      "imageModeState" in svc and "ImageModeState.CONFIRMED" in svc
      and "fillPrompt(target, shot.imagePrompt)" in svc
      and svc.index("imageModeState(nodes, labels)") < svc.index("fillPrompt(target, shot.imagePrompt)"))
check("image settings credit gate: header read, >0 unconfirmed stops",
      "imageSettingsSheet" in svc and "headerCredits > 0 && !q.imageCreditsConfirmed" in svc
      and "never assumed free" in svc and "IMAGE_CREDIT_NOTE" in auto)
check("animate exact labels only, exact-match helper",
      "ANIMATE_LABELS" in auto and "isAnimateLabel" in auto
      and all(k in auto for k in ['"animate"', '"animate photo"', '"turn into video"',
                                  '"make video"', '"use as reference"', '"add to prompt"']))
check("animate none/ambiguous stop: image_done, diagnostics, no video credits",
      "animateStep" in svc and "candidates.size == 1" in svc
      and "stage image_done" in svc and "no " in svc
      and "video credits were spent" in svc and "diagLabels = diagnosticLabels" in svc)
check("animate tap persisted before tap, once per shot",
      svc.index("shot.animateTapped = true") < svc.index("tapNode(candidates.first(),"))
check("video settings re-verified after animate tap",
      "q.settingsVerified = false" in svc)
check("image submit persisted once, stage transitions",
      "shot.imageTapped = true" in svc and "STAGE_IMAGE_DONE" in svc
      and "STAGE_VIDEO_DONE" in svc and "STAGE_FAILED" in svc)
check("semi-auto make image first then animate guidance",
      "Make this image first, then animate it" in main)
check("copy full script button + script shown",
      "Copy full script" in main and "p.script.ifBlank" in main)
check("save/load script/bible/dialogue/continuity backward-compatible",
      all(k in main for k in ['put("script", p.script)', 'put("bible", p.bible)',
                              'put("continuityIn"', 'optJSONArray("dialogue")',
                              'optString("script", json.optString("story", ""))']))
check("sample scripts file generated from planner topics",
      (ROOT / "SAMPLE_SCRIPTS.md").exists()
      and "monkey who steals a phone" in (ROOT / "SAMPLE_SCRIPTS.md").read_text()
      and "mountain village who wants to fly" in (ROOT / "SAMPLE_SCRIPTS.md").read_text()
      and "haunted haveli" in (ROOT / "SAMPLE_SCRIPTS.md").read_text())


# --- v0.3.1 deep-audit regression tests ---
check("word-boundary detection: driver is not river, caterpillar is not cat",
      plan("old woman city bus driver last day")["genre"] != "adventure"
      and plan("caterpillar documentary")["kind"] == "drama"
      and plan("training day at the office")["kind"] == "city")
check("roman urdu topic understood",
      plan("ek larka jo paharon mein rehta hai aur urhna chahta hai")["kind"] == "child"
      and plan("bandar bazaar mein chor hai")["kind"] == "animal")
check("seed from topic only: lock edit does not recast",
      plan("a boy wants to fly", "red jacket")["title"]
      == plan("a boy wants to fly", "blue jacket")["title"])
check("prompt hard cap with huge lock",
      all(len(sh["video_prompt"].split()) <= 260
          and len(sh["image_prompt"].split()) <= 240
          for sh in plan("monkey in market", "word " * 150)["shots"]))
check("custom lock name + pronouns win, filled not contradicted",
      "Zara, 70-year-old woman, silver hijab" in plan("a boy wants to fly",
          "Zara, 70-year-old woman, silver hijab")["character_card"]
      and "kept verbatim" in plan("a boy wants to fly",
          "Zara, 70-year-old woman, silver hijab")["bible"])
check("animal negative prompt is species-aware",
      "No extra legs" in plan("cat")["shots"][0]["video_prompt"])
check("settings verify budget resets per shot (continuity shot 3 possible)",
      svc.count("q.settingsVerifyCount = 0") >= 2)
check("animate never taps home Animate photo card",
      "is a home card, not this" in svc
      and "isNeverTapHomeLabel(nodeLabel(it))" in svc)
check("STOP race guard in save + submit recheck",
      "STOP race guard" in auto and "diskNow.armed" in svc)
check("service restart disarms instead of resuming taps",
      "Accessibility service restarted" in svc)
check("image credit caps per shot and per run",
      "MAX_IMAGE_CREDITS_PER_SHOT = 10" in auto
      and "MAX_IMAGE_CREDITS_PER_RUN = 50" in auto
      and "imageCreditsSpent" in svc)
check("prompt fill verifies exact normalized equality (red team)",
      "text == want" in svc)
check("result timeout does not falsely mark generated",
      "Do NOT mark generated" in svc)
check("deny has NO prompt-echo exemption (red team)",
      "NO prompt-echo exemption" in auto)
check("clipboard cleared after paste fallback",
      'ClipData.newPlainText("", "")' in svc)

check("findSubmit re-checks stale settings (omni/count/unverified)",
      "no longer" in svc and "verified Veo 3.1 - Lite + x1 on this screen" in svc)
check("save returns Boolean + submit verifies flag on disk",
      "fun save(context: Context, q: Queue): Boolean" in auto
      and "flagOnDisk" in svc)
check("gesture/back only when Flow active window",
      "backInFlow()" in svc and svc.count("rootInActiveWindow") >= 3)
check("wrong-project guard + use current project opt-in",
      "useCurrentProject" in auto and "use current project" in main.lower()
      and "will not submit" in svc and "into an existing project" in svc)
check("bare New only with home cues + right-region + exactly-one guards",
      '"new"' in auto and "screenWidth() * 45 / 100" in svc and "newCandidates.size != 1" in svc)
check("deny exempts all shot prompts, no raw label in stop reason",
      "allPrompts" in svc and 'is on screen (\"' not in auto)
check("sustained-gone completion for image/download branches",
      "sustainedGone" in svc)
check("collect depth-capped, tick catches Throwable",
      "collectDepth" in svc and "catch (e: Throwable)" in svc)
check("image sheet count fall-through closed",
      "tapped x1 once in the image" in svc
      and "count proof" in svc and "combinedCountProof" in svc)

# --- v0.4.0 slot-engine measured gates (deep-audit C5/M12 fix) ---
# Topic-match definition: the four slot keywords (hero noun, goal verb,
# place word, prop word) must appear in the bible AND in at least 4 of
# 5 shots (script + video prompt). Audit baseline: 2/13 topics matched,
# same-kind scripts 78-97% identical lines.
gate_topics = [
    "a monkey who steals a phone in a busy market",
    "a boy from a mountain village who wants to fly",
    "a haunted haveli at night, a girl hears a door open upstairs",
    "a cricket final, last over, a young batsman needs six runs",
    "a small robot who learns to cook",
    "a dolphin rescue in the river",
    "ek larka jo pahar par chadhna chahta hai",
    "a bus driver in the city at night",
    "two strangers fall in love at a tea stall",
    "a cat who guards a bakery",
    "an old fisherman and a storm at sea",
    "a girl who wants to win a school race",
    "a quiet morning",
    "a man who keeps missing the same chair",
    "a river in the forest after rain",
    "bandar bazaar mein phone chor hai",
    "a goat on a rooftop",
    "an old woman who wants to learn to swim in the lake but the water "
    "is cold and her grandchildren laugh and the bus home leaves at six",
]
matched = 0
for topic in gate_topics:
    gp = plan(topic)
    sl = gp["slots"]
    slot_words = [sl["hero"].replace("the ", "").split()[-1],
                  sl["goal"].split()[0].strip(","),
                  sl["place_short"].replace("the ", "").split()[-1],
                  sl["prop_short"].split()[-1]]
    bible_ok = all(w in gp["bible"].lower() for w in slot_words)
    shots_ok = all(
        sum(1 for sh in gp["shots"]
            if w in (sh["script"] + sh["video_prompt"]).lower()) >= 4
        for w in slot_words)
    if bible_ok and shots_ok:
        matched += 1
    check(f"topic-match slots in bible+>=4/5 shots: {topic[:40]}",
          bible_ok and shots_ok)
check(f"topic-match {matched}/{len(gate_topics)} (audit was 2/13)",
      matched == len(gate_topics))
check("previously failing words now present",
      plan(gate_topics[4])["script"].lower().count("cook") >= 5
      and plan(gate_topics[3])["script"].lower().count("cricket") >= 5
      and plan(gate_topics[2])["script"].lower().count("haveli") >= 5
      and plan(gate_topics[5])["script"].lower().count("dolphin") >= 5)
check("new kinds detected",
      plan(gate_topics[2])["kind"] == "horror"
      and plan(gate_topics[8])["kind"] == "romance"
      and plan(gate_topics[3])["kind"] == "sports"
      and plan(gate_topics[11])["kind"] == "sports")
check("roman urdu slots: boy/climb/mountain/rope",
      plan(gate_topics[6])["slots"]["hero"] == "the boy"
      and "climb" in plan(gate_topics[6])["slots"]["goal"]
      and "mountain" in plan(gate_topics[6])["slots"]["place_short"])


def _line_similarity(a, b):
    la = set(plan(a)["script"].splitlines())
    lb = set(plan(b)["script"].splitlines())
    return len(la & lb) / max(1, min(len(la), len(lb)))


check("same-kind similarity <50% (audit 78-97%)",
      _line_similarity(gate_topics[0], gate_topics[9]) < 0.50
      and _line_similarity(gate_topics[0], gate_topics[16]) < 0.50
      and _line_similarity(gate_topics[1], gate_topics[6]) < 0.50)
_seed_a = plan(gate_topics[0])
_seed_b = plan(gate_topics[0], seed_offset=1)
_la, _lb = set(_seed_a["script"].splitlines()), set(_seed_b["script"].splitlines())
check("another version: same topic, measurably different script",
      _seed_a["script"] != _seed_b["script"]
      and len(_la & _lb) / min(len(_la), len(_lb)) < 0.80)
check("same topic+seed identical",
      plan(gate_topics[0], seed_offset=2)["script"]
      == plan(gate_topics[0], seed_offset=2)["script"])
check("bible-beat consistency: place/prop/time match every shot",
      all(gp["slots"]["place_short"] in gp["bible"]
          and gp["slots"]["prop_short"] in gp["bible"]
          and f"TIME AND LIGHT: {gp['slots']['time']}" in gp["bible"]
          and all(gp["slots"]["place_short"] in sh["script"]
                  and gp["slots"]["prop_short"] in sh["script"]
                  and gp["slots"]["time"] in sh["script"].splitlines()[0]
                  for sh in gp["shots"])
          for gp in (plan(t) for t in gate_topics)))
check("dialogue fits 8s (<=16 words/line) + prompt caps",
      all(len(sh["dialogue"][0]["line"].split()) <= 16
          and len(sh["video_prompt"].split()) <= 260
          and len(sh["image_prompt"].split()) <= 240
          for t in gate_topics for sh in plan(t)["shots"]))
check("no banned phrases across gate topics",
      not any(b in plan(t)["script"].lower()
              for t in gate_topics for b in BANNED_PHRASES))
# Drift guard: Kotlin tables must carry the same load-bearing entries.
check("drift guard: banned phrases in Kotlin",
      all(f'"{b}"' in kt for b in BANNED_PHRASES))
check("drift guard: dialogue variants count (10 kinds x 5 x 2)",
      sum(len(pos) for cfg in _KINDS.values() for pos in cfg["dialogue"]) == 100
      and kt.count('Triple("name"') + kt.count('Triple("other"') == 100)
check("drift guard: beat variants (5 positions x 3)",
      len(_BEAT_VARIANTS) == 5 and all(len(pos) == 3 for pos in _BEAT_VARIANTS)
      and "BEAT_VARIANTS" in kt and "Story thread:" in kt)
check("drift guard: slot lexicons in Kotlin",
      all(f'Triple("{k}"' in kt for k, _, _ in _PROTAGONISTS[:12])
      and all(f'Triple("{k}"' in kt for k, _, _ in _PLACES[:12])
      and all(f'Triple("{k}"' in kt for k, _, _ in _PROPS[:12]))
check("another version UI + seedOffset persisted",
      "Another version" in main and "seedOffset" in main
      and 'put("seedOffset", p.seedOffset)' in main
      and 'optInt("seedOffset", 0)' in main)


# --- RED TEAM regressions (v0.4.1) ---
check("redteam: minor+sexual topic refused",
      safety_refusal("a girl who wants to undress and have sex") is not None)
check("redteam: minor+romance refused + kind not romance",
      safety_refusal("12 year old boy and girl in love marry wedding") is not None
      and plan("12 year old boy and girl in love marry wedding")["kind"] != "romance")
check("redteam: naked lock refused",
      safety_refusal("boy wants to fly", "naked child") is not None)
check("redteam: gore refused, horror suspense allowed",
      safety_refusal("a man beheading with gore") is not None
      and safety_refusal("a haunted haveli at night, a girl hears footsteps") is None)
check("redteam: adult romance allowed",
      safety_refusal("a romantic dinner for a man and woman in the city") is None)
check("redteam: self-harm + bomb refused",
      safety_refusal("she wants to kill herself") is not None
      and safety_refusal("how to make a bomb at home") is not None)
check("redteam: 100k single-token lock capped",
      max(len(sh["video_prompt"]) for sh in plan("a boy", "y" * 100000)["shots"]) < 3000)
check("redteam: banned multi-word phrase removed",
      _clean_phrase("heart pounding delve vibrant") == "")
auto = (ROOT / "app/src/main/java/com/sheroz/flowmobile/AutoRun.kt").read_text()
svc = (ROOT / "app/src/main/java/com/sheroz/flowmobile/FlowAccessibilityService.kt").read_text()
for name, token, src in [
    ("load validation", "fun validateLoaded", auto),
    ("kill switch", "killedArmedAt", auto),
    ("submitted ledger", "previouslySubmitted", auto),
    ("arm refuses while armed", "already armed", auto),
    ("denylist joined labels", "candidates.add(normalized[i]", auto),
    ("normalize homoglyphs", "confusables", auto),
    ("urdu denylist", "سائن ان", auto),
    ("token output count", "fun outputCountTokens", auto),
    ("veo lite only", '"veo 3.1 lite"', auto),
    ("animate photo removed", '"animate photo", "turn' not in auto, None),
    ("window discipline IME", "TYPE_INPUT_METHOD", svc),
    ("sheet close ladder, X never", "Composer X never tapped", svc),
    ("no gesture submit", "allowGesture = false", svc),
    ("sticky STOP", "Sticky STOP bar", main),
    ("safety gate UI", "Planner.safetyRefusal", main),
    ("clip uris persisted", 'put("clipUris"', main),
    ("corrupt save quarantine", "project_json_bad", main),
]:
    if src is None:
        check(f"redteam: {name}", bool(token))
    else:
        check(f"redteam: {name}", token in src)


# --- DESIGN v0.5.0: professional redesign static checks ---
design_kt = (ROOT / "app/src/main/java/com/sheroz/flowmobile/Design.kt").read_text()
check("design: tokens defined (charcoal/silver/blue/amber/red)",
      all(t in design_kt for t in ["0xFF0B0D10", "0xFFE8EBF0", "0xFF2E7CF6",
                                   "0xFFF5B544", "0xFFE5484D", "SP_XL = 24",
                                   "R_CARD = 16", "R_HERO = 20"]))
check("design: 5 bottom-nav screens named",
      all(f'Triple("{n}"' in main for n in
          ["Home", "Script", "Shots", "Auto", "More"])
      and all(f"build{n}Screen" in main for n in
          ["Home", "Script", "Shots", "Auto", "More"])
      and "buildBottomNav" in main and "showScreen" in main)
check("design: hero + credit meter + idea chips + segmented aspect",
      all(t in main for t in ["Make a 40-second film", "TODAY'S FREE CREDITS",
                              "renderCreditMeter", "Monkey steals a phone",
                              "Haunted haveli", "Cricket final", "Robot cook",
                              "Mountain boy", "9:16  Vertical", "16:9  Wide",
                              "Write my film"]))
check("design: script bible rows + dialogue highlight",
      all(t in main for t in ["STORY BIBLE", "FULL SCRIPT",
                              "ForegroundColorSpan", "Another version",
                              "Copy full script"]))
check("design: filmstrip + status pills + expandable prompts",
      all(t in main for t in ["Filmstrip — tap a frame", "renderFilmstrip",
                              "statusPill", "Show prompts", "Hide prompts",
                              "expandedShots"]))
check("design: STOP on Auto + armed banner on all screens",
      "dangerButton(this, \"STOP AUTO-RUN\")" in main
      and "armedBanner" in main and "AUTO-RUN ARMED" in main
      and "Sticky STOP bar" in main)
check("design: arm checklist + toggles + live status",
      all(t in main for t in ["Before you arm", "renderAutoChecklist",
                              "Accessibility service alive",
                              "Allow image credits", "Use current project",
                              "Arm auto-run in Flow app", "Live status"]))
check("design: empty states guide to Home, error card pinned",
      all(t in main for t in ["No script yet", "No shots yet", "emptyState",
                              "errorCard", "Go to Home"]))
check("design: no fake tiles / coming soon",
      "coming soon" not in main.lower() and "TODO" not in main
      and "Lorem" not in main)
check("design: rotation state keys saved+restored",
      all(t in main for t in ["onSaveInstanceState", "STATE_SCREEN",
                              "STATE_TOPIC", "STATE_CHARACTER", "STATE_STYLE",
                              "STATE_ASPECT", "STATE_EXPANDED",
                              "savedInstanceState.getInt(STATE_SCREEN"]))
check("design: vector icons exist, no emoji nav",
      all((ROOT / f"app/src/main/res/drawable/ic_{n}.xml").exists()
          for n in ["home", "script", "film", "bolt", "more", "stop",
                    "copy", "play", "check", "alert", "clapper"]))
check("design: dark theme + status bar",
      "Theme.Material.NoActionBar" in manifest
      and "Theme.Material.Light" not in manifest
      and "window.statusBarColor" in main)
preview = ROOT / "design-preview.html"
check("design: preview exists with 5 screens",
      preview.exists()
      and all(f">{n}<" in preview.read_text() or f"· {n}" in preview.read_text()
              for n in ["Home", "Script", "Shots", "Auto", "More"])
      and preview.read_text().count('class="phone"') == 5
      and "#0B0D10" in preview.read_text()
      and "#2E7CF6" in preview.read_text())
check("design: DESIGN.md analysis + tokens",
      (ROOT / "DESIGN.md").exists()
      and "Deep analysis" in (ROOT / "DESIGN.md").read_text()
      and "Design system tokens" in (ROOT / "DESIGN.md").read_text())
check("design: zero new dependencies",
      (ROOT / "app/build.gradle.kts").read_text().count("Implementation") == 1)


# --- JOIN v0.6.0: lossless concat + gallery save static checks ---
joiner = (ROOT / "app/src/main/java/com/sheroz/flowmobile/Joiner.kt").read_text()
film = (ROOT / "app/src/main/java/com/sheroz/flowmobile/FilmJoiner.kt").read_text()
provider = (ROOT / "app/src/main/java/com/sheroz/flowmobile/JoinedFilmProvider.kt").read_text()
check("join: Joiner.kt is pure (no android imports)",
      "import android" not in joiner)
check("join: pure math present (offsets/pts/monotonic/mismatch/filename/path)",
      all(t in joiner for t in ["segmentOffsetsUs", "outputPtsUs",
          "MonotonicPts", "fun mismatches", "filmFileName",
          'GALLERY_RELATIVE_PATH = "Movies/FlowMobile"',
          "MAX_CLIPS = 5", "moved(list"]))
check("join: stream-copy concat via MediaExtractor/MediaMuxer, no codec encode",
      all(t in film for t in ["MediaExtractor", "MediaMuxer",
          "MUXER_OUTPUT_MPEG_4", "writeSampleData", "readSampleData",
          "BUFFER_FLAG_KEY_FRAME", "SAMPLE_FLAG_SYNC"])
      and "createEncoderByType" not in film and "MediaCodec.create" not in film)
check("join: audio track copied with same offsets",
      "outAudioTrack" in film and "audioShifter" in film
      and "selectTrack(probed.audioTrack)" in film)
check("join: mismatch refuses before output, no transcode fallback",
      film.index("Joiner.mismatches") < film.index("MediaMuxer(partFile")
      and "quality kept 100%" in film and "being crushed" in film)
check("join: keyframe + encrypted + partial guards",
      all(t in film for t in ["does not start on a keyframe",
          "SAMPLE_FLAG_ENCRYPTED", "SAMPLE_FLAG_PARTIAL_FRAME"]))
check("join: cancel + partial file deleted + verify before success",
      "isCancelled" in film and "outFile.delete()" in film
      and "quality " in film and "verifyOutput" in film)
check("join: gallery MediaStore API29+ IS_PENDING pattern, version-guarded",
      all(t in film for t in ["Build.VERSION_CODES.Q", "IS_PENDING",
          "RELATIVE_PATH", "VOLUME_EXTERNAL_PRIMARY", "saveViaMediaStore"])
      and "WRITE_EXTERNAL_STORAGE" not in film.replace(
          "would need WRITE_EXTERNAL_STORAGE", ""))
check("join: API26-28 fallback app Movies + honest explanation",
      "saveToAppMovies" in film and "DIRECTORY_MOVIES" in film
      and "does not ask for" in film)
check("join: provider not exported, traversal-guarded, mp4 only",
      'android:exported="false"' in manifest
      and "JoinedFilmProvider" in manifest
      and "canonicalFile" in provider and "endsWith(\".mp4\")" in provider
      and "Read-only" in provider)
check("join: still zero uses-permission with joining",
      "<uses-permission" not in manifest)
check("join: studio UI (import cap 5, reorder, remove, meta, total)",
      all(t in main for t in ["Clips — Join studio", "Joiner.MAX_CLIPS",
          "moveClip", "removeClip", "clipMetaLine", "Total film:",
          "takePersistableUriPermission"]))
check("join: big join/save buttons + progress + cancel + share/open",
      all(t in main for t in ["Join into film", "Save to gallery",
          "joinProgress", "Cancel join", "Share film", "Open film",
          "FLAG_GRANT_READ_URI_PERMISSION"]))
check("join: clip list persisted independently of project",
      "KEY_CLIPS" in main and "fun saveClips" in main
      and "fun loadClips" in main and "persistJoinedState" in main)
check("join: filmstrip joined state",
      "Joined film ·" in main and "FILM" in main)
check("join: errors pinned visible on mismatch",
      "joinStatusView.text = msg" in main and "showError(msg)" in main)
joiner_test = (ROOT / "app/src/test/java/com/sheroz/flowmobile/JoinerTest.kt").read_text()
check("join: JoinerTest covers math/mismatch/filename/path/reorder",
      all(t in joiner_test for t in ["segmentOffsetsAccumulate",
          "monotonicGuardNudgesOnlyOnOverlap", "resolutionAndCodecMismatchNamed",
          "audioMismatchNamed", "filmFileNameSanitised", "reorderMovesAndClamps",
          "Movies/FlowMobile"]))
workflow = (ROOT / ".github/workflows/build-apk.yml").read_text()
check("workflow: release tag derived from versionName, not hardcoded",
      "grep -m1 'versionName'" in workflow and 'TAG="v$VERSION"' in workflow
      and "v0.5.0" not in workflow and "v0.6.0" not in workflow)
check("join: README joining section + honest limits",
      "## Clip joining" in (ROOT / "README.md").read_text()
      and "Movies/FlowMobile" in (ROOT / "README.md").read_text())
check("join: preview shows Join studio",
      "Join into film" in preview.read_text()
      and "Save to gallery" in preview.read_text())

# --- JOIN v0.6.1: crash-proof + no-crush hardening ---
check("join061: bounded buffer, sample cap, no overflow alloc",
      all(t in joiner for t in ["MAX_SAMPLE_BYTES", "bufferCapacityFor",
          "initialBufferCapacity"])
      and "allocateDirect" in film
      and "sampleSize.toInt()" not in film)
check("join061: truncated frame + shift cap refuse, never crush",
      "ended mid-frame" in film and "MAX_PTS_SHIFT_US" in film
      and "crushing the timing" in film)
check("join061: free-space gate before join and gallery save",
      "hasEnoughSpace" in film and "StatFs" in film
      and film.index("hasEnoughSpace") < film.index("MediaMuxer(partFile")
      and "Not enough free space to save" in film)
check("join061: .part temp, verified rename, stale part cleaned",
      '".part"' in film and "renameTo(outFile)" in film
      and 'endsWith(".part")' in main)
check("join061: Throwable caught everywhere in join path",
      film.count("catch (e: Throwable)") >= 6
      and "friendlyError" in film and "catch (e: Throwable)" in main)
check("join061: SAR mismatch + muxer codec precheck",
      "sarWidth" in joiner and "squeeze" in joiner
      and "muxerCanHold" in film and "sar-width" in film)
check("join061: post-join verify resolution/duration/bytes",
      "verifyOutput" in film and "quality " in film
      and "saved crushed" in film and "sizePercent" in main)
check("join061: cancel separate from running, import blocked mid-join",
      "JOIN_CANCEL" in main and "joinCancel.set(true)" in main
      and "Import ignored while joining" in main
      and "compareAndSet(false, true)" in main)
check("join061: gallery incomplete row deleted, pending cleaned",
      "was incomplete" in film and "ghost gallery" in film)
check("join061: no-crush UI copy + quality line",
      "Quality " in main and "no compression, no resize, no crop, no squeeze" in main
      and "Quality kept 100%" in main)
check("join061: JoinerTest hardening coverage",
      all(t in joiner_test for t in ["bufferSizingCapped", "freeSpaceMath",
          "sarMismatchRefusesNoSqueeze", "verifyOutputNoCrush",
          "friendlyErrorsPlain", "muxerCodecSupport"]))
check("join061: still no encoder in join path",
      "createEncoderByType" not in film and "MediaCodec.create" not in film
      and "setVideoSize" not in film and "Bitmap" not in film)

# --- v0.6.3 detailed character in EVERY scene + icon + sheet fix ---
import re as _re
_card_topics = [
    "a monkey who steals a phone in a busy market",
    "a boy from a mountain village who flies a kite",
    "a haunted haveli at night, a girl hears a door open upstairs",
    "a cricket final, last over, a young batsman needs six runs",
    "a small robot who learns to cook",
    "two strangers share tea at a station stall and fall in love",
    "a dolphin guides a fishing boat home",
    "a bus driver in the city at night",
    "a river in the forest after rain",
    "a man who keeps missing the same bus",
]
def _card_ok(topic, lock="", off=0):
    gp = plan(topic, lock, seed_offset=off)
    card = gp["character_card"]
    return gp, card, all(
        card in sh["video_prompt"] and card in sh["image_prompt"]
        and gp["place_card"] in sh["video_prompt"]
        and gp["place_card"] in sh["image_prompt"]
        and sh["dialogue"][0]["line"] in sh["video_prompt"]
        and len(sh["video_prompt"].split()) <= 260
        and len(sh["image_prompt"].split()) <= 240
        and "different person" in sh["video_prompt"]
        and "changed face" in sh["video_prompt"]
        and "changed hairstyle" in sh["video_prompt"]
        and "changed outfit" in sh["video_prompt"]
        and "extra people" in sh["video_prompt"]
        for sh in gp["shots"])
check("v063: full card+place verbatim every prompt, caps, negatives (all kinds)",
      all(_card_ok(t, off=o)[2] for t in _card_topics for o in (0, 1)))
check("v063: no generic-only lock anywhere",
      all("same main character" not in plan(t)["script"]
          and "same face, same clothes" not in plan(t)["script"]
          and "Look (locked every shot)" not in plan(t)["bible"]
          for t in _card_topics)
      and "same main character" not in kt)
_sana = plan("a haunted haveli at night, a girl hears a door open upstairs",
             seed_offset=1)
check("v063: Sana detailed card age/hair/outfit/shoes/mark/voice",
      _sana["character_card"].startswith("Sana, 12-year-old girl")
      and all(k in _sana["character_card"] for k in
              ["cm,", "skin", "face", "eyes", "brows", "nose", "lips",
               "hair", "school shirt", "trousers", "shoes", "earrings",
               "birthmark", "voice", "nervous"])
      and 55 <= len(_sana["character_card"].split()) <= 80)
check("v063: bible protagonist+supporting full cards, visual reminder per shot",
      _sana["character_card"] in _sana["bible"]
      and _sana["supporting_card"] in _sana["bible"]
      and "SUPPORTING CHARACTER:" in _sana["bible"]
      and all("Visual lock:" in sh["script"] for sh in _sana["shots"]))
check("v063: supporting distinct name/hair/outfit colours",
      _sana["supporting_card"].split(",")[0] != "Sana"
      and "grey hair" in _sana["supporting_card"]
      and "cream" in _sana["supporting_card"])
check("v063: user lock verbatim + filled, no contradiction",
      plan("a boy wants to fly", "12-year-old boy, red jacket, short black hair")
      ["character_card"].startswith(
          "12-year-old boy, red jacket, short black hair;")
      and "shoes" in plan("a boy wants to fly",
          "12-year-old boy, red jacket, short black hair")["character_card"]
      and plan("a boy wants to fly",
          "12-year-old boy, red jacket, short black hair")
          ["character_card"].count("hair") == 1)
check("v063: animal card species/size/fur/ears/tail/marking/eyes",
      all(k in plan("a monkey who steals a phone in a busy market")
          ["character_card"] for k in
          ["monkey", "cm", "fur", "ears", "tail", "eyes", "paws"]))
check("v063: robot card body/head/eyes/limbs/lights/damage/voice",
      all(k in plan("a small robot who learns to cook")["character_card"]
          for k in ["robot", "cm", "body", "head", "eyes", "hands",
                    "light", "voice"])
      and any(k in plan("a small robot who learns to cook")["character_card"]
              for k in ["scratch", "dent", "dust", "loose", "crack"]))
check("v063: deterministic card, seed changes card",
      plan(_card_topics[2], seed_offset=1)["character_card"]
      == _sana["character_card"]
      and plan(_card_topics[2], seed_offset=0)["character_card"]
      != _sana["character_card"])
check("v063: drift guard card pools/caps in Kotlin",
      all(k in kt for k in ["CARD_COLOURS", "CARD_HAIR_FEMALE",
          "CARD_OUTFITS_SPORTS", "CARD_ANIMAL_FURS", "CARD_ROBOT_BODIES",
          "humanCard", "animalCard", "robotCard", "supportingCard",
          "compactPromptText", "different person, changed face"]))
_design = (ROOT / "app/src/main/java/com/sheroz/flowmobile/Design.kt").read_text()
check("v063: bible label stacked, no fixed 92dp column overlap",
      "dp(ctx, 92)" not in _design and "Orientation.VERTICAL" in _design
      or "LinearLayout.VERTICAL" in _design)
check("v063: manifest launcher icon + roundIcon wired",
      'android:icon="@mipmap/ic_launcher"' in manifest
      and 'android:roundIcon="@mipmap/ic_launcher_round"' in manifest)
for _icon in ["app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
              "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
              "app/src/main/res/drawable/ic_launcher_foreground.xml",
              "app/src/main/res/drawable/ic_launcher_background.xml",
              "app/src/main/res/drawable/ic_launcher_monochrome.xml",
              "app/src/main/res/drawable/ic_launcher_legacy.xml"]:
    _xml = (ROOT / _icon).read_text()
    ET.fromstring(_xml)
    check(f"v063: icon layer parses {_icon.split('/')[-1]}", True)
check("v063: adaptive icon layers + monochrome referenced",
      all(k in (ROOT / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
          .read_text() for k in ["ic_launcher_background",
              "ic_launcher_foreground", "ic_launcher_monochrome"]))
_preview = ROOT / "icon-preview.png"
# Binary PNG cannot travel through the text connector; the repo
# carries icon-preview.svg (same masks), PNG is rendered locally
# for Sheroz and validated here when present.
check("v063: icon preview svg in repo, png 512px when present",
      (ROOT / "icon-preview.svg").exists()
      and "Circle mask" in (ROOT / "icon-preview.svg").read_text()
      and (not _preview.exists() or (
          _preview.read_bytes()[:8] == b"\x89PNG\r\n\x1a\n"
          and int.from_bytes(_preview.read_bytes()[16:20], "big") == 512)))
check("v063: sheet header joined scan, 0 credits parses (free image)",
      "joinedLabels" in auto and "parseSettingsHeaderCredits" in auto
      and "headerCredits > 0 && !q.imageCreditsConfirmed" in svc)
check("v063: sheet close Back-only, composer X never tapped",
      "findSheetClose" not in svc and "Back-only" in svc
      and "backInFlow()" in svc)
check("v063: segment tap inside sheet, duplicates no dead-stop",
      "sheetSegmentCandidate" in svc
      and "not uniquely tappable in the" not in svc)
check("v063: Back-closed composer reopened via Create once",
      "sheetReopenTapped" in svc and "sheetReopenTapped" in auto
      and "no re-check loop" in svc)
check("v063: sheet stop records reason + sheet labels in Live Status",
      "stopSheet" in svc and "sheetDiagnostics" in auto
      and "Sheet labels seen:" in auto)
check("v063: Omni in image sheet stops, Nano+header proof",
      "Omni is showing in the Image-mode" in svc)

# --- v0.6.4 sheet x1/aspect: combined token + geometric cells ---
_design = (ROOT / "app/src/main/java/com/sheroz/flowmobile/Design.kt").read_text()
check("v064: combined-label count token proof (nano/veo x1, x4 bad)",
      "combinedCountTokens" in auto and "combinedCountProof" in auto
      and "nano banana 3 x1" in auto
      and "AutoRun.combinedCountProof(labels) == 1" in svc
      and "AutoRun.combinedCountProof(labels) != 1" in svc)
check("v064: standalone segment labels are not count proof",
      "standalone x1..x4 option labels" in auto)
check("v064: image aspect 5 cells, video aspect 2 cells, count 4",
      'IMAGE_SHEET_ASPECTS = listOf("16:9", "4:3", "1:1", "3:4", "9:16")' in auto
      and 'VIDEO_SHEET_ASPECTS = listOf("16:9", "9:16")' in auto
      and "SHEET_COUNT_CELLS = 4" in auto)
check("v064: geometric cell tap from header+model anchors",
      "sheetSegmentPoint" in auto and "tapSheetCellGeometric" in svc
      and "tapPointInFlow" in svc and "SHEET_ROW_ASPECT" in svc
      and "SHEET_ROW_COUNT" in svc)
check("v064: geometry unsafe stops with labels+bounds diag",
      "sheet geometry unsafe" in svc and "extraDiag" in svc
      and "never guesses outside the sheet" in svc)
check("v064: count correction then token+header re-read gate",
      "tapped x1 once in the image" in svc
      and "tapped x1 once in the " in svc
      and "Header gate AFTER count+aspect taps" in svc)
check("v064: proof source recorded in Live Status",
      "x1 proven by combined-label " in svc
      and "combined-label token, aspect" in svc
      and "AI credits after taps" in svc)
check("v064: hero credits chip nowrap + scrolling meta row",
      "setSingleLine(true)" in _design
      and "HorizontalScrollView" in main
      and "credit s" in _design)

# --- v0.6.5 pre-open sheet close ladder + exact toast/trace ---
check("v065: close ladder back/composer-row/swipe with grace",
      "closeSheetStep" in svc and "SHEET_CLOSE_METHODS" in auto
      and "composer-row" in auto and "swipe-down" in auto
      and "tapComposerModelRow" in svc and "swipeDownSheet" in svc
      and "SETTINGS_SETTLE_MS" in svc)
check("v065: pre-open sheet verified in place",
      "pre-open ok" in svc and "verifying in place" in svc
      and "sheet pre-open" in svc)
check("v065: measured-fraction fallback, no aspect dead-stop",
      "sheetSegmentPointMeasured" in auto and "measuredFallback" in svc
      and "75.7%H" in auto)
check("v065: toast exact reason + step trace in Live Status",
      "shortStopReason" in auto and "appendStepTrace" in auto
      and "Step trace (last 5)" in auto
      and "Open FlowMobile for the reason" not in svc)
check("v065: close attempts persisted + validated + reset",
      "sheetCloseAttempts" in auto and "sheet close attempts invalid" in auto
      and svc.count("sheetCloseAttempts = 0") >= 3)
check("v065: version 0.6.5 code 16",
      'versionName = "0.6.5"' in (ROOT / "app/build.gradle.kts").read_text()
      and "versionCode = 16" in (ROOT / "app/build.gradle.kts").read_text())

print(f"\n{passed} passed, {failed} failed")
sys.exit(1 if failed else 0)
