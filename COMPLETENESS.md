# FlowMobile completeness analysis — v0.5.0 (2026-12-17)

Sheroz: "Analyze deep I don't think it's complete." **He is right.**

Judged against the real promise: **give only a topic → finished 40s film
saved in gallery, shareable, strong continuity, human detailed script,
free 50 credits/day, safe account.**

## Verdict

| | Score |
|---|---|
| **Complete today (v0.5.0, CI build #1 running)** | **~35%** |
| After v0.6.0 joining+gallery (spec as queued, if lossless join works on real Flow clips) | **~50%** |
| Honestly "complete" (v1.0 bar below) | needs device proof + continuity anchor + download matching + project library + signed release |

The code is deep where it is safe (script engine, credit guards, red-team
fixes, design system, 298 Python tests passing) and **unproven or missing
where it touches the real world**: no device run, no compiled APK verified
yet, animate path uncalibrated, no character-reference anchor, no joining,
no gallery save, single project only, and **zero films have ever been made
end to end**. A topic today produces an excellent plan and a guarded
auto-run attempt — not a finished film in the gallery.

## Stage scores

| # | Stage | Today | After v0.6.0 | Evidence / gap |
|---|---|---|---|---|
| 1 | Topic input | 65% | 65% | Topic + optional character/style locks, aspect 9:16/16:9 segmented (`MainActivity.buildHomeScreen`), idea chips, English + Roman-Urdu slot parsing (`Planner.URDU_MAP`, ~50 words). Missing: genre choice (auto-detected only), duration/shot-count choice (`Planner.SHOT_COUNT=5`, `SECONDS_PER_CLIP=8` hardcoded), film >40s / multi-day plan, Urdu-script input, character photo input. |
| 2 | Script quality | 60% | 60% | 10 kinds, slot-driven bible+beats+dialogue, banned AI clichés, variants + Another version, dialogue ≤16 words (`Planner.kt` 963 lines). Limits: offline template engine — pattern-built, repeats across similar topics; dialogue English only (no Urdu dialogue option); script/dialogue text is read-only in UI (only image/video prompts are `EditText` in `renderShots`); no single-shot rewrite, only whole-film reshuffle; invented names can clash with user lock. |
| 3 | Continuity | 35% | 35% | Character/style lock verbatim, bible, continuity OUT = next IN verbatim, image-first stages (`AutoRun.STAGE_IMAGE_PENDING→IMAGE_DONE→VIDEO_PENDING→VIDEO_DONE`). Missing: **no character-reference image reused across shots** (5 independent first-frame images), **animate path uncalibrated** (exact-label-or-stop; likely safe-stops at `image_done` on first run), no last-frame chaining, place/light drift unmeasured, voice continuity not locked in prompts beyond dialogue text. |
| 4 | Auto generation | 45% | 45% | Screenshot-calibrated cycle (+New→Loading→Create→Video verify→settings sheet Veo Lite/x1/aspect/header=10→fill→arrow), denylist, failed/refunded stop, submitted ledger, sticky STOP, download tap attempted only if exactly one Download label (`FlowAccessibilityService.waitResult`). Missing: **never run on a device**, Flow UI changes break labels, real credit balance unknown (meter tracks plan, not Flow account), no account-switch guidance in-app, bad-clip single-shot regenerate absent, download path from finished card unproven — user likely downloads each clip manually and must match clips to shot order by hand in the picker. |
| 5 | Joining / gallery | 10% | ~55% | Today: import ordered clip list + share set only; UI says so honestly (`renderClips`: "does not fake a join"). No `MediaMuxer`/`MediaStore` code exists. v0.6.0 spec (lossless concat, reorder, Movies/FlowMobile, share) closes the core, but spec gaps remain: transcode fallback for mismatched clips undecided, audio-sync proof absent, no transitions/crossfade, title card, captions burn-in, background music, cover/thumbnail, share presets. |
| 6 | Project management | 25% | 25% | One project in one SharedPreferences blob (`KEY_PROJECT`), save/load, clip URIs persisted with persistable permission, corrupt-save quarantine. Missing: film library, rename/delete/duplicate, export/backup project, resume a longer film across days (statuses/ledger help within the fixed 5 shots only), search/history. Making film #2 overwrites film #1's plan. |
| 7 | UX / design | 55% | 55% | Professional 5-screen design, filmstrip, credit meter, empty/error states, armed STOP banner, rotation state preserved. Missing: first-run onboarding, guided accessibility setup wizard (steps text only), notification permission never requested (no `POST_NOTIFICATIONS` in manifest — completion alerts likely suppressed on Android 13+), screen-off/locked behaviour: auto needs Flow full-screen in foreground, so phone must stay awake/unlocked for the whole run; battery/ColorOS kill behaviour unknown. |
| 8 | Safety / policy | 60% | 60% | Zero `uses-permission`s, accessibility locked to `com.google.android.apps.labs.whisk`, `allowBackup=false`, keyword content gate (`Planner.safetyRefusal`), credit caps. Residual: **account-ban/ToS risk is inherent** (throwaway account only), keyword gate bypassable by euphemism, debug-signed APK only, no signed release, Play Store accessibility-policy declaration not done (automation of another app is a hard Play review risk). |
| 9 | Quality gates | 20% | 25% | 298 Python tests pass; Kotlin unit tests exist for CI. But: Kotlin compile pending CI #1, zero device minutes, zero end-to-end films, Oppo ColorOS unknowns (accessibility kill, Play Protect, battery), no real Flow clip ever joined, no continuity measured on real output. |
| 10 | Vs reel / pro apps | 40% | 50% | Desktop flow-mcp reel: topic→research→story→image-first shots→generate→download→join, longer movies by waiting days. FlowMobile matches script/plan/credit shape, beats it on phone-native safety guards, loses on download/join (until v0.6), length, and proof. Vs Runway/Luma/CapCut: no timeline editing, captions, music, transitions, character reference, or library — acceptable for free-tier scope, but not "complete" by pro standards. |

## MUST-fix to honestly call it complete (ranked)

1. **Device proof, 1 shot** — install APK, self-test, accessibility on,
   1-shot auto on throwaway account; Sheroz screenshots: finished image
   card options + composer `+` attach options. *Needs Sheroz hand ~15 min;
   fix/calibrate 2–6 h.* Nothing else matters if this fails.
2. **Animate + character-reference anchor** — calibrate animate tap and
   reuse one character reference image across all 5 shots via `+` attach.
   *Needs screenshots above; 4–8 h.* This is the difference between
   "strong continuity" claimed and real.
3. **Download → shot matching** — prove download tap on a finished card;
   fallback guided checklist matching downloaded files to shots (time/name
   order), so joining never silently scrambles the film. *2–5 h after
   device proof.*
4. **Joining + gallery (v0.6.0, queued)** — plus decide transcode fallback
   when clips mismatch; prove audio sync on real Veo clips. *In progress;
   +4–10 h if transcode needed.*
5. **Bad-shot recovery** — regenerate one failed/ugly shot without
   re-paying for good shots; resume run after failure/refund. *3–5 h.*
6. **Real credit/account state** — in-app check/confirm of Flow balance
   and account before arming; day planner for films >5 shots. *2–4 h.*
7. **Project library** — multiple films, rename/delete/duplicate,
   export/import project, multi-day longer films (variable shot count).
   *6–12 h.*
8. **Onboarding + setup wizard + notifications** — first-run guide,
   accessibility enablement hand-holding, `POST_NOTIFICATIONS` request,
   keep-awake guidance during auto. *3–6 h.*
9. **Script editing** — edit dialogue/story lines, rewrite single shot,
   Urdu dialogue option, genre/duration pickers. *4–8 h.*
10. **Signed release + distribution decision** — release keystore,
    versioned releases, Play policy call (likely direct APK only).
    *2–4 h.*

## Nice-to-have (after MUST list)

Transitions/crossfade, captions burn-in from dialogue, title card,
cover/thumbnail picker, background music (free/local files only),
voice-continuity prompt lock, share presets (WhatsApp/YouTube Shorts),
film templates, last-frame chaining, per-shot seed lock.

## Roadmap

- **v0.6.0** (queued): joining + gallery save + share. → ~50%
- **v0.7.0** "proven": device-calibrated animate + character reference
  anchor + download matching + bad-shot regenerate + onboarding/notifications.
  Gate: one real 40s film, topic→gallery, on Sheroz's Oppo. → ~70%
- **v0.8.0** "library": multi-film projects, variable length/multi-day,
  script/dialogue editing, Urdu dialogue, genre/duration choice. → ~85%
- **v1.0.0** "complete": signed release, captions/title/cover basics,
  3 end-to-end films proven on device, honest store/direct distribution.
  → 100% of the stated promise (not of Runway/CapCut).

## Blunt bottom line

FlowMobile today is a **well-guarded, well-designed plan-and-auto-attempt
app**, roughly one-third of the promised product. The missing two-thirds
are not polish — they are the last mile (animate, download, join, gallery),
the proof (device, real film), and the library around it. v0.6.0 closes
the join/gallery slice only. Do not call it complete before v0.7's
device-proven end-to-end film.
