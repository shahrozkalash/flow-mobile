# FlowMobile design — deep analysis + professional redesign (v0.5.0)

Sheroz: "Work on design, make deep analysis build professional design."
Local only. No new dependencies: Android framework views +
GradientDrawable + vector drawable XML only, minSdk 26.

## 1. Deep analysis of the v0.4.1 UI

The old UI was one 839-line programmatic `MainActivity`: a single
vertical scroll, default Material-light widgets, one sticky STOP bar
bolted on top by the red-team round. Functionally complete, visually
a settings form. Measured/observed weaknesses:

### Architecture / hierarchy
1. **One endless scroll for six jobs.** Topic entry, a ~1,400-word
   script, 5 shot cards with 10 prompt editors, auto-run arming,
   clips, save/self-test all stacked. Reaching STOP-adjacent controls
   or the self-test meant scrolling past the whole film. Nothing is
   reachable in ≤2 taps except the top.
2. **No first-glance identity.** First screen = a 22sp label, a wall
   of explanatory paragraph, then form fields. It reads as a debug
   tool, not a film studio. No hero, no stage, no film object.
3. **Everything same weight.** "Make plan", "Copy script", "STOP
   AUTO-RUN" and "Refresh status" were identical default buttons.
   The one irreversible-feeling action (arm) and the one emergency
   action (STOP) did not dominate; trivia did not recede.
4. **Numbered sections (1)…6) leaked implementation order**, not the
   user's mental model (idea → script → shots → generate → finish).

### Discoverability / state
5. **Shot status invisible at a glance.** Status was a button label
   inside each card; no filmstrip, no progress summary, no colour.
   "Where is my film?" required reading five cards.
6. **Credits buried in prose.** 50/day, 10/clip appeared inside
   paragraphs and the arm dialog — never as a meter the eye can
   check before spending.
7. **Auto-run readiness opaque.** Accessibility alive/dead, armed/
   idle, continuity on/off were sentences in a status blob, not a
   checklist with pass/fail states.
8. **Empty states were sentences**, not designed states: "No plan
   yet…" in body text, same style as real content.

### Typography / readability
9. **Script set like a log file**: default font, 15–16sp, no line
   spacing, dialogue indistinguishable from action, bible merged
   into the script blob. A 1,400-word read with no typographic help.
10. **No type scale**: 22/18/16/15sp ad hoc, padding in raw pixels
    (40px ≈ 15dp on the Oppo, varies by density), no spacing system.

### Touch / ergonomics (Oppo F17, ~360dp wide)
11. Default buttons ~36–48dp tall, full-width stacks: many
    near-identical targets, mis-tap risk between Copy and STOP
    neighbours in the auto section.
12. Aspect was a tap-to-toggle button whose label changed — state
    hidden in a sentence, not a segmented control showing both.
13. Rotation lost unsaved topic/lock edits and scroll position
    (audit major); font-scale could clip fixed layouts.

### Safety UX
14. STOP was sticky (red-team fix) but visually identical to other
    buttons and present even when idle — alarm fatigue; when armed
    and on another part of the scroll there was no armed banner.
15. Errors: red text at the very top of the scroll — if you were
    deep in shot 4, an error was off-screen (toast only).

## 2. Design principles (professional film/AI apps)

Principles only, no copied assets/layouts: Flow/Runway/Luma put the
film object first (hero/stage dominates, chrome recedes); CapCut
puts tools in a labelled bottom bar, every tool named, ≤2 taps;
all three use a dark stage so generated media pops, one accent
colour for "do this next", status colour only for state, and
progress as a visual strip (timeline/filmstrip), not prose.

