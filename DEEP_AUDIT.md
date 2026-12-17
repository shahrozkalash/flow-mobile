# FlowMobile deep audit — v0.3.0 audited, fixes landed in v0.3.1

Date: 2026-12-17. Local only; nothing pushed, no sign-in, no credits.
Tests after fixes: **225 passed, 0 failed** (`python3 tools/test_planner.py`,
was 201). Kotlin still uncompiled (no Gradle/Java build on this VM),
nothing run on the Oppo, animate path still uncalibrated.

Method: full read of AutoRun.kt (731 lines) and
FlowAccessibilityService.kt (2,063 lines); script engine measured on
13 topics via the Python mirror (word counts, repetition, traps,
custom locks); grep for TODO/FIXME (none). One audit slice
(UX/Android-build detail) was lost to a safety-classifier removal of
a helper report and was not re-run; items depending only on that
slice are marked as such below rather than guessed.

## Verdict up front

- **1-shot Oppo test: GO, with eyes open** — after push/CI compile,
  throwaway account, continuity ON, expect it to stop safely at
  `image_done` (animate uncalibrated) or earlier with diagnostics.
  Credit worst case for that test is now bounded: image ≤10 (only if
  confirmed; default stops at >0), video exactly 10 if it gets there.
- **Full 5-shot movie trustworthy: NO, not yet.** Blockers: animate
  path uncalibrated (needs Sheroz screenshots), no character-reference
  anchor across the 5 first-frame images, script engine is 7 fixed
  stories (topic mostly discarded outside its kind), Kotlin never
  compiled, nothing device-tested (ColorOS accessibility survival,
  Play Protect, arrow geometry on the real screen).

---

## CRITICAL

### C1. Settings-verify cap made continuity shot 3 impossible — FIXED v0.3.1
`MAX_SETTINGS_VERIFICATIONS = 2` was per RUN, but animate resets
`settingsVerified=false` per shot, so each shot consumed one
verification; shot 3 hit `enterSettingsVerification` cap and stopped
(FlowAccessibilityService.kt animateStep/enterSettingsVerification).
Fix: budget resets per shot (animate + advance). Regression test added.

### C2. Animate could tap the Flow HOME "Animate photo" card — FIXED v0.3.1
`ANIMATE_LABELS` includes "animate photo", which is also a home-screen
card (NEVER_TAP_HOME_LABELS). If Flow returned home after the image,
the single exact-label candidate was the home card. Fix: home-screen
guard in animateStep stops visibly; never-tap-home labels filtered
from animate candidates (so "Animate photo" is never tapped anywhere —
safer, slightly fewer chances to find the real button; screenshot
calibration will tell us the real label).

### C3. STOP could be overwritten by a stale in-flight tick — FIXED v0.3.1
Service loads queue, user taps STOP (disarm saved), service then saves
its stale armed copy — run resurrected, taps continue. Fix:
`AutoRun.save` drops an armed write whose armedAt matches a disarmed
disk queue; `submitOnce` re-reads disk before the tap and aborts if
disarmed; `arm()` armedAt is strictly increasing.

### C4. Service restart silently resumed an armed run — FIXED v0.3.1
Queue persists; if ColorOS killed/restarted the service or the phone
rebooted, the run resumed tapping when Flow next appeared, unseen.
Fix: `onServiceConnected` disarms any armed queue with a visible
reason. Tapped flags already prevented double-submit; now no unseen
resume at all. Trade-off: enabling accessibility after arming
disarms — re-arm, reason is shown.

### C5. Script engine is 7 fixed stories; topic mostly discarded — OPEN (major work)
Measured on 13 topics: only 2/13 (monkey/market, boy/fly) match
subject+action+setting. 7 kinds × 5 beats = 35 beats, 35 dialogue
lines total. Same-kind scripts share 78–97% of lines (name-normalised);
horror-haveli vs Roman-Urdu topic: 97% identical. Examples: horror
haveli at night → morning tea drama; cricket final over → paper-plane
boy; robot learns to cook → robot climbs stairs ("cook" 0 times);
river dolphin → old man mending nets ("dolphin" 0 times); 144-word
topic → same paper-plane story. Needs: topic-slot injection
(subject/goal/setting/obstacle), new kinds (horror/romance/sports),
beat/dialogue variants per kind. Not a safe one-round local fix;
ranked as the top script-quality debt. Mitigation in v0.3.1: better
detection (below) so at least the nearest kind is chosen honestly.

