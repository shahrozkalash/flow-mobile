# FlowMobile (working title) — v0.6.4

v0.6.4 = settings-sheet x1/aspect fix from Sheroz's real v0.6.3 test:
Flow's aspect/count segment labels are custom-drawn and not exposed
to accessibility (sheet showed only "nano banana 3 x1 | generating
will use | 0 ai credits | nano banana 3"), so x1 proof is the
combined-label token, aspect is tapped geometrically (image sheet
5 cells [16:9,4:3,1:1,3:4,9:16], video sheet 2 cells [16:9,9:16],
derived from header+model anchors, unsafe geometry stops visibly),
x2/x3/x4 is corrected via the leftmost count cell, and the header
gate (image 0/cap, video exactly 10) is re-read after taps. Hero
credits chip no longer wraps.
v0.6.3 = detailed character card in EVERY scene (Flow does not
understand "same character": full age/face/hair/outfit/shoes/mark/voice
card + supporting card + detailed place repeated verbatim in every
image and video prompt, video <=260 words, image <=240), bible label
overlap fixed (stacked label/value), professional launcher icon
(adaptive + monochrome + legacy, see icon-preview.png), and
settings-sheet stop fix (split-node header parses incl. free 0-credit
image, segment tap inside sheet, Back-only close, Create reopen if
Back closed composer, sheet labels in Live Status). Old saved
projects keep their old text: write a new film to see detailed cards.
v0.6.2 = stuck-on-Flow-home auto fix (robust +New, watchdog, Test 1 shot); v0.6.1 was joining hardening (Sheroz: clips must not crash the app
and must not be crushed): bounded streaming buffer with sample cap,
free-space gate before join/save, .part temp file renamed only after
post-join verification (duration/resolution/rotation/fps/bytes read
back — a crushed film is deleted, never saved), SAR/pixel-shape and
muxer-codec prechecks, truncated-frame and timing-shift refusals,
cancel separated from running (no double-join race), import blocked
mid-join, rotation-safe join state, every failure (incl. OOM) becomes
a plain message with the partial file deleted. Quality kept 100%:
no compression, no resize, no crop, no squeeze.
v0.6.0 = clip joining + gallery save (Sheroz approved): the More
screen hosts a Clips/Join studio — import up to 5 downloaded clips
in shot order, reorder/remove, per-clip duration/resolution/fps/
sound + total, then **Join into film** (lossless stream-copy concat
via MediaExtractor/MediaMuxer, audio preserved, progress + cancel)
and **Save to gallery** (MediaStore Movies/FlowMobile, no storage
permission), plus Share/Open. Mismatched clips refuse with the
difference named; no transcode fallback, no fake output. See
"Clip joining" below. Local only — not pushed until the workflow's
release tag is dynamic (it now derives from versionName).

v0.5.0 = professional design round (Sheroz: "Work on design, make
deep analysis build professional design"; see DESIGN.md +
design-preview.html): the single-scroll form is recomposed into a
cinematic film-studio app — dark charcoal, silver, electric blue
accent only, amber for credits, red only for STOP — with five
bottom-nav screens (Home dashboard with hero + credit meter +
composer + idea chips / Script bible + highlighted dialogue /
Shots filmstrip + status pills + expandable prompts / Auto arm
checklist + toggles + prominent STOP / More clips, self-test,
setup, safety). Armed state shows a red STOP banner above every
screen; errors are a pinned red card; rotation preserves screen
and composer edits. Zero new dependencies (framework views +
GradientDrawable + vector icons), all red-team fixes kept.
Tests 298/298.

v0.4.1 = red-team fix round (Sheroz: "Red team"; see RED_TEAM.md):
submitted ledger + refuse arm-while-armed (double-pay), window
discipline (no taps behind shade/dialog/split-screen), region/size
scoping for exact labels, sheet-close labelled-only, content safety
gate at plan/copy/arm, denylist normalization + localized phrases +
no prompt-echo exemption, load-time queue validation, monotonic
expiry, STOP kill switch + sticky STOP bar, token submit rechecks.
Tests 283/283.

v0.4.0 = script-engine fix round (Sheroz: "Fix the script engine
first"; deep-audit C5/M12). The topic is now parsed into slots
(protagonist, goal, obstacle, place, prop, time, kind — English +
Roman Urdu) and those slots drive the bible AND every shot's
action/dialogue/prompts, instead of 7 fixed stories with the topic
discarded. Ten kinds (new: horror, romance, sports), 3 beat variants
+ 2 dialogue variants per shot position, seeded picks, and an
**Another version** button (seed offset, persisted in the save) for a
genuinely different script from the same topic. Bible is derived
from the same slots the beats use, so place/time/prop cannot
contradict the shots. Measured gates in tests: topic-match 18/18
(audit baseline 2/13), same-kind identical lines 15–37% (was
78–97%), dialogue ≤16 words/line, prompts capped 200/180. Tests
258/258. Auto-run/credit calibration untouched except version bump.

v0.3.1 = deep-audit fix round (see DEEP_AUDIT.md): settings-verify
per-shot budget, animate home-card guard, STOP race + restart
disarm, 60-min expiry, image-credit caps, full prompt-fill
verification, word-boundary + Roman-Urdu topic detection, lock
name/pronouns, prompt hard cap. Tests 225/225.

A separate, clean-room mobile companion for Google Flow, built for
Sheroz's Oppo F17. It is **not** part of Vydra, PhonePilot, Vidgin,
SquadForge, or Church Connect. Nothing here has been pushed anywhere.

v0.2.0 added **optional full-auto submit tapping** inside the official
Google Flow app, at Sheroz's explicit request ("tap generate itself like
PhonePilot"). **v0.2.1–v0.2.3 calibrate it to Sheroz's real Flow
screenshots + screen recordings (17 Dec 2026)** — v0.2.2 adds the Flow
home screen (+ New fresh project), Loading wait, project filter tabs,
and the confirmed video model **Veo 3.1 - Lite**; **v0.2.3 adds the
settings sheet (cost IS shown there: Veo 10 credits at x1, Omni 1.2
Flash 24 — never selected), settings verification before submit, and
failed/refunded generation handling** (his monkey-dance Veo generation
failed and was refunded). See the screen map. Semi-auto remains the
default and works unchanged. Read `AUDIT.md` for risks/red-team.

**v0.3.0 (Sheroz: story scripts "very detailed and like humans not
like ai written" + "Add strong continuity first")** adds a rich
offline human-style script engine and image-first strong continuity,
before any push/APK. Sample output generated by the actual planner:
`SAMPLE_SCRIPTS.md` (monkey/market + mountain boy).

## Design (v0.5.0)

Deep analysis, principles, tokens and component specs: `DESIGN.md`.
Visual preview (5 phone frames mirroring the implemented tokens
and layout, monkey-market sample film): `design-preview.html` —
open it in any browser to judge the design before the APK exists.

- **Home** — wordmark, hero film card, today's-free-credits meter
  (5 segments), composer (topic / character lock / style lock /
  9:16–16:9 segmented), idea chips, "Write my film", continue card.
- **Script** — story bible rows, full serif script with dialogue
  highlighted, Another version, Copy full script.
- **Shots** — filmstrip timeline (status-coloured frames), shot
  cards with status pills, continuity in/out, dialogue, expandable
  image/video prompts.
- **Auto** — prominent STOP, image-first continuity card, arm
  checklist (plan / Flow app / accessibility heartbeat / credits /
  idle), toggles, account-risk warning, live status.
- **More** — clips import/share, save/load, self-test, Oppo
  accessibility setup steps, safety & credits, about.

Every function from v0.4.1 is preserved and reachable in ≤2 taps;
no fake tiles. While auto-run is armed, a red banner with STOP
rides above every screen.

## What it does

1. Topic + character lock + style lock + aspect (9:16 / 16:9) →
   **offline detailed script**: story bible first (title, plain
   logline, protagonist with want/fear/habit, specific place,
   time/weather/light, recurring prop, colour palette, sound world,
   theme, character/place continuity bible with light progression),
   then 5 shots × 8s, each with slugline heading, continuity IN,
   timed action (0-2s / 2-5s / 5-8s), expression + body language,
   camera, 1–2 short spoken dialogue lines with delivery notes
   (contractions, pauses, unfinished sentences), continuity OUT, and
   an emotional turn. Full script is typically 1,100–1,400 words.
   No network, no paid API, no other people's model. Deterministic
   seeded variation: same topic + same version = same script;
   **Another version** reshuffles beat/dialogue variants for a
   different script from the same topic. Topic slots (hero, goal,
   obstacle, place, prop, time) are extracted from your own words
   (English + Roman Urdu) and drive every shot; ten kinds (animal,
   child, city, nature, sci-fi, comedy, drama, horror, romance,
   sports) tailor voices and dialogue; thin topics gain invented
   specific details only for the missing slots.
   Human-writing rules are enforced in code + tests: a banned
   AI-cliche list (delve, tapestry, vibrant, journey, unleash,
   elevate, realm, "in a world where", "little did he know",
   "heart pounding", "eyes widened", "a sense of", "testament to",
   embark, "whispers of", "golden hues", breathtaking, mesmerizing,
   captivating, furthermore, moreover, ultimately, "in conclusion",
   and more), concrete nouns, specific numbers/times, small
   imperfections, varied sentence length and fragments. Honest
   limit: this is an offline template engine, not a cloud LLM —
   everything is editable in the app before use.
   The same character/style lock text is verbatim inside **every**
   prompt. Video prompts are ~110–190 words (locks, place/light,
   ordered action, exact dialogue + delivery, camera, continuity
   IN/OUT, ambience, negative prompt); image prompts match the
   continuity IN frame exactly.
2. Plan fits one free Flow day: 5 clips × 10 credits = 50 credits,
   ~40 seconds of film.
3. Each shot card shows its script block, then an editable
   **first-frame image prompt** with "make this image first, then
   animate it" guidance, and an editable **video prompt**. The story
   section shows the full bible + script with a **Copy full script**
   button. Save/load persists bible/script and per-shot
   script/dialogue/continuity (old saves still load).
4. "Copy video prompt + open Flow" copies the prompt and opens the
   official Flow app (browser fallback). You paste, tap Generate,
   download — your hand, your account, normal human use.
5. Shot checklist: planned → copied → generated → downloaded (tap to change).
6. Import up to 5 downloaded clips (system picker), reorder/remove,
   join them losslessly into one film, save to the gallery
   (Movies/FlowMobile), share/open it — see "Clip joining".
7. Project auto-saves on the phone; Save/Load buttons too.
8. One-tap self-test: planner, clipboard, Flow app/browser, storage,
   accessibility service heartbeat (actually alive, not just the toggle),
   auto queue state — with the fix named for each failure. All errors
   show in a red box / auto status line, never silent.

## Clip joining + gallery save (v0.6.0)

More → **Clips — Join studio**:

1. **Import downloaded clips** (up to 5, system picker, persistable
   read permission kept; the ordered list survives restart even with
   no saved project). Each clip shows duration · resolution · fps ·
   sound/silent, read from the file itself; total film time is shown.
   ↑/↓ reorder, ✕ removes. Order on screen = film order.
2. **Join into film · 40s** — lossless stream-copy concat
   (`MediaExtractor` → `MediaMuxer`, samples copied bit-for-bit, no
   decode/re-encode, no quality loss, no dependencies). Video and
   audio tracks are both copied with per-segment timestamp offsets
   (segment start normalised so A/V sync inside each clip is kept;
   a monotonic guard nudges a track by milliseconds if a rounded
   container duration would overlap the next segment). Keyframe
   flags preserved; rotation hint carried over. Progress bar +
   **Cancel join**; a cancelled/failed join deletes its partial file.
   The result is verified (bytes + readable duration ≈ sum of clips)
   before "Joined film ready" is shown. The Shots filmstrip and the
   studio filmstrip both show the joined state.
3. **Save to gallery** — Android 10+ (API 29+): MediaStore
   `Movies/FlowMobile` with the `IS_PENDING` pattern, **no storage
   permission requested** (zero-permission rule kept); the saved row
   is verified and its real name/path shown. Filename comes from the
   film title + date, sanitised (`The_Boy_Who_Flew_20261217_1830.mp4`).
   Android 8/9 (API 26–28): gallery insert would need
   `WRITE_EXTERNAL_STORAGE`, which FlowMobile refuses to ask for, so
   the film saves to the app's own `Movies/FlowMobile` folder and the
   UI says so plainly — **Share film** still sends it anywhere.
4. **Share film** / **Open film** (gallery/player chooser) work from
   the gallery copy once saved, or from the in-app joined file via a
   non-exported, traversal-guarded content provider before that.

**Mismatch behaviour (honest refusal, no transcode fallback):**
stream copy only works when clips share codec, resolution, frame
rate, rotation, codec-config (csd) and audio setup (codec/rate/
channels, or all silent). Typical Veo downloads from one project
match. If they don't, the join refuses *before creating any file*
and names each difference ("Clip 3 is 1080×1920 but clip 1 is
720×1280…") in the pinned error card and the studio status line.
Re-encoding mismatched clips is deliberately not built (no bundled
encoder/dependencies); re-download at matching settings instead.
Clips must also start on a keyframe (Flow downloads do) and must not
be DRM/encrypted. Pure logic (timestamp math, mismatch rules,
filename, gallery path, reorder) is in `Joiner.kt` with JVM unit
tests (`JoinerTest.kt`); Android code is separate in `FilmJoiner.kt`.

## Strong continuity (v0.3.0)

Continuity OUT of shot n **verbatim-matches** continuity IN of shot
n+1 (pose, frame position, prop in hand, light direction) — tested.
On top of that, **Continuity mode (default ON when arming)** makes
auto-run image-first: Phase A generates each shot's first-frame
image in Image mode (Nano Banana verified) using the image prompt;
Phase B animates that image into the video. Per-shot stages:
`image_pending → image_done → video_pending → video_done` (or
`failed`). Image-anchored continuity is much stronger than text-only
prompts, but still **not a guarantee** — faces/clothes/place can
still drift.

Credit truth: image cost is **unknown until Flow's Image-mode
settings sheet is read** ("Generating will use N AI credits").
Auto-run reads that sheet before submitting any image and **stops
before submit if N > 0** unless "Allow image credits" was ticked in
the arm dialog. Images are never assumed free. Videos remain
Veo 3.1 - Lite, x1, header exactly 10 AI credits, max 50 per run.

Animate path is **not calibrated yet**: auto mode taps only an exact
label (Animate / Animate photo / Turn into video / Make video /
Use as reference / Add to prompt) if exactly one is visible on the
finished image; none or ambiguous = visible stop with diagnostics,
shot stays `image_done`, **no video credits spent**. It never invents
tap sequences for unknown screens. Needed from Sheroz to calibrate:
(1) tap a finished monkey image card in Flow and screenshot its
options; (2) tap **+** in the composer and screenshot the attach
options.

## Optional full-auto mode (v0.3.0, OFF by default)

Sheroz asked for it; it is built with hard limits, not as a free-for-all:

1. Enable the service once (Oppo steps below).
2. Make a plan, tap **Auto-run in Flow app**, read the confirmation —
   it names the shots, the credit cost (10/shot, max 50), and the
   account risk in plain words — then tap **Arm auto-run**.
3. FlowMobile opens the official Flow app (already signed in, by your
   hand, beforehand). Stay in Flow; auto mode drives the cycle below.
4. If Flow opens on its **home screen** ("Google Flow", Edit/Animate
   cards, "Projects" + **+ New**), auto mode taps **+ New once per run**
   to start a fresh project for the film — never Edit video/Edit
   photo/Animate photo, never an existing project card, never the
   banner OK — and waits through **"Loading…"** tapping nothing
   (visible stop if loading never finishes).
5. Per shot, auto mode: if on the project screen, taps **✦ Create**
   once to open the composer (navigation only — Create is never the
   submit button; the All/Images/Videos filter tabs under the title
   are never tapped and "Videos" never confirms Video mode); checks
   the mode pill and, if Image mode / Nano Banana 3 is selected, taps
   the video-camera icon (middle of the pill) and **verifies Video
   mode — selected "Video" tab and/or model "Veo 3.1 - Lite" — before
   filling anything** (a selected Video tab is never tapped again) — if it cannot verify, it stops and asks
   you to tap the video icon yourself; **verifies settings in Flow's
   bottom sheet before the first submit (and whenever the composer
   shows x2/x3/x4, Omni, or an unknown model): opens the sheet from
   the model/settings row, enforces Veo 3.1 - Lite (Omni 1.2 Flash at
   24 credits is never tapped), output x1, and the plan aspect
   (9:16/16:9), parses the header "Generating will use N AI credits"
   and requires exactly 10 — anything else stops the run with nothing
   submitted — then closes the sheet (X/Back) and verifies it is gone
   before filling**; a settings sheet open at any other time is never
   filled/submitted through. Then it fills the prompt and verifies
   it landed; taps the **submit arrow** once (exact Submit/Send/
   Generate label if present, else the unique enabled icon-only arrow
   at the composer's bottom-right, right of the model/x1 row —
   composer-relative geometry, so keyboard-open and keyboard-closed
   layouts both work; a still-disabled grey arrow stops the run);
   then the app returns to the project screen with a "Generating… N%"
   card, and auto mode waits until that cue disappears (5-minute;
   a NEW "Failed. You will be refunded for this generation." card —
   compared with the pre-submit baseline, so a pre-existing failed
   card in an old project is ignored — marks the shot **failed**,
   disarms with a visible reason, and is never auto-retried; the
   failed card's undo icon is never tapped),
   timeout), taps Download/Save once only if exactly one clear button
   appears after generation was actually seen, pauses 25–70s (human
   pacing), and taps Create again for the next shot. It never fills or
   submits while "Generating…"/a percent below 100 is on screen, even
   if the composer is also visible.
6. **STOP AUTO-RUN** in FlowMobile disarms instantly. It also disarms
   itself after 60 minutes, on completion, and immediately on any
   sign-in, password, captcha/reCAPTCHA, payment, subscribe/upgrade,
   permission, account-chooser, no-credits, or error screen. It never
   taps through those and never evades a captcha.
7. Credit guard: max 5 shots / 50 credits per armed run, one Generate
   tap per shot maximum, the tapped flag is saved **before** the tap,
   and a tapped Generate is never auto-retried. Re-arming always needs
   a fresh confirmation.
8. The service is restricted to the Flow app package
   (`com.google.android.apps.labs.whisk`) only — it cannot see or tap
   any other app. No other app can arm it.
9. If submit/Video mode is not found, the visible clickable labels +
   contentDescriptions + coarse bounds (icon-only buttons included)
   from the Flow screen are recorded in the auto status (local only,
   filtered) so the next calibration is evidence-based. Prompt text
   and account info are never recorded there. Note: if the paste
   fallback is ever used, the prompt remains on your clipboard.

**Account risk, plain words:** automating Flow may break Google's terms
and could restrict the account signed into Flow. Use an account you can
afford to lose — never your main or training accounts.

## Screenshot/recording-calibrated Flow screen map (Sheroz, 17 Dec 2026)

- **Home screen:** title **"Google Flow"**, bell, profile initial;
  banner "Nano Banana 3 is now available! … OK" (does not block + New;
  auto mode never taps OK); cards **Edit video / Edit photo / Animate
  photo** (never tapped); section **Projects** with **+ New** button
  top-right (tapped once per run for a fresh project); existing
  project cards (never tapped — shots must not mix into old projects).
- **Loading:** tapping a project / + New shows **"Loading…"**, then the
  project grid (grey placeholders, bottom search/Create/upload), then
  media loads. Auto mode waits on Loading, tapping nothing, with a
  visible timeout stop.
- **Project filter tabs:** after a video submit, tabs **All**
  (selected) / **Images** / **Videos** appear under the title. These
  are filters, NOT mode selectors — never tapped; "Videos" must not
  confirm Video mode (exact "Video" tab / Veo model only).

- **Project screen:** back arrow, date title, 3-dot menu; generation
  card at left ("Generating… 2%→4%" in the video; "5% / Generating…"
  in a screenshot), previous result card; bottom row: search icon,
  **✦ Create** pill (centre — opens the composer, NOT submit),
  upload/share icon.
- **Composer (Image mode):** X close top-left; mode pill **[Image
  selected, icon+text] [video-camera icon] [sparkle icon]**; editable
  prompt, hint **"What do you want to make?"**; bottom row: **+**
  left, model text **"Nano Banana 3"**, aspect icon, **x1**, circular
  **arrow (→)** submit bottom-right, icon-only. Empty prompt =
  grey/disabled-looking arrow; typed prompt = white-filled/enabled.
- **Composer (Video mode, recording-confirmed):** tapping the
  video-camera icon expands the pill — selected tab shows icon+text
  **"Video"**, Image becomes icon-only, model text changes to
  **"Veo 3.1 - Lite"**, aspect icon, **x1**, arrow grey until text is
  typed, then white. Cost is not in the composer row itself; it IS
  shown in the settings sheet (below). Typed "monkey dance" → arrow → project screen, new video
  card top-left with play icon, **"0% Generating…" → 2% → 4%**.
- **Settings sheet (v0.2.3 recording):** tapping the composer
  model/settings row opens a bottom sheet: header **"Generating will
  use 10 AI credits"** (10 underlined; selecting **x4** makes it
  **40**), aspect toggle **16:9 | 9:16** (9:16 selected), output
  **x1** (selected) | x2 | x3 | x4, model dropdown row
  **"Veo 3.1 - Lite"** with chevron. Tapping the dropdown opens the
  model list: **"Omni 1.2 Flash / 24 credits / video"**,
  **"Veo 3.1 - Lite / 10 credits / video"** (selected/highlighted),
  bottom bar "Veo 3.1 - Lite" with **X** close at right; header still
  shows the credit total. Sheet closes via X / tapping the composer
  prompt area (keyboard returns); the arrow stays visible above the
  sheet, which occupies the bottom half — auto mode therefore never
  fills/submits with the sheet open and its arrow search excludes
  sheet nodes. Aspect 9:16 was selected throughout the recording.
- **Failed generation card (v0.2.3 recording):** project screen,
  top-left card with warning triangle, text **"Failed. You will be
  refunded for this generation."** and an undo/return icon button;
  monkey image cards beside it; bottom search/Create/upload. His
  monkey-dance Veo generation failed and was refunded. Auto mode
  counts failed cards before submit (baseline) and only a NEW one
  after submit stops the run as failed — no retry, no undo tap.
- **Keyboard open:** composer moves up above the keyboard; arrow stays
  at the composer's bottom-right (x ~87%, y ~55–60% of screen; ~88%
  without keyboard). Geometry is therefore composer-relative, never a
  fixed screen-Y rule. `ACTION_SET_TEXT` may not open the keyboard;
  both layouts are handled, including finding the Flow window under
  the keyboard window.
- **After submit:** back on the project screen, new card
  "Generating… N%". Per-shot cycle: Create → composer → Video mode →
  fill → arrow → project screen Generating card → cue disappears →
  Create again. (One earlier screenshot showed Generating + composer
  together; that layout is handled too — no fill/submit while
  Generating is shown.)
- **Still unknown:** submit arrow's contentDescription, and the
  download path from a finished video card.

**Credit truth (sheet-verified):** Flow shows: **Veo 3.1 - Lite
10 AI credits/video at x1 (Omni 1.2 Flash is 24 — auto mode never
uses it). 50 free/day = 5 clips.** Auto mode parses the sheet header
before submitting and requires exactly 10; x2/x3/x4 multiply it
(x4 = 40) and are corrected to x1 or the run stops.

## What it does NOT do (honest list)
- **Joining is lossless-only.** Mismatched clips (different codec/
  resolution/fps/audio) refuse with the difference named — there is
  no transcode/re-encode fallback, no transitions, title card,
  captions burn-in, music or thumbnail (later rounds if wanted).
  Joining is uncompiled until CI and untested on the Oppo until
  Sheroz joins 2 real Flow downloads.
- No narration/captions (desktop version uses local models + FFmpeg;
  phone equivalents are a later round).
- Story quality is template-based, not Claude. Prompts are editable —
  improve any line before copying. Optional bring-your-own-key planning
  is a possible future, never required.

## Safety shape

- **Zero `uses-permission`s.** No INTERNET, no storage, no
  POST_NOTIFICATIONS (stop alerts are a toast + the in-app status line;
  a notification is attempted best-effort and may not display on
  Android 13+). The one sensitive surface is the optional accessibility
  service, restricted to the Flow app package only, acting only while
  a run is armed from inside FlowMobile.
- No WebView, no login screen — the app never sees or fills your
  Google password; a password field on screen is a hard stop.
- Exported surface: launcher activity + the accessibility service
  (exported only as Android requires, guarded by
  `BIND_ACCESSIBILITY_SERVICE` so only the system can bind it).
  No receiver, no exported arming intent. Backup disabled.

## Build (after Sheroz approves a GitHub push)

Java/Gradle cannot run on Spark's VM, so the APK builds on GitHub Actions
(`.github/workflows/build-apk.yml`, same pattern as PhonePilot):
push → workflow runs `tools/test_planner.py`, unit tests, and
`assembleDebug` → download `flowmobile-debug-apk` artifact.
Expected APK: small (no bundled models; framework-only UI), roughly
1–2 MB — exact size only known after the first CI build.

Local logic tests (no Gradle needed):

```
python3 tools/test_planner.py
```

## Exact Oppo setup + test steps (once you have the APK)

**Calibration status:** home, Loading, project tabs, Image composer,
Video composer (Veo 3.1 - Lite), settings sheet/model list (10 vs 24
credits, x1–x4, aspect), and the failed/refunded card are calibrated from
your 17 Dec screenshots/recordings. Remaining unknowns: submit arrow
description and the download path from a finished video card — the
first on-device run should be **1 shot only** on a throwaway account.

1. Install the APK, open FlowMobile.
2. Tap **Run self-test** → expect ✓ lines except the auto-service line,
   which should say "never seen alive" with the fix steps. Screenshot it.
3. Enable auto service: **Open Accessibility settings** in FlowMobile →
   Installed apps → **FlowMobile Auto** → turn ON → Allow.
   (By hand on Oppo/ColorOS: Settings → Additional settings →
   Accessibility → Installed apps → FlowMobile Auto. Some versions:
   Settings → System settings → Accessibility.)
   Play Protect may warn about accessibility / restricted settings —
   that warning is expected for this kind of app; if ColorOS blocks the
   toggle, tell Spark the exact message instead of forcing it.
4. Set FlowMobile battery to **Unrestricted** (Settings → Apps →
   FlowMobile → Battery), or ColorOS may kill the service mid-run.
5. Back in FlowMobile, **Run self-test** again → auto service line
   should now say alive with a heartbeat in seconds. Screenshot it.
6. Semi-auto test first (no credits): make the plan below, copy shot 1,
   confirm the Flow app opens and the prompt pastes.
7. Only then, if you accept the account risk on a throwaway account:
   sign into Flow with that account by hand, open a create/prompt
   screen, then in FlowMobile tap **Auto-run in Flow app**, read the
   dialog, arm it, and watch the first shot. Keep FlowMobile's
   **STOP AUTO-RUN** in mind; switching back to FlowMobile does not
   stop it, the STOP button does. Report the exact auto status text
   and any screenshot if it stops.
Plan used for the semi-auto test in step 6: topic
`a boy from a mountain village who wants to fly`; character
`12-year-old boy, red jacket, short black hair`; style
`cinematic, golden hour`. Check 5 shots and 50/50 credits, edit one
word in shot 1, copy + open Flow, paste, and **do not tap Generate**
unless you want to spend 10 credits. Back in FlowMobile, shot 1 should
say `copied`, and the plan should survive closing/reopening the app.
Also try importing any 2 gallery videos and sharing them in order.

## Untested on device (everything, until the steps above)

This source has **never run on a phone**, and Kotlin has **not been
compiled** here (no Gradle on Spark's VM; first compile is CI).
Verified here only: planner logic + static manifest/code/accessibility
audit (`python3 tools/test_planner.py`, 133 checks) and Kotlin unit
tests written for CI. Untested paths: first launch on ColorOS,
accessibility enablement + Play Protect behaviour, service heartbeat
and survival under ColorOS battery rules, home + New tap and Loading
wait, submit arrow contentDescription (geometry calibrated from
recordings, accessibility label still unknown), Video tab tap and
Veo 3.1 verification, settings-sheet open/select/close taps and
header parse, failed-card baseline/detection, prompt fill verification, arrow tap in
keyboard-open/closed layouts, Generating-card completion and download
path from a finished video card, clipboard behaviour, file-picker
import, share sheet, and save/load across restart.

## Next steps needed from Sheroz

1. **Push to GitHub for the APK build?** (new repo, e.g. `flow-mobile`
   — Spark's pick: new small repo). Nothing is pushed until he says so.
2. Then the Oppo test above, auto mode **1 shot first** on a throwaway
   account, and a screenshot of a finished video card's download path.
