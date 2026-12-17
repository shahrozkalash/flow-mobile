# FlowMobile red team — v0.4.0 attacked, fixes in v0.4.1

Date: 2026-12-17. Local only; nothing pushed, no sign-in, no credits.
Tests after fixes: **283 passed, 0 failed** (`python3 tools/test_planner.py`, was 258).
Kotlin still uncompiled on this VM (hand-checked, brace/paren balanced).

Threat model: queue/save live in MODE_PRIVATE prefs, allowBackup=false,
no exported arm surface. Tampered-JSON attacks need root/debuggable
run-as/physical write (T-class); user/clock/stale-state attacks (U-class)
are reachable by Sheroz himself and were prioritised.

## Attack table

| Attack | Succeeded? | Severity | Fixed in v0.4.1? |
|---|---|---|---|
| Re-arm paid shots (timeout/restart/animate-stop → status still planned → double-pay) | Yes | High-U | Yes: submitted ledger + dialog warning + arm() refusal without explicit confirm |
| Arm while already armed resets tapped flags → resubmit in-flight shot | Yes | High-U | Yes: arm() refuses; UI checks first |
| Tap behind notification shade/permission dialog/split-screen (flowRoot returned any Flow window; ACTION_CLICK on covered nodes) | Yes | High | Yes: act only when Flow active or IME active; split-screen (<90%) stops; tapNode foreground check |
| Project named "Animate"/"Generate"/"Send" tapped as animate/submit (no region scoping) | Yes | High | Yes: animate rejected on project-list screens; exact submit region-scoped to composer band; size caps on all exact-label candidates |
| Home "Animate photo" slips never-tap filter (parent label blank) | Yes | High | Yes: "animate photo" removed from animate labels until calibrated |
| Sheet-close icon fallback taps composer submit arrow → unrecorded submit + double spend | Conditional | High | Yes: labelled X/Close only, else Back/stop |
| Disallowed topic/lock/edited prompt → Veo (minor+sexual, gore, self-harm, bomb; child+romance kind) | Yes | High | Yes: Planner.safetyRefusal gate at plan, copy, and arm; minors never romance kind; normal horror/adult romance passes |
| Denylist prompt-echo exemption (crafted prompt embeds exact paywall label) | Yes | High | Yes: exemption removed entirely |
| Tampered queue: 100 shots / far-future expiry / negative image ledger / done-stage tapped=false / settingsVerified forged / dup ids / huge prompts | Yes (T) | Med-T | Yes: load() validation disarms invalid armed queues visibly |
| Clock set backwards extends expiry/timeouts indefinitely | Yes | Med-U | Yes: monotonic elapsedRealtime deadline alongside wall expiry |
| STOP/disarm save failure → UI says stopped, disk stays armed, service keeps tapping | Yes | Med-U | Yes: in-memory kill switch + save-result verification + honest toast |
| Combined composer label "Veo · x4" evades exact-label bad-count check → 40 credits | Yes | Med-U | Yes: token parsing (xN, aspect) rechecked at submit, both stages |
| Image-stage stale flip (no submit recheck, dead x1 check) | Yes | Med-U | Yes: image branch mirrors video recheck + header cap/confirmed |
| Denylist evasion: split nodes, zero-width, homoglyphs, NBSP, Urdu/Hindi/Arabic, synonyms | Yes | Med | Yes: NFKC+confusable normalization, joined-label scan, localized+synonym phrases |
| Password field without flag/label (hint invisible, dual text/CD blindness) | Yes | Med-High | Yes: text+CD+hint labels; password/OTP hint detection |
| Whole-window mode detection (card "veo 3.1" confirms Video; "insomnia" = Omni) | Conditional | Med | Partly: Veo Lite-only + word-boundary Omni; composer-presence guard; full composer-region mode scoping still open |
| Geometric arrow = wrong icon (76% x, 25% width, fake anchors) | Conditional | Med-High | Partly: size caps + submit region; tighter arrow geometry still open |
| Search box filled as prompt box | Yes | Med | Yes: composer-cues guard before fill |
| Gesture fallback double-tap (click false-but-delivered) | Possible | Med-U | Yes: no gesture fallback for submit/settings/animate |
| Pre-tap flag saves unchecked (nav/settings/download re-tap on save failure) | Yes | Low-U | Yes for settings/animate/download/submit; nav taps remain |
| Fill paste-append doubled prompt | Possible | Low-U | Yes: clear before paste + exact-equality verify |
| Char-size bomb (100k lock → 101k prompts; 1M topic freezes UI) | Yes | Med | Yes: topic ≤280, locks ≤240, LengthFilters, control/bidi strip |
| Banned-phrase bypass (multi-word never removed; lock verbatim) | Yes | Low | Yes: phrase-level removal; locks capped/screened |
| STOP buried below script+shot cards | Yes | Med | Yes: sticky STOP bar at top |
| Heartbeat false-green (periodic, clock-back negative age) | Yes | Med | Yes: heartbeat = last successful tick, monotonic clock |
| Clip URIs never persisted + duplicates; unsaved edits wiped on resume; corrupt save errors forever; 10k-shot save OOM | Yes | Med | Yes: URI persist/dedupe/cap, dirty-edit preserve, quarantine, load validation, status merge |
| Clipboard leakage/destruction (self-test overwrites, no sensitive flag) | Yes | Low-Med | Yes: IS_SENSITIVE (API 33+), self-test restores prior clip |
| Notification lock-screen leakage | Partial | Low | Yes: VISIBILITY_SECRET |
| Tree truncation hides denylist (>4000 nodes) | Conditional | Med | Yes: truncation = visible stop |
| Header parse variants / conflicting headers | No (fail-closed) | — | Kept |
| Exported intent arming / backup / logs | No | — | Kept (no exported arm surface, allowBackup=false, no Log) |
| CI script injection | No | — | Kept; timeout+concurrency added |
| Debug APK debuggable + keystore in CI cache + unpinned actions/wrapper | Yes | Med | **Open** (see residual) |

## Residual risks (honest)
- **Account ban / ToS**: automating Flow may break Google's terms. Unchanged; throwaway account only.
- **Animate path uncalibrated**: exact-label-or-stop; needs Sheroz's finished-image + composer "+" screenshots. No character-reference anchor yet.
- **Kotlin uncompiled, nothing device-tested**: first compile is GitHub Actions CI after push approval; 1-shot Oppo test first.
- **Mode detection** still scans window labels (mitigated: Lite-only, word-boundary Omni, composer guard, settings header = 10 gate). Full composer-region scoping needs device calibration.
- **Geometric arrow** could still match a wrong icon if the real arrow is excluded and a lookalike is unique; duplicate candidates stop safely.
- **Build supply chain**: CI ships a debuggable debug APK, debug keystore cached (install-over convenience; debug keys are not secret but a cache-poisoned key could sign an install-over APK), actions pinned by major tag not SHA, wrapper generated in CI without checksum. Fix = signed release build with secret keystore + SHA pins before any public distribution.
- **Content gate** is keyword-based: determined euphemisms can pass; Veo's own filters are the backstop. It blocks clear cases without blocking normal horror/action/adult romance.
- Aspect flip between sheet-close and submit is checked only when an aspect token is visible in composer labels.