### C6. No character-reference anchor — continuity is image-first but not anchored — OPEN (needs screenshots)
Each shot's first-frame image is generated independently from text;
there is no single character reference image reused/attached across
shots, and no last-frame chaining. Five independent Nano Banana
images of "the same character" will drift in face/clothes. The
IN/OUT text chain is verbatim (tested), but pixels are not anchored.
Fix needs Flow's attach/reference UI (composer "+" screenshot) and/or
animate-from-image calibration. Until then "strong continuity" =
stronger than text-only, not strong. README wording should stay
honest about this.

---

## MAJOR

### M1. 30-minute expiry could not fit a 5-shot continuity run — FIXED v0.3.1
Per shot worst case: image gen + 30s animate settle + settings +
video gen up to 5-min result timeout + 25–70s pacing ≈ 7 min;
5 shots > 30 min guaranteed expiry mid-film. Raised to 60 min
(arm dialog, status, README updated). STOP still instant.

### M2. Image credits had no cap when confirmed — FIXED v0.3.1
With "Allow image credits" ticked, a header of e.g. 24/image × 5 =
120 extra credits was possible. Now capped: ≤10 per image,
≤50 per run cumulative (`imageCreditsSpent` persisted, counted at
submit). Over cap = visible stop, nothing submitted.

### M3. Prompt-fill verification only checked the first 40 chars — FIXED v0.3.1
If Flow truncated a long prompt, dialogue/continuity at the end was
lost silently and the truncated prompt submitted. Now prefix +
suffix + ≥90% length must be present in the composer, both at fill
verification and at submit-time composer check. A truncating Flow
now causes a visible stop instead of a wrong generation.

### M4. Denylist false positives from our own prompt echo — FIXED v0.3.1
Deny check excluded only labels containing the prompt's first 30
chars. Flow echoing the prompt as a card title (dialogue containing
"buy"/"password"/"subscribe") would hard-stop the run. Now long
labels (>40 chars) that are literally part of the prompt are
excluded; short button labels never are, so a real paywall still
stops. Editable prompt box was already excluded.

### M5. Substring genre/kind detection — FIXED v0.3.1
"driver" matched "river" (bus driver → adventure), "caterpillar"/
"cathedral" matched "cat", "training" matched "train". Now
word-boundary matching (optional plural) in both planner.py and
Planner.kt; lexicon expanded (dolphin/fish/lion…, cricket/football/
sports genre, romance/strangers, haveli).

### M6. Roman Urdu topics silently fell back to drama — FIXED v0.3.1
"ek larka jo paharon mein rehta hai aur urhna chahta hai" produced
the tea drama. Added Roman-Urdu lexicon (larka/larki/pahar/urhna/
billi/bandar/gaon/mohabbat/bhoot/…) mapped before detection, both
mirrors. Urdu-script input still unhandled.

### M7. Custom character lock contradicted invented identity — PARTLY FIXED v0.3.1
Lock "Zara, 70-year-old woman, silver hijab" produced bible
"Ayan, about twelve… Look: Zara…" and male pronouns throughout;
female names (Nadia/Sana/Maryam) also got his/him beats. Fix: lock
name extracted and used, bible states lock wins, pronoun swap when
female cues present (lock or topic), applied to beats/dialogue/
camera/bible/logline. Remaining: beat actions still assume the
kind's protagonist (species/age in actions), other-character
pronouns still fixed per kind.

### M8. Editing a lock recast the whole story — FIXED v0.3.1
Seed included character+style, so red→blue jacket changed name/place.
Seed is now topic only (normalised). Note: this changes casting for
existing topics vs v0.3.0; sample scripts regenerated.

### M9. Video prompts exceeded their own 190-word cap; long locks blew past 377 — FIXED v0.3.1
Default-lock monkey prompts were 191–197 words; 143-word lock →
377–393. Extras (place/palette/prop/ambience) almost never fit
(0–3/60 measured). Fix: hard clamp (200 video / 180 image) dropping
droppable sentences first, negative prompt always kept; kind-specific
negatives (animal: extra legs/tail/human hands/face/species change;
scifi: human face on robot; horror: bright daylight). Cap raised
190→200 rather than truncating dialogue/end-frame. Extras starvation
remains a design weakness (continuity duplication eats the budget).

