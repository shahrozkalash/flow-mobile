# Audit: GTAI-1/flow-mcp → mobile (clean-room)

Date: 2026-12-17. Method: public README only, read for behaviour/architecture.
No code, assets, or text copied into FlowMobile. Note a correction to the
first summary Sheroz heard: the README declares an **ISC licence** (an
earlier third-party summary said "no licence declared"). We still built
clean-room, as instructed, so licence terms do not affect this app.

## What flow-mcp does (public behaviour)

- A local Node.js program (Node 22+) for macOS / Windows 10-11. Windows is
  stated as supported but not yet run on a real PC by its author.
- Architecture: MCP client (Claude Code/Desktop, Codex, Antigravity) talks
  stdio to the local server; the server drives a dedicated Chrome window
  (its own profile, separate from the everyday browser) over the Chrome
  DevTools Protocol and clicks Google Flow's real web buttons.
- The user signs into Google by hand once; the program says it never types
  the password and only reuses that session.
- It spends Flow's own credits (50 free/day on any Google account), not the
  pay-per-use video API. Before generating it reads Flow's credit quote and
  skips a scene over a `max_credits` cap.
- Workflow it automates: check session/credits → create a reusable
  character (free portrait) → draw free first-frame stills matched to each
  other → turn stills into clips (continuity via last-frame chaining /
  first+last frame / reference images) → optional narration, captions →
  join clips locally with FFmpeg.
- Extras: a local control panel ("Flow Studio", 127.0.0.1 only, per-run
  token), image batches via Flow's Agent mode, video-to-video edits,
  clip extension, downloads/upscales, trash, 39 technique presets,
  narration (local Kokoro or optional Google voices with a user key),
  captions/transcription via local whisper.cpp.
- Pacing: one generation at a time, random 25–70 s pause; it states it does
  nothing to evade Flow's invisible reCAPTCHA.
- Stated risks by its own README: it automates Flow's web interface, can
  break whenever Google changes that interface, and automated use may be
  against Google's terms of service — use on your own account at your risk.