FlowMobile identity (own, separate from Sheroz's other projects):
**cinematic film studio** — dark charcoal/black surfaces, silver
text, electric blue accent only, amber reserved for credit/warning,
red only for STOP/danger, green only for done/alive.

Rules:
- First glance = film, not form. Hero card is the stage.
- One primary action per screen, blue, full-width, 56dp.
- Every function named and reachable in ≤2 taps (bottom nav).
- No fake tiles: every control does its named job today.
- State is colour + label, never colour alone.
- Errors are a red card pinned under the header on every screen.
- STOP: huge on Auto screen; while armed, a red banner with STOP
  rides above every screen. Idle = no alarm chrome.

## 3. Design system tokens

### Colour
| Token | Value | Use |
|---|---|---|
| bg | #0B0D10 | app background (near-black charcoal) |
| surface | #15181D | cards |
| surfaceRaised | #1D2129 | hero, inputs, nav |
| stroke | #2A2F3A | hairline card borders |
| silver | #E8EBF0 | primary text |
| silverDim | #9AA3B2 | secondary text |
| silverFaint | #646E7E | captions, placeholders |
| accent | #2E7CF6 | electric blue: primary action, selected |
| accentSoft | #16345E | selected pill/chip fill |
| amber | #F5B544 | credits + warnings only |
| red | #E5484D | STOP/danger only |
| green | #3FB68B | done / service alive only |

### Type scale (sp, system sans; script in serif for screenplay feel)
Display 28 bold · Title 20 bold · Headline 17 semibold ·
Body 15 · BodySmall 13.5 · Caption 12 · Script 15.5 serif/1.45 line.
All text `sp`, no fixed-height text containers (font-scale safe).

### Spacing / shape
4/8/12/16/24dp grid; screen padding 16dp; card padding 16dp;
card radius 16dp, hero 20dp, pill 999dp, input 12dp, button 14dp;
hairline 1dp stroke instead of heavy shadows (flat dark UI);
touch targets ≥48dp, primary 56dp, nav items 56dp.

### Components
- **Card**: surface fill, 1dp stroke, 16dp radius, 16dp padding.
- **Hero card**: raised surface, blue left rule, film title display
  type, logline, meta chips (genre · aspect · 40s · 50 credits).
- **Credit meter**: 5 segments (one per clip), amber fill = clips
  planned/remaining, label "50 free credits today · 5 clips × 10".
- **Idea chips**: pill, stroke, tap fills topic (real function).
- **Segmented control**: 9:16 | 16:9, selected = blue pill.
- **Input**: raised fill, stroke, 12dp radius, silver text,
  faint hint, label above in caption caps.
- **Primary button**: blue fill, white bold 16sp, 56dp.
- **Secondary button**: surface + stroke, silver text, 48dp.
- **Danger/STOP**: red fill, white bold, 56dp, always labelled.
- **Status pill**: dot + label; planned grey, copied blue,
  generated green, downloaded green-outline, failed red,
  image-stage amber.
- **Filmstrip**: 5 frames in a row, frame number + beat initial,
  border colour = status; tap scrolls/highlights the shot card
  (opens Shots screen; honest, no fake preview image).
- **Toggle row**: label + explanation + Switch (blue when on).
- **Checklist row**: ✓ green / ✗ red / • grey + label + fix action.
- **Bottom nav**: 5 items, vector icon + label, selected = blue
  pill behind icon+label; content descriptions on every item.
- **Error card**: red-tinted fill, red stroke, pinned visible.
- **Empty state**: dashed-feel card, plain words, one action button
  that goes to the screen that fixes it.

Icons: hand-drawn vector paths (home, script, filmstrip, bolt,
more, stop-square, copy, play, check, alert) — 24dp, 2dp stroke
style, tinted silver/blue by state. No emoji as UI icons.

## 4. Information architecture (5 screens, bottom nav)

- **Home** — dashboard: wordmark, hero (current film or
  "Make a 40-second film"), credit meter, composer (topic /
  character lock / style lock / aspect segmented / genre auto-note),
  idea chips, big "Write my film", continue card when a plan exists.
- **Script** — bible card (title, logline, character, place, prop,
  theme rows), full script in serif with dialogue lines emphasised,
  Another version + Copy full script.
- **Shots** — filmstrip timeline, semi-auto guidance, 5 shot cards
  (number, beat, status pill + cycle, continuity in→out, dialogue,
  expandable image/video prompts, Copy image prompt,
  Copy video prompt + open Flow).
- **Auto** — continuity explainer card, arm checklist (plan ready,
  Flow app installed, accessibility alive + setup button, credits
  math, account-risk warning), toggles (continuity, image credits,
  use current project), big Arm, live status/diagnostics,
  prominent STOP always visible on this screen.
- **More** — clips import/share + ordered list, save/load project,
  self-test + results, accessibility setup steps, safety/credits
  explainer, about/version.

Armed state: red mini-banner ("AUTO-RUN ARMED — shot n of 5" +
STOP button) above every screen; error card likewise pinned.

## 5. Ergonomics / accessibility
360dp-first: single column, 16dp margins, chips wrap in rows of
two/three; landscape: same column scrolls, nav stays pinned;
rotation/process-death: screen + topic/locks/aspect/toggles/
expanded shots saved in instance state; content descriptions on
nav, filmstrip frames, icon buttons; contrast: silver on charcoal
≈ 13:1, dim silver ≈ 7:1, blue on charcoal for large/bold only,
white on blue ≈ 4.6:1.

## 6. Honest limits
Kotlin still uncompiled on this VM (first compile = CI after push
approval); no device screenshot until APK on the Oppo;
`design-preview.html` mirrors tokens/layout for judgement, it is
not the app. Animate path + character-reference anchor still
uncalibrated (awaiting Sheroz's Flow screenshots) — design does
not fake those states.