### M10. Result timeout falsely marked shot "generated" — FIXED v0.3.1
After 5 min without a finished cue, project status was set GENERATED
though outcome unknown. Now status untouched, stop reason says check
Flow. Also generating-gone completion now requires a project/composer
cue (Create/filter tabs/composer hint/download/result), so navigating
away inside Flow no longer counts as completion.

### M11. Failed-card baseline could be captured after image submit — FIXED v0.3.1
`captureFailedBaseline` ignored `imageTapped`; baseline for the video
stage could be taken from the composer (0) and a pre-existing failed
card then false-stopped the run. Guard added.

### M12. Bible contradicts beats (place/time/prop) — OPEN
Place/prop/palette rolled independently of fixed beats: robot bible
"rooftop with water tanks" vs stairwell shots; bible always
"morning" vs drama evening/horror night; "prop in ≥3 shots" false
for rolled props (folded letter once, paper map never; phone beats
with a cup as bible prop). Image prompts assert prop visible in
every shot regardless. Fix: derive bible from beat set / constrain
rolls; kind-specific time/light. Not done this round.

### M13. Animate step can still pick the wrong image — OPEN (needs screenshots)
Exact-label-or-stop prevents guessing, but if exactly one animate
option is visible for a *previous* shot's image, it will tap that.
No way to bind the button to this shot's image without calibrated
UI (card identity/order). 1-shot test is immune; 5-shot is not.

### M14. Completion proof is circumstantial — OPEN (needs device)
"sawGenerating then gone 10s" can also mean failure without refund
text, card scrolled off, or Flow UI change. No download automation
proof; download tap can hit a previous clip's button if exactly one
is visible. Device calibration + screenshot evidence needed.

### M15. Kotlin uncompiled; Python mirror is not proof — OPEN (needs push/CI)
225 tests are planner-logic + static string checks on Kotlin source.
They cannot catch Kotlin compile errors, API misuse, or runtime
behaviour. Planner.py/Planner.kt drift already existed (title casing,
seed encoding for emoji, template re-expansion); v0.3.1 edits were
mirrored by hand in both. Needs CI compile + a golden-output parity
test. First compile will likely surface errors; budget a fix round.

---

## MINOR

- Clipboard: paste fallback left prompt on clipboard — FIXED v0.3.1
  (cleared after paste). Prompt is not secret, but other apps could read it.
- Heartbeat proves the handler runs, not that Flow events arrive;
  status wording could still false-green if accessibility is enabled
  but Flow window never readable. Needs device evidence.
- `save()` commit() on main thread every poll (2s) + pacing countdown:
  fsync churn, possible jank on Oppo; not measured. Consider
  apply() for status-only writes, commit only for tap flags.
- Gesture tap fallback: `dispatchGesture` returning true means
  dispatched, not landed; counted as landed. Callback would prove it.
- Aspect "verified" if our tap was persisted, even if selected state
  never exposed/confirmed. Credit header=10 still gates the spend.
- Settings header-verified flag persists across sheet reopen within a
  verification; model could theoretically change between checks.
- Banned-word list bypassed by user lock text (lock passes through
  verbatim — by design, but bible then contains banned phrases).
- Title bugs ("The Bunch Of Small Bananas Tied Problem" in Python
  mirror; Kotlin differs), animal anatomy in beats (goat/cat "quick
  hands", banana-skin hat, default lock "same clothes/hairstyle"
  for animals), empty topic silently becomes tea drama with no
  signal, `SHOT_COUNT` decorative (5 hard-coded in beats/prompts).
- No progress notification while in Flow (toast + best-effort
  notification only, no POST_NOTIFICATIONS by design); clip joining
  still v2; no download-path automation. (Known, previously honest.)
- UX/Android-build detail slice lost (classifier removal, not
  re-run): rotation/process-death save-load, scroll length with
  ~1,400-word script, manifest/CI/signing specifics beyond what the
  parent task already states (uncompiled, no APK) are **not audited
  here** and should not be assumed checked.

## Credit-safety summary after fixes

- Video: header must read exactly 10, Veo + x1 + aspect verified,
  one persisted submit tap per shot, max 5 shots = 50. Omni never
  tapped; x2–x4 corrected or stop.
- Image: header read before submit; >0 stops unless confirmed;
  caps 10/image, 50/run even when confirmed.
- No auto-retry anywhere; tapped flags persisted before taps;
  STOP race closed; restart disarms; expiry 60 min.
- Remaining spend risks: Flow changing prices/labels (header gate
  catches price, label change causes stop), wrong-image animate
  (M13), user re-arming after a failed/refunded stop and paying again
  for a retry (their explicit choice, dialog says so).