- A display must stay awake; it cannot run headless or asleep mid-run.
  ChatGPT app/browser cannot use it (connectors only reach internet
  servers; this must run on the user's own computer).

## Why the desktop version cannot run on Sheroz's phone

1. **No desktop Chrome + CDP on Android.** The whole design is "drive a
   real desktop Chrome window". Android Chrome cannot be driven that way
   by another app.
2. **No MCP host on the phone.** Claude's phone app cannot install or run
   a local stdio MCP server; the repo needs Claude Code/Desktop (or Codex /
   Antigravity) on Mac/Windows.
3. **OS mismatch.** macOS/Windows only, Node 22+, FFmpeg/whisper binaries,
   a Chrome profile on disk, display awake. None of that maps to an
   Oppo F17 app sandbox.
4. **Google sign-in walls.** Google blocks sign-in inside embedded WebViews
   ("this browser or app may not be secure"), so the obvious phone port —
   put Flow in a WebView and script it — fails at login before any
   generation, and training users to type Google passwords into an app's
   WebView is exactly the phishing pattern we must never build.

## Credits math (free tier, as of Dec 2026 reporting)

- 50 free credits/day, no rollover, refresh triggered by first generation.
- Veo 3.1 Lite clip (4/6/8 s, 720p) ≈ 10 credits → **5 clips/day ≈ 40 s
  of film/day**. Images/first-frames are reported at 0 credits, so the
  stills-first workflow is the right way to protect credits.
- Free accounts may be blocked at peak hours (~14:00–17:00 UTC ≈
  19:00–22:00 PKT) — plan generations outside that window.
- A "full movie" on free tier is therefore a multi-day build: ~40 s/day,
  or shorter/lower-resolution clips for more shots. Any tool promising
  otherwise is hiding a paid plan.

## Mobile options, ranked

### 1. Semi-automated companion (BUILT as FlowMobile v1) ✅ recommended
App does everything except the two taps that carry account risk:
offline story + 5-shot plan with character/style lock in every prompt,
editable first-frame + video prompts, copy prompt → open Flow in the real
browser → user pastes, taps Generate, downloads → import clips back,
ordered list, share. 
- Pros: works on the Oppo today; no ToS automation; no password surface;
  no permissions at all; survives Flow UI changes (only the URL matters);
  reCAPTCHA sees a normal human in a normal browser.
- Cons: not hands-free — about 5 paste/generate/download rounds per film;
  clip joining is a later round (see README). Still the default and the
  recommended path; full-auto (v0.2.0, calibrated v0.2.1–v0.2.3) is opt-in per run (option 2).

### 2. Accessibility-service full automation ⚠️ BUILT in v0.2.0, calibrated v0.2.1–v0.2.3, at Sheroz's explicit request
Sheroz asked (2026-12-17): "Can you not modifie it a bit so it will tap
generate it self like phone pilot", and he has the official Google Flow
app installed. So the exact-label accessibility pattern was built
clean-room (no PhonePilot code copied), with the risks contained as far
as code can contain them:
- Service config restricted to the Flow app package
  (`com.google.android.apps.labs.whisk`) only; every tick re-checks the
  window package. It cannot see or tap any other app.
- OFF by default; armed only from MainActivity after a confirmation
  naming shot count, credit cost (max 5 shots / 50 credits), 30-minute
  expiry, and the account risk ("use an account you can afford to
  lose, never main/training accounts"). No exported arming surface:
  no receiver, no arming intent; the service is exported only as
  Android requires, guarded by `BIND_ACCESSIBILITY_SERVICE`.
- State machine (v0.2.3, screenshot/recording-calibrated — see README
  screen map): if Flow lands on its home screen ("Google Flow",
  Edit/Animate cards, Projects + "+ New"), tap exact "+ New"/"New"
  ONCE per run (persisted) for a fresh project — never Edit/Animate
  cards, existing project cards, or banner OK; ambiguous home cues
  stop with diagnostics → wait out any "Loading…" cue tapping nothing
  (60s visible timeout) → per shot: wait out any
  "Generating…"/percent<100 cue →
  if no composer, tap exact "Create" once (navigation only; Create was
  REMOVED from the submit allowlist — in Sheroz's Flow app it only
  opens the composer, and treating it as submit could tap it instead
  of submitting or loop; project All/Images/Videos filter tabs are
  never tapped and "Videos" never confirms Video mode) → verify Video
  mode before filling (selected "Image" / "Nano Banana 3" = image
  mode; tap the video-camera icon middle of the pill, then verify
  selected exact "Video" tab and/or model "Veo 3.1 - Lite", else stop
  for a manual tap — credits never spent in Image mode; a selected
  Video tab is never re-tapped; bare duration labels confirm nothing;
  Omni alone never confirms) → **settings verification (v0.2.3)**:
  before the first submit, and whenever the composer shows x2/x3/x4,
  Omni, or an unknown model, open Flow's settings sheet from the
  model/settings row (persisted tap) and enforce Veo 3.1 - Lite
  (model list: Omni 1.2 Flash 24 credits/video — its row is NEVER
  tapped — vs Veo 10 credits/video), output x1 (x4 header = 40),
  plan aspect 9:16/16:9, and a parsed header "Generating will use
  N AI credits" of exactly 10; any failure stops with nothing
  submitted. Sheet is closed (X/Back) and verified gone before fill;
  a sheet open outside this phase is never filled/submitted through
  and geometric arrow search excludes sheet nodes. Verification is
  capped at 2 per run so it cannot loop → fill (set-text, verified; clipboard
  paste only as fallback into the same editable non-password node) →
  submit once: exact label (Submit / Send / Generate / Generate video
  / Create video) if present, else guarded geometric arrow (armed +
  fill verified + Video verified + composer present + not generating
  + exactly one enabled icon-only roughly-square candidate at the
  composer's bottom-right, x>75%, below prompt text, right of the
  model/x1 row; composer-relative because keyboard-open moves the
  arrow to y~55–60%, keyboard-closed y~88%; grey/disabled arrow =
  visible stop) → back on project screen, wait until Generating/%
  disappears (sustained 10s) or 5-min timeout → exact-label
  Download/Save once only if unambiguous AND generation was actually
  seen → 25–70s human pacing → Create again for the next shot.
  Composer-visible-during-generation layout also handled: no
  fill/submit while the Generating cue is shown.
- Credit truth (v0.2.3, sheet-verified): Flow shows Veo 3.1 - Lite
  10 AI credits/video at x1; Omni 1.2 Flash is 24 and auto mode never
  uses it; 50 free/day = 5 clips. The settings header is parsed and
  gated at exactly 10 before submit (x4 = 40 is corrected to x1 or
  the run stops). Cap stays 50, one tap/shot.
- Failed generation (v0.2.3): Sheroz's monkey-dance Veo generation
  failed — project card "Failed. You will be refunded for this
  generation." with an undo icon. Auto mode baselines the failed-card
  count on the project screen before submit (pre-existing failed
  cards in an old project are ignored and noted), and a NEW failed
  card after submit marks the shot failed, disarms visibly
  ("Flow failed this generation and refunded credits…"), never
  auto-retries, and never taps the undo icon.
- Hard-stop denylist checked before any fill/tap on every screen:
  sign-in/log-in, password field, verify-you-are-human, captcha/
  reCAPTCHA, payment, subscribe, upgrade, buy (whole word), allow
  access, permission, account chooser, not-enough-credits, error
  dialogs. Any hit disarms with a visible reason. No captcha evasion.
- Credit guard: tapped flag persisted (commit) **before** the tap, one
  Generate tap per shot maximum, no auto-retry, fresh confirmation to
  re-arm. Visible STOP button disarms instantly.
- Calibration honesty: v0.2.3 is calibrated to Sheroz's 17 Dec
  screenshots + recordings (home, Loading, project tabs, Image and
  Video composers, settings sheet/model list, failed/refunded card;
  screen map in README). Remaining unknowns: submit
  arrow contentDescription, download path from a finished video card. On submit/Video-mode not
  found, filtered visible clickable labels + contentDescriptions +
  coarse bounds (icon-only included) are recorded locally in the auto
  status for evidence-based calibration (no prompt/account content).
- Remaining risks code cannot remove: this is still the automated use
  Google's terms warn about (account restriction possible); Flow UI
  changes can break labels (mitigated: stop + diagnostic, never guess);
  reCAPTCHA may challenge the session (mitigated: hard stop);
  accessibility is a high-trust permission Play Protect/ColorOS may
  warn about or kill (mitigated: heartbeat self-test names it).

### 3. Termux + Node port ❌ rejected
Running the desktop stack under Termux still has no desktop Chrome to
drive, no MCP host, and fragile binaries. It ports the dependencies
without porting the one thing that makes it work.

### 4. WebView wrapper around Flow ❌ rejected
Google blocks sign-in in WebViews; even if a session existed, scripting
the page is the same ToS/reCAPTCHA problem as option 2, plus a password
phishing surface. FlowMobile has no WebView and no INTERNET permission.

## Red-team notes

### v1 (semi-auto, still the default)
- Fake-login risk: none — no login screen, no WebView, no network
  permission; it cannot collect or leak a Google password.
- Storage: project JSON in private SharedPreferences, `allowBackup=false`;
  clip access only via the system picker with per-file grants.

### v0.2.0–v0.2.3 (optional full-auto) — attacks tried on paper, fixes in code
- **Another app arms it / invokes commands:** no receiver, no exported
  arming intent/activity; `AutoRun.arm()` is called only from
  MainActivity's confirmation dialog. Service exported only as Android
  requires, guarded by `BIND_ACCESSIBILITY_SERVICE` (system-only bind).
- **Fake Flow / wrong app tapped:** config `packageNames` is the Flow
  package only, and every tick re-checks the window package; a Google
  sign-in/account screen in another package gets zero taps and a
  visible "Flow app is not in front" status.
- **Password fill:** password nodes are excluded from prompt-box
  selection, fill, and candidates; any visible password field is a
  hard stop. The app never asks for or types a password.
- **Captcha / payment / permission tap-through:** denylist is checked
  before any fill or tap on every screen; any hit disarms. No evasion.
- **Double-spend on crash/restart:** tapped flag is committed to disk
  before the tap; a restarted service sees `tapped=true` and waits for
  the result instead of tapping again. No auto-retry anywhere.
- **Ambiguous buttons:** exact whole-label allowlist only; zero or
  multiple submit/Download candidates = stop with diagnostic
  labels+bounds, never a guess-tap. Gesture fallback only at the exact
  node's bounds after `ACTION_CLICK` fails.
- **Geometric arrow tap, wrong-button scenarios (v0.2.1):** "+" is
  bottom-left and has text; model selector has text, is wide and
  centred; "x1" has text; aspect icon sits at x~69% (fails x>75%);
  mode-pill icons (video/sparkle) are left/centre and above the prompt
  band; X close is top-left; card undo icon is mid-screen left;
  project-screen search (bottom-left), Create (text, centre) and
  upload (bottom-right icon — the dangerous one) all fail earlier
  guards: no composer, no verified fill, no verified Video mode, no
  model/x1 anchor row, so geometry is never even tried there. A
  described icon (e.g. More options) is excluded by the icon-only
  rule; a disabled grey arrow is excluded by the enabled rule and
  stops the run visibly instead. Nested parent/child duplicates are
  de-duplicated by bounds; genuinely distinct candidates = stop.
- **Create-as-submit loop (found by screenshots, fixed v0.2.1):**
  v0.2.0's allowlist contained "Create"; Sheroz's project screen shows
  "✦ Create" opens the composer. Left in, auto mode could tap Create
  instead of the arrow or loop opening composers. Removed from
  submit; Create is now navigation-only, once per shot, persisted
  before the tap.
- **Wrong-mode spend:** Image/Nano Banana is the default mode in all
  evidence. Filling/submitting without a mode check would burn the
  run on images. Video mode is verified before fill and re-verified
  before submit; unverifiable = stop for a manual video-icon tap.
- **Keyboard layout:** with the keyboard open the composer/arrow move
  up (arrow y~55–60%) and the IME window is on top. A fixed y>70%
  rule would fail or, worse, tap a keyboard key; geometry is
  composer-relative, the Flow window is found under the IME via
  `flagRetrieveInteractiveWindows`, and the keyboard package itself is
  never watched or tapped (package lock unchanged).
- **Prompt text triggering the denylist:** editable-node text is
  excluded from the denylist scan and labels echoing the current prompt
  are ignored, so a prompt containing "buy" cannot false-stop the run;
  conversely the prompt is never written to status/diagnostics.
- **Diagnostic label leak:** labels are local-only, filtered (no
  editable text, no `@`, max 40 chars, max 20 labels).
- **Stale confirmation / forgotten armed run:** 30-minute expiry,
  visible armed status with countdown, STOP button, toast +
  best-effort notification on stop/finish (no POST_NOTIFICATIONS
  permission requested, so the notification may not display on
  Android 13+ — the in-app status line is the durable record).
- **Service silently dead (ColorOS):** heartbeat timestamp written
  every 15s; self-test and status report heartbeat age with the fix
  (re-enable accessibility, battery Unrestricted), never just the toggle.
- **Clipboard fallback:** only into the same verified editable
  non-password node, only after set-text fails verification; README
  warns the prompt remains on the clipboard afterwards.
- **Home-screen wrong-project tap (v0.2.2):** landing on Flow home
  could tap an existing project (mixing shots into it), Edit/Animate
  cards, or banner OK. Home requires Projects + New + title/Edit-card
  cues; only a unique exact "+ New"/"New" is tapped, once per run,
  persisted before the tap; ambiguous = stop with diagnostics. The
  "Videos" project filter tab is a mode-confirmation trap — exact
  "video" matching means it can neither confirm Video mode nor be
  tapped as the Video tab. "Loading…" waits tap nothing in any phase.
- **Settings-sheet wrong-model/count spend (v0.2.3):** Omni (24) or
  x2/x3/x4 (up to 40 at x4) selected in Flow would silently multiply
  cost. Settings verification enforces Veo + x1 + plan aspect +
  parsed header exactly 10 before first submit and on any bad
  composer summary; Omni's row is never a tap candidate (Veo-row
  finder explicitly excludes Omni labels and the bottom-bar Veo
  label by row geometry); each settings tap is persisted before it
  happens; verification capped at 2/run. Sheet-open is a guard in
  every phase: no fill/submit through it, arrow geometry returns no
  candidates while it is open. The sheet header "Generating will
  use…" is excluded from the generating cue so it cannot masquerade
  as a running generation.
- **Failed generation retry loop (v0.2.3):** a refunded failure could
  tempt an auto-retry or an undo tap. Baseline-vs-after counting
  distinguishes this run's failure from a pre-existing card; a new
  failure disarms, marks the shot failed, and nothing is retried.
- Deferred/uncalibrated: submit arrow accessibility label and the
  download path from a finished video card remain unknown until the
  first on-device run (1 shot first, throwaway account). Download detection now requires
  generation to have been actually seen (Generating/% cue) or a result
  cue, so a previous clip's Download button alone is not trusted;
  Generating-card disappearance (sustained 10s) advances with manual
  download instead of guessing a download tap.
- Silent failure: every stop writes a visible reason to the auto status;
  service exceptions disarm instead of continuing to tap.