## What remains before a full 5-shot movie is trustworthy

1. Sheroz screenshots: tap finished image card (options), tap
   composer "+" (attach/reference options). Calibrate animate +
   character-reference anchor (C6, M13).
2. Push approval → CI compile → fix first-compile errors → APK.
3. Oppo 1-shot test on throwaway account; collect diagnostics/
   screenshots from wherever it stops; calibrate arrow/settings/
   animate labels from evidence.
4. Script engine round: topic-slot injection + horror/romance/sports
   kinds + variants (C5), bible-from-beats (M12).
5. Then 5-shot test; only after that, clip joining/download path.

## Addendum: auto-run slice findings, second fix batch (same v0.3.1)

Fixed after the dedicated AutoRun/service audit reported:
- `findSubmit` now re-checks Omni/x2–x4/settingsVerified on the
  submit screen; settings re-verified every shot (advance resets).
- `save()` returns Boolean; submit verifies the tapped flag is
  actually on disk before tapping (disk-full double-spend closed).
- Gesture fallback and global Back only when Flow is the active
  window (split-screen/overlay tap-through closed).
- Wrong-project guard: fresh run inside an existing project stops
  unless "Use current project" was ticked when arming (new checkbox,
  default OFF; + New fresh project otherwise).
- Bare "new" label removed (+ New only); deny exemption covers all
  shots' prompts; stop reasons no longer embed raw screen labels.
- Image-sheet count fall-through closed; unexposed selected-state
  no longer dead-stops after the x1 tap (header is the cost proof).
- Sustained-gone (10s) completion for image/download branches;
  90s branch requires sawGenerating.
- Node collect depth/count capped; tick catches Throwable.
- Arm validation: duplicate shot indexes, >4000-char prompts refused.
- Sheet guard keyed on stage (imageTapped no longer blocks video
  settings verification).

Still open from that slice (needs screenshots/device or larger work):
- Exact-label taps not region-scoped (submit/animate/download/Create
  could match a same-labelled card button; wrong-image animate M13).
- Mode/model detection whole-window, not composer-scoped: a prior
  card mentioning Nano Banana/Veo can flip the verdict.
- Settings-sheet candidates searched whole-window; sheet-close
  geometric fallback could match the composer arrow region.
- Failed-card counting: no node dedup, baseline stale across project
  switch, scroll-off can mask a new failure.
- Re-arm has no submitted-shot memory: re-arming same plan after a
  timeout resubmits paid shots (user-visible choice, but no warning).
- Per-step clock bugs: image-sheet timeout from phase start, settings
  reopen shares 60s budget, Create near prompt deadline, 10s arrow
  settle; generating detection: any <100% label counts.
- Download tap advances immediately into any dialog it opened.
- Heartbeat = process alive only, green up to 60s after destroy;
  dispatched gesture cannot be recalled by STOP.
- Denylist false negatives: split-node phrases, "sign-in",
  "continue with google", OTP pads that are not password fields.
- Diagnostics may store short clickable labels (≤40 chars).

## Addendum 2026-12-17 — missing slice audited (UX / Android-build)

- CRITICAL, FIXED: PlannerTest asserted video prompts 110..190 words
  but v0.3.1 raised the clamp to 200 (measured 196/192 on a test
  topic), and CI ran tests+assemble in one step with upload gated on
  success — first push would likely have produced NO APK. Test bound
  now 110..200; CI builds/uploads the APK before running unit tests;
  debug keystore cached so later builds install over earlier ones
  (fresh-runner signing would have forced uninstall + data wipe).
  Python suite still 225 passed.
- MAJOR, open: rotation/process death loses unsaved topic/lock edits
  and backgrounding alone reverts them (onResume reload); armed
  checkbox flags not shown in status. Imported clip URIs never
  persisted/restored. STOP AUTO-RUN sits below the full script + five
  shot cards in one ScrollView — move to a fixed header. Whole-blob
  project save (apply()) can overwrite a shot status the service just
  marked generated, making it re-armable/re-spendable.
- MINOR, open: single-slot unversioned save, no app icon, no committed
  Gradle wrapper/.gitignore, self-test overwrites clipboard.
- Checked OK: manifest + accessibility declarations correct, zero
  permissions, package queries present, minSdk 26/target 34 fits the
  Oppo F17, AGP/Kotlin/Gradle/JDK set compatible.
