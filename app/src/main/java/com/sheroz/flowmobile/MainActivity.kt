package com.sheroz.flowmobile

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Build
import android.os.Looper
import android.os.PersistableBundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * FlowMobile v0.6.2 — clip joining + gallery save (see README).
 * Five bottom-nav screens: Home / Script / Shots / Auto / More.
 * More hosts the Clips/Join studio: import up to 5 downloaded clips,
 * reorder, join losslessly into one MP4, save to Movies/FlowMobile.
 * Cinematic film-studio identity: dark charcoal, silver, electric
 * blue accent only, amber for credits/warnings, red only STOP.
 *
 * Red-team rules baked in (unchanged):
 *  - No INTERNET permission, no WebView.
 *  - The app never sees, asks for, or fills a Google password.
 *  - Semi-auto path unchanged: copy prompt, open Flow, user taps the submit arrow.
 *  - Full-auto is OFF by default and can only be armed here, after a
 *    confirmation naming the credit cost and the account risk. No other
 *    app can arm it (no exported arming surface). The accessibility
 *    service is restricted to the official Flow app package only and
 *    disarms itself on sign-in/captcha/payment/permission/error screens.
 *  - Sticky STOP bar: while armed, a red banner with STOP rides above
 *    every screen; the Auto screen always shows a prominent STOP.
 *  - Every failure is shown in the pinned red error card, never silent.
 */
class MainActivity : Activity() {

    // Home composer
    private lateinit var topicInput: EditText
    private lateinit var characterInput: EditText
    private lateinit var styleInput: EditText
    private lateinit var seg916: TextView
    private lateinit var seg169: TextView
    private lateinit var heroBox: LinearLayout
    private lateinit var creditBox: LinearLayout
    private lateinit var continueBox: LinearLayout
    private lateinit var genreNote: TextView

    // Script / Shots
    private lateinit var bibleBox: LinearLayout
    private lateinit var scriptBox: LinearLayout
    private lateinit var filmstripBox: LinearLayout
    private lateinit var shotsBox: LinearLayout
    private lateinit var shotsEmptyBox: LinearLayout

    // Auto
    private lateinit var continuityCheck: Switch
    private lateinit var imageCreditsCheck: Switch
    private lateinit var currentProjectCheck: Switch
    private var armShotCount = 1
    private val armShotChips = mutableListOf<TextView>()
    private lateinit var autoChecklistBox: LinearLayout
    private lateinit var autoStatusView: TextView

    // More / Clips-Join studio
    private lateinit var clipsBox: LinearLayout
    private lateinit var joinStatusView: TextView
    private lateinit var joinProgress: ProgressBar
    private lateinit var selfTestView: TextView

    // Chrome
    private lateinit var errorCard: LinearLayout
    private lateinit var errorView: TextView
    private lateinit var armedBanner: LinearLayout
    private lateinit var armedText: TextView
    private val screens = mutableListOf<ScrollView>()
    private val navItems = mutableListOf<LinearLayout>()
    private var currentScreen = SCREEN_HOME

    private val uiHandler = Handler(Looper.getMainLooper())
    private val autoStatusRefresher = object : Runnable {
        override fun run() {
            refreshAutoStatus()
            uiHandler.postDelayed(this, 2_000L)
        }
    }

    private var aspect = "9:16"
    private var lastLoadedHash: Int = 0
    private var project: ProjectPlan? = null
    private val clipUris = mutableListOf<Uri>()
    private val clipNames = mutableListOf<String>()
    private val clipSpecs = mutableListOf<Joiner.ClipSpec?>()
    private val clipProbeErrors = mutableMapOf<Uri, String>()
    // Join state lives in the companion so rotation/backgrounding
    // cannot start a second join over the first. Cancel is separate
    // from running: tapping Cancel must not instantly re-enable Join
    // while the old thread is still writing (double-join race).
    private val joining get() = JOINING
    private val joinCancel get() = JOIN_CANCEL
    private val savingFilm get() = SAVING_FILM
    private var joinedFile: File? = null
    private var joinedDurationUs: Long = 0L
    private var savedFilmUri: Uri? = null
    private var savedFilmLocation: String = ""
    private val promptEditors = mutableListOf<Pair<EditText, EditText>>() // image, video per shot
    private val statusPills = mutableListOf<TextView>()
    private val expandedShots = mutableSetOf(1)

    companion object {
        val JOINING = AtomicBoolean(false)
        val JOIN_CANCEL = AtomicBoolean(false)
        val SAVING_FILM = AtomicBoolean(false)
        const val FLOW_URL = "https://flow.google.com/"
        const val FLOW_APP_PACKAGE = "com.google.android.apps.labs.whisk"
        const val PREFS = "flowmobile"
        const val KEY_PROJECT = "project_json"
        const val KEY_CLIPS = "clips_json"
        const val KEY_JOINED_NAME = "joined_name"
        const val KEY_JOINED_DURATION = "joined_duration_us"
        const val KEY_SAVED_URI = "saved_film_uri"
        const val KEY_SAVED_LOCATION = "saved_film_location"
        const val REQ_IMPORT = 41
        const val SCREEN_HOME = 0
        const val SCREEN_SCRIPT = 1
        const val SCREEN_SHOTS = 2
        const val SCREEN_AUTO = 3
        const val SCREEN_MORE = 4
        // Rotation / process-death state keys (audit: rotation lost edits)
        const val STATE_SCREEN = "ui_screen"
        const val STATE_TOPIC = "ui_topic"
        const val STATE_CHARACTER = "ui_character"
        const val STATE_STYLE = "ui_style"
        const val STATE_ASPECT = "ui_aspect"
        const val STATE_CONTINUITY = "ui_continuity"
        const val STATE_IMAGE_CREDITS = "ui_image_credits"
        const val STATE_CURRENT_PROJECT = "ui_current_project"
        const val STATE_ARM_SHOTS = "ui_arm_shots"
        const val STATE_EXPANDED = "ui_expanded_shots"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Design.BG
        window.navigationBarColor = Design.BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.BG)
        }

        // Sticky STOP bar (red team: STOP was buried below the full
        // script + 5 shot cards in one ScrollView). Now: while armed,
        // this red banner rides above EVERY screen; idle, it is gone
        // so there is no alarm fatigue.
        armedBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Design.bg(this@MainActivity, Design.RED_SOFT, 0, Design.RED)
            val p = Design.dp(this@MainActivity, Design.SP_M)
            setPadding(p, Design.dp(this@MainActivity, Design.SP_S),
                p, Design.dp(this@MainActivity, Design.SP_S))
            visibility = View.GONE
            layoutParams = Design.matchWrap()
        }
        armedText = Design.text(this, "AUTO-RUN ARMED", 14f, Design.SILVER, bold = true)
            .apply {
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        armedBanner.addView(armedText)
        armedBanner.addView(Button(this).apply {
            text = "STOP AUTO-RUN"
            textSize = 15f
            setTextColor(Design.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAllCaps = false
            background = Design.bg(this@MainActivity, Design.RED, Design.R_BUTTON)
            minHeight = Design.dp(this@MainActivity, 48)
            minimumHeight = Design.dp(this@MainActivity, 48)
            stateListAnimator = null
            contentDescription = "Stop auto-run now"
            setOnClickListener { stopAutoRun() }
        })
        root.addView(armedBanner)

        // Pinned error card: visible on every screen, never off-scroll.
        errorCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Design.bg(this@MainActivity, Design.RED_SOFT, 0, Design.RED)
            val p = Design.dp(this@MainActivity, Design.SP_L)
            setPadding(p, Design.dp(this@MainActivity, Design.SP_M),
                p, Design.dp(this@MainActivity, Design.SP_M))
            visibility = View.GONE
            layoutParams = Design.matchWrap()
        }
        errorCard.addView(Design.icon(this, R.drawable.ic_alert, Design.RED, 22))
        errorView = Design.text(this, "", 14.5f, Design.SILVER).apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = Design.dp(this@MainActivity, Design.SP_M)
            }
        }
        errorCard.addView(errorView)
        root.addView(errorCard)

        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        screens.add(buildHomeScreen())
        screens.add(buildScriptScreen())
        screens.add(buildShotsScreen())
        screens.add(buildAutoScreen())
        screens.add(buildMoreScreen())
        screens.forEach { content.addView(it) }
        root.addView(content)
        root.addView(buildBottomNav())
        setContentView(root)

        // Restore rotation/process-death state BEFORE loading the saved
        // project, so unsaved composer edits win over the save.
        if (savedInstanceState != null) {
            currentScreen = savedInstanceState.getInt(STATE_SCREEN, SCREEN_HOME)
                .coerceIn(SCREEN_HOME, SCREEN_MORE)
            topicInput.setText(savedInstanceState.getString(STATE_TOPIC, ""))
            characterInput.setText(savedInstanceState.getString(STATE_CHARACTER, ""))
            styleInput.setText(savedInstanceState.getString(STATE_STYLE, ""))
            aspect = if (savedInstanceState.getString(STATE_ASPECT) == "16:9")
                "16:9" else "9:16"
            continuityCheck.isChecked =
                savedInstanceState.getBoolean(STATE_CONTINUITY, true)
            imageCreditsCheck.isChecked =
                savedInstanceState.getBoolean(STATE_IMAGE_CREDITS, false)
            currentProjectCheck.isChecked =
                savedInstanceState.getBoolean(STATE_CURRENT_PROJECT, false)
            armShotCount = savedInstanceState.getInt(STATE_ARM_SHOTS, 1).coerceIn(1, 5)
            updateArmShotChips()
            savedInstanceState.getIntArray(STATE_EXPANDED)?.let {
                expandedShots.clear(); expandedShots.addAll(it.toList())
            }
        }
        updateSegmented()
        loadClips()
        loadProject(silentIfNone = true)
        renderAll()
        showScreen(currentScreen)
        refreshAutoStatus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCREEN, currentScreen)
        if (::topicInput.isInitialized) {
            outState.putString(STATE_TOPIC, topicInput.text.toString())
            outState.putString(STATE_CHARACTER, characterInput.text.toString())
            outState.putString(STATE_STYLE, styleInput.text.toString())
        }
        outState.putString(STATE_ASPECT, aspect)
        if (::continuityCheck.isInitialized) {
            outState.putBoolean(STATE_CONTINUITY, continuityCheck.isChecked)
            outState.putBoolean(STATE_IMAGE_CREDITS, imageCreditsCheck.isChecked)
            outState.putBoolean(STATE_CURRENT_PROJECT, currentProjectCheck.isChecked)
            outState.putInt(STATE_ARM_SHOTS, armShotCount)
        }
        outState.putIntArray(STATE_EXPANDED, expandedShots.toIntArray())
    }

    override fun onResume() {
        super.onResume()
        // Reload so shot statuses marked by the auto service show up here
        // instead of being overwritten by this screen's older copy.
        loadProject(silentIfNone = true)
        // A join that finished while rotated/backgrounded lands here.
        if (joinedFile == null) { restoreJoinedState(); renderClips() }
        refreshAutoStatus()
        uiHandler.removeCallbacks(autoStatusRefresher)
        uiHandler.postDelayed(autoStatusRefresher, 2_000L)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(autoStatusRefresher)
        if (project != null) saveProject(showOk = false)
        super.onPause()
    }

    // --- chrome: bottom nav + screen switching ---

    private fun screenScroll(): Pair<ScrollView, LinearLayout> {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Design.dp(this@MainActivity, Design.SP_L)
            setPadding(p, p, p, Design.dp(this@MainActivity, Design.SP_XL))
            layoutParams = Design.matchWrap()
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Design.BG)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
            addView(column)
        }
        return scroll to column
    }

    private fun buildBottomNav(): LinearLayout {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Design.SURFACE)
            setPadding(Design.dp(this@MainActivity, Design.SP_S),
                Design.dp(this@MainActivity, Design.SP_S),
                Design.dp(this@MainActivity, Design.SP_S),
                Design.dp(this@MainActivity, Design.SP_M))
            layoutParams = Design.matchWrap()
        }
        val items = listOf(
            Triple("Home", R.drawable.ic_home, SCREEN_HOME),
            Triple("Script", R.drawable.ic_script, SCREEN_SCRIPT),
            Triple("Shots", R.drawable.ic_film, SCREEN_SHOTS),
            Triple("Auto", R.drawable.ic_bolt, SCREEN_AUTO),
            Triple("More", R.drawable.ic_more, SCREEN_MORE)
        )
        items.forEach { (label, iconRes, index) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = Design.dp(this@MainActivity, 56)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                contentDescription = "$label screen"
                isClickable = true
                isFocusable = true
                setOnClickListener { showScreen(index) }
            }
            item.addView(Design.icon(this, iconRes, Design.SILVER_DIM, 24))
            item.addView(Design.text(this, label, 11.5f, Design.SILVER_DIM, bold = true)
                .apply {
                    gravity = Gravity.CENTER
                    layoutParams = Design.wrapWrap()
                })
            navItems.add(item)
            nav.addView(item)
        }
        return nav
    }

    private fun showScreen(index: Int) {
        currentScreen = index
        screens.forEachIndexed { i, s ->
            s.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        navItems.forEachIndexed { i, item ->
            val selected = i == index
            item.background = if (selected)
                Design.pillBg(this, Design.ACCENT_SOFT) else null
            val icon = item.getChildAt(0) as? android.widget.ImageView
            icon?.imageTintList = ColorStateList.valueOf(
                if (selected) Design.ACCENT else Design.SILVER_DIM)
            val label = item.getChildAt(1) as? TextView
            label?.setTextColor(if (selected) Design.SILVER else Design.SILVER_DIM)
            item.contentDescription = (label?.text?.toString() ?: "") + " screen" +
                if (selected) ", selected" else ""
        }
        if (index == SCREEN_AUTO) refreshAutoStatus()
    }

    private fun showError(msg: String) {
        errorView.text = msg
        errorCard.visibility = View.VISIBLE
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
    private fun clearError() {
        errorView.text = ""
        errorCard.visibility = View.GONE
    }

    // --- Home (dashboard) ---

    private fun buildHomeScreen(): ScrollView {
        val (scroll, col) = screenScroll()

        val header = Design.row(this)
        header.addView(Design.icon(this, R.drawable.ic_clapper, Design.ACCENT, 30))
        header.addView(Design.text(this, "  FlowMobile", 22f, Design.SILVER, bold = true)
            .apply { layoutParams = Design.wrapWrap() })
        header.addView(Design.text(this, "  FILM STUDIO", 11f, Design.SILVER_FAINT,
            bold = true).apply {
            letterSpacing = 0.14f
            layoutParams = Design.wrapWrap()
        })
        col.addView(header)
        col.addView(Design.spacer(this, Design.SP_L))

        heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(heroBox)
        col.addView(Design.spacer(this, Design.SP_M))

        creditBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(creditBox)
        col.addView(Design.spacer(this, Design.SP_XL))

        col.addView(Design.sectionLabel(this, "New film"))
        col.addView(Design.spacer(this, Design.SP_S))
        val composer = Design.card(this)
        composer.addView(Design.caption(this, "MOVIE TOPIC"))
        composer.addView(Design.spacer(this, Design.SP_XS))
        topicInput = Design.input(this,
            "e.g. a boy from a mountain village who wants to fly", multi = true)
        composer.addView(topicInput)
        composer.addView(Design.spacer(this, Design.SP_M))
        composer.addView(Design.caption(this, "CHARACTER LOCK — SAME IN EVERY SHOT"))
        composer.addView(Design.spacer(this, Design.SP_XS))
        characterInput = Design.input(this,
            "e.g. 12-year-old boy, red jacket, short black hair")
        composer.addView(characterInput)
        composer.addView(Design.spacer(this, Design.SP_M))
        composer.addView(Design.caption(this, "STYLE LOCK"))
        composer.addView(Design.spacer(this, Design.SP_XS))
        styleInput = Design.input(this, "e.g. cinematic, golden hour, realistic")
        composer.addView(styleInput)
        composer.addView(Design.spacer(this, Design.SP_M))
        composer.addView(Design.caption(this, "ASPECT"))
        composer.addView(Design.spacer(this, Design.SP_XS))
        val seg = Design.row(this).apply {
            background = Design.bg(this@MainActivity, Design.RAISED,
                Design.R_INPUT, Design.STROKE)
            val p = Design.dp(this@MainActivity, Design.SP_XS)
            setPadding(p, p, p, p)
        }
        seg916 = Design.chip(this, "9:16  Vertical", selected = true) {
            aspect = "9:16"; updateSegmented()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            contentDescription = "Aspect 9:16 vertical"
        }
        seg169 = Design.chip(this, "16:9  Wide", selected = false) {
            aspect = "16:9"; updateSegmented()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            contentDescription = "Aspect 16:9 wide"
        }
        seg.addView(seg916); seg.addView(seg169)
        composer.addView(seg)
        composer.addView(Design.spacer(this, Design.SP_S))
        genreNote = Design.body(this, "Genre is picked automatically from your topic.",
            Design.SILVER_FAINT)
        composer.addView(genreNote)
        col.addView(composer)
        col.addView(Design.spacer(this, Design.SP_M))

        col.addView(Design.sectionLabel(this, "Start from an idea"))
        col.addView(Design.spacer(this, Design.SP_S))
        val ideas = listOf(
            "Monkey steals a phone" to
                "a monkey who steals a phone in a busy market",
            "Haunted haveli" to
                "a girl hears footsteps upstairs in a haunted haveli at night",
            "Cricket final" to
                "a boy bats in the last over of a cricket final",
            "Robot cook" to
                "a small robot learns to cook a proper meal in a kitchen",
            "Mountain boy" to
                "a boy from a mountain village who wants to fly"
        )
        var ideaRow: LinearLayout? = null
        ideas.forEachIndexed { i, (label, topic) ->
            if (i % 2 == 0) {
                ideaRow = Design.row(this)
                col.addView(ideaRow)
                col.addView(Design.spacer(this, Design.SP_S))
            }
            val chip = Design.chip(this, label) {
                topicInput.setText(topic)
                clearError()
                Toast.makeText(this, "Topic filled — tap Write my film",
                    Toast.LENGTH_SHORT).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i % 2 == 0) rightMargin = Design.dp(this@MainActivity, Design.SP_S)
                }
            }
            ideaRow?.addView(chip)
        }
        col.addView(Design.spacer(this, Design.SP_S))
        col.addView(Design.primaryButton(this, "Write my film") {
            if (makePlan()) showScreen(SCREEN_SCRIPT)
        })
        col.addView(Design.spacer(this, Design.SP_S))
        col.addView(Design.body(this,
            "Offline and free. Detailed human-style script, story bible, " +
            "dialogue and continuity for 5 shots — no password ever asked.",
            Design.SILVER_FAINT))

        continueBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(continueBox)
        return scroll
    }

    private fun updateSegmented() {
        if (!::seg916.isInitialized) return
        listOf(seg916 to "9:16", seg169 to "16:9").forEach { (chip, value) ->
            val selected = aspect == value
            chip.background = Design.pillBg(this,
                if (selected) Design.ACCENT else Design.RAISED,
                if (selected) null else Design.STROKE)
            chip.setTextColor(if (selected) Design.WHITE else Design.SILVER)
        }
    }

    private fun renderHero() {
        if (!::heroBox.isInitialized) return
        heroBox.removeAllViews()
        val p = project
        val hero = Design.card(this, raised = true)
        if (p == null) {
            hero.addView(Design.caption(this, "YOUR NEXT FILM", Design.ACCENT))
            hero.addView(Design.spacer(this, Design.SP_S))
            hero.addView(Design.display(this, "Make a 40-second film"))
            hero.addView(Design.spacer(this, Design.SP_S))
            hero.addView(Design.body(this,
                "One topic in. A detailed script, five shots with the same " +
                "character in every frame, ready for Google Flow."))
        } else {
            hero.addView(Design.caption(this, "NOW IN PRODUCTION", Design.ACCENT))
            hero.addView(Design.spacer(this, Design.SP_S))
            hero.addView(Design.display(this,
                p.title.ifBlank { "Untitled film" }))
            if (p.logline.isNotBlank()) {
                hero.addView(Design.spacer(this, Design.SP_S))
                hero.addView(Design.body(this, p.logline))
            }
            hero.addView(Design.spacer(this, Design.SP_M))
            val meta = Design.row(this)
            listOf(p.genre, p.aspect, "${p.totalSeconds}s",
                "${p.totalCredits} credits").forEachIndexed { i, m ->
                val pill = Design.statusPill(this, m, Design.SILVER, Design.SURFACE)
                if (i > 0) (pill.layoutParams as LinearLayout.LayoutParams)
                    .leftMargin = Design.dp(this, Design.SP_S)
                meta.addView(pill)
            }
            // Meta chips nowrap (single-line pills); row scrolls
            // sideways instead of squeezing "50 credits".
            hero.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = Design.matchWrap()
                addView(meta)
            })
        }
        heroBox.addView(hero)
    }

    private fun renderCreditMeter() {
        if (!::creditBox.isInitialized) return
        creditBox.removeAllViews()
        val card = Design.card(this)
        val head = Design.row(this)
        head.addView(Design.caption(this, "TODAY'S FREE CREDITS", Design.AMBER)
            .apply {
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        head.addView(Design.text(this, "50", 20f, Design.AMBER, bold = true)
            .apply { layoutParams = Design.wrapWrap() })
        card.addView(head)
        card.addView(Design.spacer(this, Design.SP_M))
        val segments = Design.row(this)
        val p = project
        for (i in 0 until Planner.SHOT_COUNT) {
            val shot = p?.shots?.getOrNull(i)
            val fill = when (shot?.status) {
                ShotPlan.STATUS_GENERATED, ShotPlan.STATUS_DOWNLOADED -> Design.GREEN
                ShotPlan.STATUS_FAILED -> Design.RED
                null -> Design.STROKE
                else -> Design.AMBER
            }
            val segView = View(this).apply {
                background = Design.pillBg(this@MainActivity, fill)
                layoutParams = LinearLayout.LayoutParams(0,
                    Design.dp(this@MainActivity, 10), 1f).apply {
                    if (i > 0) leftMargin = Design.dp(this@MainActivity, Design.SP_S)
                }
                contentDescription = "Clip ${i + 1}: " +
                    (shot?.status ?: "not planned") + ", 10 credits"
            }
            segments.addView(segView)
        }
        card.addView(segments)
        card.addView(Design.spacer(this, Design.SP_S))
        card.addView(Design.body(this,
            "5 clips × 10 credits = 50 — one full film fits the free day. " +
            "Flow's real balance lives in Flow; this meter tracks your plan.",
            Design.SILVER_FAINT))
        creditBox.addView(card)
    }

    private fun renderContinue() {
        if (!::continueBox.isInitialized) return
        continueBox.removeAllViews()
        val p = project ?: return
        continueBox.addView(Design.spacer(this, Design.SP_XL))
        continueBox.addView(Design.sectionLabel(this, "Continue your film"))
        continueBox.addView(Design.spacer(this, Design.SP_S))
        val card = Design.card(this)
        card.addView(Design.headline(this, p.title.ifBlank { p.topic }))
        val done = p.shots.count {
            it.status == ShotPlan.STATUS_GENERATED ||
                it.status == ShotPlan.STATUS_DOWNLOADED
        }
        card.addView(Design.spacer(this, Design.SP_XS))
        card.addView(Design.body(this,
            "$done of ${p.shots.size} shots generated · ${p.genre} · ${p.aspect}"))
        card.addView(Design.spacer(this, Design.SP_M))
        val row = Design.row(this)
        row.addView(Design.secondaryButton(this, "Open script") {
            showScreen(SCREEN_SCRIPT)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = Design.dp(this@MainActivity, Design.SP_S)
            }
        })
        row.addView(Design.secondaryButton(this, "Open shots") {
            showScreen(SCREEN_SHOTS)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(row)
        continueBox.addView(card)
    }

    // --- Script ---

    private fun buildScriptScreen(): ScrollView {
        val (scroll, col) = screenScroll()
        col.addView(Design.title(this, "Script"))
        col.addView(Design.spacer(this, Design.SP_XS))
        col.addView(Design.body(this,
            "Story bible first, then the full shooting script. Dialogue is " +
            "highlighted. Everything is editable before it reaches Flow."))
        col.addView(Design.spacer(this, Design.SP_L))
        bibleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(bibleBox)
        col.addView(Design.spacer(this, Design.SP_L))
        scriptBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(scriptBox)
        col.addView(Design.spacer(this, Design.SP_L))
        col.addView(Design.primaryButton(this, "Another version") { anotherVersion() })
        col.addView(Design.spacer(this, Design.SP_S))
        col.addView(Design.secondaryButton(this, "Copy full script") {
            val p = project
            if (p == null) showError("Make a plan first, then copy the script.")
            else copyText(p.script.ifBlank { p.story }, "Full script copied")
        })
        col.addView(Design.spacer(this, Design.SP_S))
        col.addView(Design.body(this,
            "Another version keeps the same topic and locks, and writes a " +
            "genuinely different script.", Design.SILVER_FAINT))
        return scroll
    }

    private fun emptyState(title: String, body: String,
                           actionLabel: String, action: () -> Unit): LinearLayout {
        val card = Design.card(this)
        card.addView(Design.icon(this, R.drawable.ic_clapper, Design.SILVER_FAINT, 32))
        card.addView(Design.spacer(this, Design.SP_M))
        card.addView(Design.headline(this, title))
        card.addView(Design.spacer(this, Design.SP_XS))
        card.addView(Design.body(this, body))
        card.addView(Design.spacer(this, Design.SP_M))
        card.addView(Design.primaryButton(this, actionLabel, action))
        return card
    }

    private fun renderScript() {
        if (!::bibleBox.isInitialized) return
        bibleBox.removeAllViews()
        scriptBox.removeAllViews()
        val p = project
        if (p == null) {
            bibleBox.addView(emptyState(
                "No script yet",
                "Write a topic on Home and tap Write my film. The bible and " +
                    "the full script will live here.",
                "Go to Home") { showScreen(SCREEN_HOME) })
            return
        }
        // Bible card: KEY: value lines become labelled rows.
        val bibleCard = Design.card(this, raised = true)
        bibleCard.addView(Design.caption(this, "STORY BIBLE", Design.ACCENT))
        bibleCard.addView(Design.spacer(this, Design.SP_S))
        bibleCard.addView(Design.title(this, p.title.ifBlank { "Untitled film" }))
        if (p.logline.isNotBlank()) {
            bibleCard.addView(Design.spacer(this, Design.SP_XS))
            bibleCard.addView(Design.body(this, p.logline, Design.SILVER))
        }
        val rows = p.bible.lines().mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx in 2..28 && line.substring(0, idx).all {
                    it.isUpperCase() || it.isWhitespace() || it == '&' })
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            else null
        }.filter { it.first !in listOf("TITLE", "LOGLINE") }
        if (rows.isEmpty()) {
            if (p.bible.isNotBlank()) {
                bibleCard.addView(Design.spacer(this, Design.SP_M))
                bibleCard.addView(Design.body(this, p.bible))
            }
        } else {
            rows.forEach { (k, v) ->
                bibleCard.addView(Design.spacer(this, Design.SP_M))
                bibleCard.addView(Design.keyValue(this, k, v))
            }
        }
        bibleCard.addView(Design.spacer(this, Design.SP_M))
        bibleCard.addView(Design.divider(this))
        bibleCard.addView(Design.spacer(this, Design.SP_M))
        bibleCard.addView(Design.keyValue(this, "Credits",
            "${p.totalCredits}/${Planner.DAILY_FREE_CREDITS} today · " +
                "${p.totalSeconds}s · genre ${p.genre} · aspect ${p.aspect}",
            Design.AMBER))
        bibleBox.addView(bibleCard)

        // Full script, serif, dialogue highlighted.
        val scriptCard = Design.card(this)
        scriptCard.addView(Design.caption(this, "FULL SCRIPT", Design.ACCENT))
        scriptCard.addView(Design.spacer(this, Design.SP_M))
        val full = p.script.ifBlank { p.story }
        val spanned = SpannableStringBuilder(full)
        p.shots.flatMap { it.dialogue }.forEach { d ->
            if (d.line.isBlank()) return@forEach
            var from = 0
            while (true) {
                val at = full.indexOf(d.line, from)
                if (at < 0) break
                spanned.setSpan(ForegroundColorSpan(Design.ACCENT),
                    at, at + d.line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                spanned.setSpan(StyleSpan(Typeface.BOLD),
                    at, at + d.line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                from = at + d.line.length
            }
        }
        scriptCard.addView(Design.text(this, "", 15.5f, Design.SILVER,
            serif = true, lineSpacing = 1.45f).apply { text = spanned })
        scriptBox.addView(scriptCard)
    }

    // --- Shots ---

    private fun buildShotsScreen(): ScrollView {
        val (scroll, col) = screenScroll()
        col.addView(Design.title(this, "Shots"))
        col.addView(Design.spacer(this, Design.SP_XS))
        col.addView(Design.body(this,
            "Strong continuity: make each shot's first-frame image first, " +
            "then animate that image. Semi-auto: copy a prompt, paste it " +
            "in Flow, tap the arrow yourself."))
        col.addView(Design.spacer(this, Design.SP_L))
        filmstripBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(filmstripBox)
        col.addView(Design.spacer(this, Design.SP_L))
        shotsEmptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(shotsEmptyBox)
        shotsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(shotsBox)
        return scroll
    }

    private fun statusColor(status: String): Pair<Int, Int> = when (status) {
        ShotPlan.STATUS_COPIED -> Design.ACCENT to Design.ACCENT_SOFT
        ShotPlan.STATUS_GENERATED, ShotPlan.STATUS_DOWNLOADED ->
            Design.GREEN to Design.GREEN_SOFT
        ShotPlan.STATUS_FAILED -> Design.RED to Design.RED_SOFT
        else -> Design.SILVER_DIM to Design.RAISED
    }

    private fun styleStatusPill(pill: TextView, status: String) {
        val (color, soft) = statusColor(status)
        pill.text = "●  $status"
        pill.setTextColor(color)
        pill.background = Design.pillBg(this, soft)
        pill.contentDescription = "Status: $status. Tap to change."
    }

    private fun renderFilmstrip() {
        if (!::filmstripBox.isInitialized) return
        filmstripBox.removeAllViews()
        val p = project ?: return
        filmstripBox.addView(Design.sectionLabel(this, "Filmstrip — tap a frame"))
        filmstripBox.addView(Design.spacer(this, Design.SP_S))
        val strip = Design.row(this)
        p.shots.forEachIndexed { i, shot ->
            val (color, _) = statusColor(shot.status)
            val frame = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Design.bg(this@MainActivity, Design.RAISED,
                    Design.R_INPUT, color)
                minimumHeight = Design.dp(this@MainActivity, 64)
                val pad = Design.dp(this@MainActivity, Design.SP_XS)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) leftMargin = Design.dp(this@MainActivity, Design.SP_S)
                }
                contentDescription = "Shot ${shot.index}, ${shot.beat}, ${shot.status}"
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    expandedShots.add(shot.index)
                    renderShots(keepEdits = true)
                    Toast.makeText(this@MainActivity,
                        "Shot ${shot.index}: ${shot.title}", Toast.LENGTH_SHORT).show()
                }
            }
            frame.addView(Design.text(this, "${shot.index}", 18f, Design.SILVER,
                bold = true).apply {
                gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
            })
            frame.addView(Design.text(this, shot.beat, 10.5f, Design.SILVER_DIM,
                bold = true).apply {
                gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
                maxLines = 2
            })
            strip.addView(frame)
        }
        filmstripBox.addView(strip)
        val joined = joinedFile
        if (joined != null && joined.exists()) {
            filmstripBox.addView(Design.spacer(this, Design.SP_S))
            val row = Design.row(this)
            row.addView(Design.statusPill(this,
                "Joined film · ${Joiner.formatDurationUs(joinedDurationUs)}",
                Design.GREEN, Design.GREEN_SOFT))
            row.addView(Design.body(this,
                if (savedFilmUri != null) "  Saved: $savedFilmLocation"
                else "  Not in gallery yet — More → Save to gallery"))
            filmstripBox.addView(row)
        }
    }

    private fun renderShots(keepEdits: Boolean = false) {
        if (!::shotsBox.isInitialized) return
        if (keepEdits) syncEditors()
        renderFilmstrip()
        shotsEmptyBox.removeAllViews()
        shotsBox.removeAllViews()
        promptEditors.clear(); statusPills.clear()
        val p = project
        if (p == null) {
            shotsEmptyBox.addView(emptyState(
                "No shots yet",
                "Your five shots will appear here as a filmstrip, each with " +
                    "its image prompt, video prompt and continuity in/out.",
                "Write my film") { showScreen(SCREEN_HOME) })
            return
        }
        val queue = try { AutoRun.load(this) } catch (e: Exception) { null }
        p.shots.forEach { shot ->
            val card = Design.card(this)
            val head = Design.row(this)
            head.addView(Design.text(this, "${shot.index}", 26f, Design.ACCENT,
                bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    Design.dp(this@MainActivity, 36),
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                contentDescription = "Shot ${shot.index}"
            })
            val headText = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            headText.addView(Design.headline(this, shot.title))
            headText.addView(Design.body(this,
                "${shot.beat} · ${shot.seconds}s · ${shot.credits} credits",
                Design.SILVER_FAINT))
            head.addView(headText)
            val pill = Design.statusPill(this, shot.status,
                Design.SILVER_DIM, Design.RAISED)
            styleStatusPill(pill, shot.status)
            pill.minHeight = Design.dp(this, 48)
            pill.isClickable = true
            pill.isFocusable = true
            pill.setOnClickListener {
                syncEditors()
                shot.status = Planner.nextStatus(shot.status)
                styleStatusPill(pill, shot.status)
                renderFilmstrip()
                renderCreditMeter()
                saveProject(showOk = false)
            }
            statusPills.add(pill)
            head.addView(pill)
            card.addView(head)

            val stage = queue?.shots?.firstOrNull { it.index == shot.index }?.stage
            if (stage != null && (queue?.armed == true || stage != AutoRun.STAGE_VIDEO_PENDING)) {
                card.addView(Design.spacer(this, Design.SP_S))
                card.addView(Design.keyValue(this, "Auto stage",
                    stage.replace('_', ' '), Design.AMBER))
            }
            if (shot.continuityIn.isNotBlank() || shot.continuityOut.isNotBlank()) {
                card.addView(Design.spacer(this, Design.SP_M))
                card.addView(Design.keyValue(this, "Starts",
                    shot.continuityIn.ifBlank { "—" }))
                card.addView(Design.spacer(this, Design.SP_S))
                card.addView(Design.keyValue(this, "Ends",
                    shot.continuityOut.ifBlank { "—" }))
            }
            shot.dialogue.forEach { d ->
                card.addView(Design.spacer(this, Design.SP_M))
                card.addView(Design.text(this,
                    "“${d.line}”", 15.5f, Design.ACCENT, bold = true, serif = true))
                card.addView(Design.body(this,
                    "${d.speaker} — ${d.delivery}", Design.SILVER_FAINT))
            }
            if (shot.script.isNotBlank()) {
                card.addView(Design.spacer(this, Design.SP_M))
                card.addView(Design.text(this, shot.script, 14.5f,
                    Design.SILVER_DIM, serif = true, lineSpacing = 1.4f))
            }

            card.addView(Design.spacer(this, Design.SP_M))
            card.addView(Design.divider(this))
            card.addView(Design.spacer(this, Design.SP_M))
            val promptsBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = Design.matchWrap()
                visibility = if (shot.index in expandedShots)
                    View.VISIBLE else View.GONE
            }
            val toggleBtn = Design.secondaryButton(this,
                if (shot.index in expandedShots) "Hide prompts" else "Show prompts") {
                if (shot.index in expandedShots) expandedShots.remove(shot.index)
                else expandedShots.add(shot.index)
                renderShots(keepEdits = true)
            }
            card.addView(toggleBtn)
            promptsBox.addView(Design.spacer(this, Design.SP_M))
            promptsBox.addView(Design.body(this,
                "Make this image first, then animate it (strong continuity). " +
                    "First-frame image prompt:", Design.SILVER))
            promptsBox.addView(Design.spacer(this, Design.SP_S))
            val imageEdit = Design.input(this, "Image prompt", multi = true,
                maxChars = 4000).apply { setText(shot.imagePrompt) }
            promptsBox.addView(imageEdit)
            promptsBox.addView(Design.spacer(this, Design.SP_S))
            promptsBox.addView(Design.secondaryButton(this, "Copy image prompt") {
                copyText(imageEdit.text.toString(),
                    "Image prompt shot ${shot.index} copied")
            })
            promptsBox.addView(Design.spacer(this, Design.SP_M))
            promptsBox.addView(Design.body(this,
                "Video prompt (spends ${shot.credits} credits in Flow):",
                Design.SILVER))
            promptsBox.addView(Design.spacer(this, Design.SP_S))
            val videoEdit = Design.input(this, "Video prompt", multi = true,
                maxChars = 4000).apply { setText(shot.videoPrompt) }
            promptsBox.addView(videoEdit)
            promptEditors.add(imageEdit to videoEdit)
            promptsBox.addView(Design.spacer(this, Design.SP_S))
            promptsBox.addView(Design.primaryButton(this,
                "Copy video prompt + open Flow") {
                syncEditors()
                if (copyText(videoEdit.text.toString(),
                        "Video prompt shot ${shot.index} copied")) {
                    if (shot.status == ShotPlan.STATUS_PLANNED) {
                        shot.status = ShotPlan.STATUS_COPIED
                        val idx = p.shots.indexOf(shot)
                        if (idx in statusPills.indices)
                            styleStatusPill(statusPills[idx], shot.status)
                        renderFilmstrip()
                        renderCreditMeter()
                    }
                    saveProject(showOk = false)
                    openFlow()
                }
            })
            card.addView(promptsBox)
            shotsBox.addView(card)
            shotsBox.addView(Design.spacer(this, Design.SP_M))
        }
    }

    // --- Auto ---

    private fun toggleRow(label: String, explanation: String,
                          checked: Boolean): Pair<LinearLayout, Switch> {
        val row = Design.row(this)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(Design.text(this, label, 15f, Design.SILVER, bold = true))
        texts.addView(Design.body(this, explanation, Design.SILVER_FAINT))
        row.addView(texts)
        val sw = Switch(this).apply {
            isChecked = checked
            showText = false
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked),
                    intArrayOf()),
                intArrayOf(Design.WHITE, Design.SILVER_DIM))
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked),
                    intArrayOf()),
                intArrayOf(Design.ACCENT, Design.STROKE))
            minHeight = Design.dp(this@MainActivity, 48)
            contentDescription = label
        }
        row.addView(sw)
        return row to sw
    }

    private fun buildAutoScreen(): ScrollView {
        val (scroll, col) = screenScroll()
        col.addView(Design.title(this, "Auto-run"))
        col.addView(Design.spacer(this, Design.SP_XS))
        col.addView(Design.body(this,
            "Optional and OFF until you arm it. Auto mode submits inside " +
            "the official Google Flow app only — never any other app, " +
            "never a password, never a payment screen."))
        col.addView(Design.spacer(this, Design.SP_L))

        // Prominent STOP, always visible on this screen.
        col.addView(Design.dangerButton(this, "STOP AUTO-RUN") { stopAutoRun() })
        col.addView(Design.spacer(this, Design.SP_L))

        val continuityCard = Design.card(this, raised = true)
        continuityCard.addView(Design.caption(this, "STRONG CONTINUITY",
            Design.ACCENT))
        continuityCard.addView(Design.spacer(this, Design.SP_S))
        continuityCard.addView(Design.headline(this, "Image first, then animate"))
        continuityCard.addView(Design.spacer(this, Design.SP_XS))
        continuityCard.addView(Design.body(this,
            "Phase A makes each shot's first-frame image in Image mode " +
            "(Nano Banana), so the character is seen, not just described. " +
            "Phase B animates that exact image. Much stronger than " +
            "text-only — still not a guarantee. If Flow shows no exact " +
            "animate option, auto-run stops with the image done and no " +
            "video credits spent."))
        col.addView(continuityCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Before you arm"))
        col.addView(Design.spacer(this, Design.SP_S))
        autoChecklistBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        col.addView(autoChecklistBox)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Run options"))
        col.addView(Design.spacer(this, Design.SP_S))
        val options = Design.card(this)
        val (continuityRow, continuitySw) = toggleRow(
            "Continuity mode (image first, then animate) — default ON",
            "Off = video-only from text. Continuity will be weaker.", true)
        continuityCheck = continuitySw
        // isChecked = true (default ON, set in toggleRow above)
        options.addView(continuityRow)
        options.addView(Design.spacer(this, Design.SP_M))
        options.addView(Design.divider(this))
        options.addView(Design.spacer(this, Design.SP_M))
        val (imageRow, imageSw) = toggleRow(
            "Allow image credits",
            "If OFF, auto-run stops before submitting a paid first-frame " +
                "image. Image cost is read from Flow's settings sheet.", false)
        imageCreditsCheck = imageSw
        options.addView(imageRow)
        options.addView(Design.spacer(this, Design.SP_M))
        options.addView(Design.divider(this))
        options.addView(Design.spacer(this, Design.SP_M))
        val (projectRow, projectSw) = toggleRow(
            "Use current project",
            "ON only matters inside a project: auto-run uses that project. " +
                "On Flow home it still taps + New once for a fresh project. " +
                "OFF: must start from Flow home, never an existing project.", false)
        currentProjectCheck = projectSw
        options.addView(projectRow)
        options.addView(Design.spacer(this, Design.SP_M))
        options.addView(Design.divider(this))
        options.addView(Design.spacer(this, Design.SP_M))
        options.addView(Design.body(this,
            "Shots this run — Test 1 shot first (10 credits), then arm more. " +
            "Default is 1 so a test never arms all 5 shots / 50 credits."))
        options.addView(Design.spacer(this, Design.SP_S))
        val shotRow = Design.row(this)
        armShotChips.clear()
        for (n in 1..5) {
            val chip = Design.chip(this, if (n == 1) "Test 1 shot" else "$n shots",
                selected = n == armShotCount) {
                armShotCount = n; updateArmShotChips()
            }
            armShotChips.add(chip)
            shotRow.addView(chip)
            shotRow.addView(Design.spacer(this, Design.SP_S))
        }
        options.addView(shotRow)
        col.addView(options)
        col.addView(Design.spacer(this, Design.SP_L))

        val warn = Design.card(this).apply {
            background = Design.bg(this@MainActivity, Design.AMBER_SOFT,
                Design.R_CARD, Design.AMBER)
        }
        val warnHead = Design.row(this)
        warnHead.addView(Design.icon(this, R.drawable.ic_alert, Design.AMBER, 22))
        warnHead.addView(Design.text(this, "  Account risk", 16f, Design.AMBER,
            bold = true).apply { layoutParams = Design.wrapWrap() })
        warn.addView(warnHead)
        warn.addView(Design.spacer(this, Design.SP_S))
        warn.addView(Design.body(this,
            "Automating Flow may break Google's terms and could restrict " +
            "the account signed into Flow. Use an account you can afford " +
            "to lose — never your main or training accounts. One submit " +
            "tap per stage, no retries, expires after 60 minutes, stops " +
            "by itself on sign-in, captcha, payment, permission, error, " +
            "or failed/refunded screens.", Design.SILVER))
        col.addView(warn)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.primaryButton(this, "Arm auto-run in Flow app") {
            confirmAutoRun()
        })
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Live status"))
        col.addView(Design.spacer(this, Design.SP_S))
        val statusCard = Design.card(this)
        autoStatusView = Design.body(this, "Auto status not loaded yet.",
            Design.SILVER)
        statusCard.addView(autoStatusView)
        statusCard.addView(Design.spacer(this, Design.SP_M))
        statusCard.addView(Design.secondaryButton(this, "Refresh auto status") {
            refreshAutoStatus()
        })
        col.addView(statusCard)
        col.addView(Design.spacer(this, Design.SP_L))
        col.addView(Design.secondaryButton(this, "Open Accessibility settings") {
            openAccessibilitySettings()
        })
        col.addView(Design.spacer(this, Design.SP_S))
        col.addView(Design.body(this,
            "Oppo setup: Settings → Additional settings → Accessibility → " +
            "Installed apps → FlowMobile Auto → ON → Allow. Also set " +
            "FlowMobile battery to Unrestricted, or ColorOS may kill the " +
            "service. Play Protect may warn about accessibility — that " +
            "warning is expected for this kind of app.",
            Design.SILVER_FAINT))
        return scroll
    }

    private fun checklistRow(ok: Boolean?, label: String,
                             fixLabel: String? = null,
                             fix: (() -> Unit)? = null): LinearLayout {
        val row = Design.row(this)
        val (mark, color) = when (ok) {
            true -> "✓" to Design.GREEN
            false -> "✗" to Design.RED
            null -> "•" to Design.AMBER
        }
        row.addView(Design.text(this, mark, 18f, color, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                Design.dp(this@MainActivity, 32),
                ViewGroup.LayoutParams.WRAP_CONTENT)
            gravity = Gravity.CENTER
            contentDescription = when (ok) {
                true -> "Ready"; false -> "Not ready"; null -> "Check"
            }
        })
        row.addView(Design.text(this, label, 14.5f, Design.SILVER).apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (fixLabel != null && fix != null) {
            row.addView(Design.chip(this, fixLabel) { fix() })
        }
        row.minimumHeight = Design.dp(this, 48)
        return row
    }

    private fun renderAutoChecklist() {
        if (!::autoChecklistBox.isInitialized) return
        autoChecklistBox.removeAllViews()
        val card = Design.card(this)
        val p = project
        val remaining = p?.shots?.count {
            it.status != ShotPlan.STATUS_GENERATED &&
                it.status != ShotPlan.STATUS_DOWNLOADED
        } ?: 0
        card.addView(checklistRow(p != null && remaining > 0,
            if (p == null) "Film plan — none yet"
            else "Film plan — $remaining shot(s) left to generate",
            if (p == null) "Write film" else null) { showScreen(SCREEN_HOME) })
        val flowInstalled = try {
            packageManager.getLaunchIntentForPackage(FLOW_APP_PACKAGE) != null
        } catch (e: Exception) { false }
        card.addView(checklistRow(flowInstalled,
            if (flowInstalled) "Official Google Flow app installed"
            else "Google Flow app not installed — auto mode needs it"))
        val alive = AutoRun.serviceAlive(this)
        card.addView(checklistRow(alive,
            if (alive) "Accessibility service alive (heartbeat fresh)"
            else "Accessibility service not alive — enable FlowMobile Auto",
            if (alive) null else "Set up") { openAccessibilitySettings() })
        card.addView(checklistRow(if (remaining > 0) true else null,
            "Credits: up to ${remaining * AutoRun.CREDITS_PER_SHOT} video " +
                "credits (max ${AutoRun.MAX_CREDITS}/run, Veo 3.1 - Lite " +
                "x1, header must say 10 — Omni never selected)"))
        val q = try { AutoRun.load(this) } catch (e: Exception) { null }
        card.addView(checklistRow(q?.armed != true,
            if (q?.armed == true)
                "Auto-run ARMED — shot ${(q.pos + 1)} of ${q.shots.size}. " +
                    "STOP before re-arming."
            else "Auto-run idle — safe to arm"))
        autoChecklistBox.addView(card)
    }

    // --- More ---

    private fun buildMoreScreen(): ScrollView {
        val (scroll, col) = screenScroll()
        col.addView(Design.title(this, "More"))
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Clips — Join studio"))
        col.addView(Design.spacer(this, Design.SP_S))
        val clipsCard = Design.card(this)
        clipsCard.addView(Design.body(this,
            "Download each shot from Flow, import the clips here in " +
                "film order (up to ${Joiner.MAX_CLIPS}), then join them " +
                "into one film and save it to your gallery. Quality " +
                "kept 100% — clips are attached exactly as downloaded: " +
                "no compression, no resize, no crop, no squeeze. If " +
                "clips do not match, joining refuses instead of " +
                "crushing them, so clips must match " +
                "(same size, frame rate and sound).",
            Design.SILVER))
        clipsCard.addView(Design.spacer(this, Design.SP_M))
        clipsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = Design.matchWrap()
        }
        clipsCard.addView(clipsBox)
        clipsCard.addView(Design.spacer(this, Design.SP_M))
        joinProgress = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = Design.matchWrap()
            contentDescription = "Join progress"
        }
        clipsCard.addView(joinProgress)
        joinStatusView = Design.body(this, "", Design.SILVER_DIM)
        clipsCard.addView(joinStatusView)
        col.addView(clipsCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Project"))
        col.addView(Design.spacer(this, Design.SP_S))
        val projectCard = Design.card(this)
        projectCard.addView(Design.secondaryButton(this,
            "Save project on this phone") { saveProject(showOk = true) })
        projectCard.addView(Design.spacer(this, Design.SP_S))
        projectCard.addView(Design.secondaryButton(this, "Load saved project") {
            loadProject()
        })
        col.addView(projectCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Self-test"))
        col.addView(Design.spacer(this, Design.SP_S))
        val testCard = Design.card(this)
        selfTestView = Design.body(this, "Self-test not run yet.", Design.SILVER)
        testCard.addView(selfTestView)
        testCard.addView(Design.spacer(this, Design.SP_M))
        testCard.addView(Design.secondaryButton(this, "Run self-test") {
            runSelfTest()
        })
        col.addView(testCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Accessibility setup (Oppo)"))
        col.addView(Design.spacer(this, Design.SP_S))
        val setupCard = Design.card(this)
        listOf(
            "1. Tap Open Accessibility settings below.",
            "2. Installed apps → FlowMobile Auto → turn ON → Allow.",
            "3. Settings → Battery → FlowMobile → Unrestricted " +
                "(ColorOS kills services otherwise).",
            "4. Come back and run the self-test — heartbeat must be alive.",
            "5. Sign into Flow by your own hand. This app never asks " +
                "for or fills a password."
        ).forEach { step ->
            setupCard.addView(Design.body(this, step, Design.SILVER))
            setupCard.addView(Design.spacer(this, Design.SP_S))
        }
        setupCard.addView(Design.secondaryButton(this,
            "Open Accessibility settings") { openAccessibilitySettings() })
        col.addView(setupCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "Safety & credits"))
        col.addView(Design.spacer(this, Design.SP_S))
        val safetyCard = Design.card(this)
        safetyCard.addView(Design.body(this,
            "• 50 free credits/day in Flow = 5 clips × 10 (Veo 3.1 - Lite " +
                "at x1). Omni 1.2 Flash costs 24 and is never selected.\n" +
                "• Auto-run verifies model, output count, aspect and the " +
                "\"Generating will use 10 AI credits\" header before every " +
                "video submit.\n" +
                "• One submit tap per stage, no automatic retries, " +
                "60-minute expiry, STOP always reachable.\n" +
                "• Stops by itself on sign-in, captcha, payment, " +
                "permission, error, or failed/refunded screens.\n" +
                "• No INTERNET permission, no WebView, nothing leaves " +
                "this phone. Taps happen only inside the Flow app, " +
                "only while armed.\n" +
                "• Automating Flow may break Google's terms — throwaway " +
                "account only, never main or training accounts.",
            Design.SILVER))
        col.addView(safetyCard)
        col.addView(Design.spacer(this, Design.SP_L))

        col.addView(Design.sectionLabel(this, "About"))
        col.addView(Design.spacer(this, Design.SP_S))
        val aboutCard = Design.card(this)
        aboutCard.addView(Design.keyValue(this, "App", "FlowMobile"))
        aboutCard.addView(Design.spacer(this, Design.SP_S))
        aboutCard.addView(Design.keyValue(this, "Version", "0.6.2"))
        aboutCard.addView(Design.spacer(this, Design.SP_S))
        aboutCard.addView(Design.keyValue(this, "Design",
            "Film-studio dark · silver · electric blue"))
        aboutCard.addView(Design.spacer(this, Design.SP_S))
        aboutCard.addView(Design.body(this,
            "Clean-room companion for Google Flow. Script and continuity " +
                "are written offline on this phone; generation happens " +
                "in your Flow app with your free credits.",
            Design.SILVER_FAINT))
        col.addView(aboutCard)
        return scroll
    }

    private fun renderAll() {
        renderHero()
        renderCreditMeter()
        renderContinue()
        if (::genreNote.isInitialized) {
            genreNote.text = project?.let {
                "Genre: ${it.genre} (picked automatically from your topic)."
            } ?: "Genre is picked automatically from your topic."
        }
        renderScript()
        renderShots()
        renderAutoChecklist()
        renderClips()
    }
    private fun makePlan(seedOffset: Int = 0): Boolean {
        clearError()
        if (topicInput.text.toString().isBlank()) {
            showError("Write a movie topic first — the plan needs one.")
            return false
        }
        val refusal = Planner.safetyRefusal(
            topicInput.text.toString(), characterInput.text.toString(),
            styleInput.text.toString())
        if (refusal != null) {
            showError("Topic refused: $refusal")
            return false
        }
        project = try {
            Planner.plan(
                topicInput.text.toString(),
                characterInput.text.toString(),
                styleInput.text.toString(),
                aspect,
                seedOffset
            )
        } catch (e: Exception) {
            showError("Plan failed: ${e.message}. Shorten the topic/locks and try again.")
            return false
        }
        renderAll()
        saveProject(showOk = false)
        return true
    }

    private fun anotherVersion() {
        // Same topic/locks, next seed: a genuinely different script
        // (different beat/dialogue variants), persisted in the save.
        val next = (project?.seedOffset ?: 0) + 1
        if (makePlan(seedOffset = next)) {
            Toast.makeText(this, "Another version: script #$next for this topic",
                Toast.LENGTH_SHORT).show()
        }
    }


    private fun syncEditors() {
        val p = project ?: return
        promptEditors.forEachIndexed { i, (imageEdit, videoEdit) ->
            if (i < p.shots.size) {
                p.shots[i].imagePrompt = imageEdit.text.toString()
                p.shots[i].videoPrompt = videoEdit.text.toString()
            }
        }
    }

    private fun copyText(text: String, okMsg: String): Boolean {
        return try {
            if (text.isBlank()) { showError("Prompt is empty — nothing to copy."); return false }
            val refusal = Planner.safetyRefusal(text, "", "")
            if (refusal != null) { showError("Copy refused: $refusal"); return false }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("flowmobile prompt", text)
            if (Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            cm.setPrimaryClip(clip)
            clearError(); Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show(); true
        } catch (e: Exception) {
            showError("Copy failed: ${e.message}. Long-press the prompt and copy by hand."); false
        }
    }

    private fun openFlow() {
        // Prefer the official Google Flow app if Sheroz has it installed;
        // otherwise fall back to Flow in the real browser. Either way the
        // user signs in and taps the submit arrow themselves.
        try {
            val appIntent = packageManager.getLaunchIntentForPackage(FLOW_APP_PACKAGE)
            if (appIntent != null) {
                startActivity(appIntent)
                Toast.makeText(this, "Opening Google Flow app — paste your prompt there", Toast.LENGTH_LONG).show()
                return
            }
        } catch (e: Exception) {
            showError("Flow app found but would not open: ${e.message}. Trying the browser instead; your prompt is already copied.")
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FLOW_URL)))
        } catch (e: Exception) {
            showError("Could not open Flow: ${e.message}. Open the Flow app or Chrome (flow.google.com) by hand; your prompt is already copied.")
        }
    }

    // --- optional full-auto mode (armed only from here) ---



    private fun refreshAutoStatus() {
        val q = try { AutoRun.load(this) } catch (e: Exception) { null }
        if (::armedBanner.isInitialized) {
            if (q != null && q.armed) {
                armedBanner.visibility = View.VISIBLE
                armedText.text = "AUTO-RUN ARMED — shot ${q.pos + 1} of " +
                    "${q.shots.size}, ${q.phase.replace('_', ' ')}"
            } else {
                armedBanner.visibility = View.GONE
            }
        }
        if (::autoStatusView.isInitialized) {
            autoStatusView.text = AutoRun.statusText(this)
        }
        renderAutoChecklist()
    }

    private fun updateArmShotChips() {
        armShotChips.forEachIndexed { i, chip ->
            val selected = (i + 1) == armShotCount
            chip.background = Design.pillBg(this,
                if (selected) Design.ACCENT else Design.RAISED,
                if (selected) null else Design.STROKE)
            chip.setTextColor(if (selected) Design.WHITE else Design.SILVER)
        }
    }

    private fun confirmAutoRun() {
        clearError()
        val p = project
        if (p == null) {
            showError("Make a 5-shot plan first, then arm auto-run.")
            return
        }
        syncEditors()
        if (AutoRun.load(this).armed) {
            showError("Auto-run is already armed. Tap STOP AUTO-RUN in the red " +
                "banner or on the Auto screen first, then re-arm. Arming over a live run could double-spend.")
            return
        }
        val remaining = p.shots.filter {
            it.status != ShotPlan.STATUS_GENERATED && it.status != ShotPlan.STATUS_DOWNLOADED
        }.take(armShotCount.coerceIn(1, 5))
        if (remaining.isEmpty()) {
            showError("All shots are already generated/downloaded. Nothing for auto-run to do.")
            return
        }
        if (packageManager.getLaunchIntentForPackage(FLOW_APP_PACKAGE) == null) {
            showError("Official Google Flow app is not installed. Auto mode works only inside that app " +
                "(semi-auto copy + browser still works). Install Google Flow from Play Store first.")
            return
        }
        if (!AutoRun.serviceAlive(this)) {
            refreshAutoStatus()
            showError("FlowMobile Auto accessibility service is not alive yet. Enable it first: " +
                "Settings → Additional settings → Accessibility → Installed apps → FlowMobile Auto → ON → Allow. " +
                "Then come back and run the self-test.")
            return
        }
        val alreadySubmitted = AutoRun.previouslySubmitted(
            this, remaining.map { Triple(it.index, it.videoPrompt, it.imagePrompt) },
            continuityCheck.isChecked)
        val resubmitWarning = if (alreadySubmitted.isEmpty()) "" else
            "\n\nWARNING: shot(s) ${alreadySubmitted.joinToString(", ")} were already " +
            "submitted in an earlier run with the same prompt. Arming again may pay " +
            "twice. Check Flow first.\n"
        AlertDialog.Builder(this)
            .setTitle("Arm auto-run?")
            .setMessage(
                AutoRun.armSummary(remaining.size, remaining.map { it.index }, p.aspect,
                    continuityCheck.isChecked, imageCreditsCheck.isChecked,
                    currentProjectCheck.isChecked) + "\n\n" +
                (if (continuityCheck.isChecked)
                    "Continuity mode ON — Phase A: generate each shot's first-frame image in Image " +
                    "mode (Nano Banana). Image cost is unknown until Flow's settings sheet is read; " +
                    "if it shows more than 0 AI credits, auto-run " +
                    (if (imageCreditsCheck.isChecked) "will submit because you allowed image credits. "
                     else "stops before submitting because image credits are not allowed. ") +
                    "Phase B: animate each finished image — auto mode taps only an exact animate " +
                    "option if exactly one is visible; if none/ambiguous it stops with the image " +
                    "done (image_done) and no video credits spent. The animate path is not " +
                    "calibrated yet. Then Video settings are verified (Veo 3.1 - Lite, x1, aspect " +
                    "${p.aspect}, header must say 10 AI credits — Omni 1.2 Flash at 24 is never " +
                    "selected) before any video submit.\n\n"
                 else
                    "Continuity mode OFF — video-only: switch to Video mode and verify settings in " +
                    "Flow's sheet (Veo 3.1 - Lite, x1, aspect ${p.aspect}, header must say 10 AI " +
                    "credits — Omni 1.2 Flash at 24 is never selected) before each submit. " +
                    "Continuity will be weaker (text-only).\n\n") +
                resubmitWarning +
                "One submit tap per stage, no retries.\n" +
                "Expiry: auto-run disarms itself after 60 minutes, or instantly with STOP AUTO-RUN.\n\n" +
                "Account risk, plain words: automating Flow may break Google's terms and could restrict " +
                "the Google account signed into Flow. Use an account you can afford to lose — " +
                "never your main or training accounts.\n\n" +
                "It stops by itself on sign-in, captcha, payment, permission, or error screens, and " +
                "waits without tapping on Loading screens, and stops if Flow shows a failed/" +
                "refunded generation (it never retries that shot by itself). Make sure Flow is " +
                "already signed in (by your hand) after it opens. Auto mode handles + New, Create, " +
                "the Image-to-Video switch, settings verification, and the submit arrow; it stops " +
                "if it cannot verify Video mode or the 10-credit settings header."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Arm auto-run") { _, _ -> armAutoRun() }
            .show()
    }

    private fun armAutoRun() {
        // Recompute at arm time (red team: dialog captured a stale list).
        val p = project ?: run { showError("Make a plan first."); return }
        syncEditors()
        val remaining = p.shots.filter {
            it.status != ShotPlan.STATUS_GENERATED && it.status != ShotPlan.STATUS_DOWNLOADED
        }.take(armShotCount.coerceIn(1, 5))
        if (remaining.isEmpty()) {
            showError("All shots are already generated/downloaded. Nothing to arm.")
            return
        }
        saveProject(showOk = false)
        val error = AutoRun.arm(
            this,
            remaining.map { Triple(it.index, it.videoPrompt, it.imagePrompt) },
            project?.aspect ?: aspect,
            continuityCheck.isChecked,
            imageCreditsCheck.isChecked,
            currentProjectCheck.isChecked,
            // User saw the already-submitted warning in the dialog.
            allowResubmit = true
        )
        if (error != null) {
            showError(error)
            refreshAutoStatus()
            return
        }
        refreshAutoStatus()
        try {
            val intent = packageManager.getLaunchIntentForPackage(FLOW_APP_PACKAGE)
                ?: throw IllegalStateException("Flow app launch intent missing")
            startActivity(intent)
            Toast.makeText(
                this,
                "Auto-run armed. Stay in Flow; auto mode starts a fresh project if needed, opens the composer, verifies Veo 3.1 - Lite + x1 + 10 credits in settings, then submits. STOP is in FlowMobile.",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            AutoRun.disarm(this, "Flow app would not open after arming (${e.message}). Auto-run disarmed.")
            showError("Could not open the Flow app: ${e.message}. Auto-run has been disarmed.")
            refreshAutoStatus()
        }
    }

    private fun stopAutoRun() {
        val saved = AutoRun.disarm(this, "Stopped by you with STOP AUTO-RUN. Nothing else will be tapped.")
        clearError()
        refreshAutoStatus()
        Toast.makeText(this,
            if (saved) "Auto-run stopped and disarmed."
            else "STOP set in memory (save failed — storage full?). Auto mode will not tap; free storage.",
            Toast.LENGTH_LONG).show()
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "Now: Installed apps → FlowMobile Auto → ON → Allow",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            showError("Could not open Accessibility settings: ${e.message}. Open Settings by hand: " +
                "Additional settings → Accessibility → Installed apps → FlowMobile Auto.")
        }
    }


    private fun importClips() {
        if (joining.get()) {
            showError("Wait for the join to finish, or cancel it first.")
            return
        }
        if (clipUris.size >= Joiner.MAX_CLIPS) {
            showError("Film is full (${Joiner.MAX_CLIPS} clips). " +
                "Remove a clip before importing another.")
            return
        }
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "video/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, REQ_IMPORT)
        } catch (e: Exception) {
            showError("File picker failed: ${e.message}")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT) return
        if (joining.get()) {
            showError("Import ignored while joining — wait or cancel first.")
            return
        }
        if (resultCode != RESULT_OK || data == null) {
            showError("No clips imported (picker cancelled). Your plan is unchanged.")
            return
        }
        val uris = mutableListOf<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
        data.data?.let { if (it !in uris) uris.add(it) }
        if (uris.isEmpty()) { showError("Picker returned no files."); return }
        var added = 0
        var skippedFull = 0
        for (uri in uris) {
            if (uri in clipUris) continue
            if (clipUris.size >= Joiner.MAX_CLIPS) { skippedFull++; continue }
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                showError("Imported a clip but could not keep permission for it after restart: ${e.message}")
            }
            clipUris.add(uri); clipNames.add(displayName(uri)); clipSpecs.add(null)
            added++
        }
        if (added > 0) onClipListChanged("Imported $added clip(s). " +
            "Check the order matches your shots, then Join into film.")
        if (skippedFull > 0) showError(
            "$skippedFull clip(s) not imported — a film holds at most " +
                "${Joiner.MAX_CLIPS} clips.")
        else if (added > 0) clearError()
        renderClips()
        probeClipsAsync()
    }

    private fun displayName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) ?: uri.lastPathSegment ?: "clip" else "clip"
            } ?: (uri.lastPathSegment ?: "clip")
        } catch (e: Exception) { uri.lastPathSegment ?: "clip" }
    }

    /** Any change to the clip list makes a previous join stale. */
    private fun onClipListChanged(status: String) {
        if (joinedFile != null) {
            joinedFile = null; joinedDurationUs = 0L
            savedFilmUri = null; savedFilmLocation = ""
            persistJoinedState()
            renderFilmstrip()
        }
        saveClips()
        if (project != null) saveProject(showOk = false)
        if (::joinStatusView.isInitialized) joinStatusView.text = status
    }

    private fun moveClip(from: Int, delta: Int) {
        if (joining.get()) { showError("Wait for the join to finish, or cancel it first."); return }
        val order = clipUris.indices.toList()
        val movedOrder = Joiner.moved(order, from, delta)
        if (movedOrder == order) return
        val uris = movedOrder.map { clipUris[it] }
        val names = movedOrder.map { clipNames[it] }
        val specs = movedOrder.map { clipSpecs.getOrNull(it) }
        clipUris.clear(); clipUris.addAll(uris)
        clipNames.clear(); clipNames.addAll(names)
        clipSpecs.clear(); clipSpecs.addAll(specs)
        onClipListChanged("Clip order changed — this is the film order.")
        renderClips()
    }

    private fun removeClip(index: Int) {
        if (joining.get()) { showError("Wait for the join to finish, or cancel it first."); return }
        if (index !in clipUris.indices) return
        val name = clipNames.getOrNull(index) ?: "clip"
        clipProbeErrors.remove(clipUris[index])
        clipUris.removeAt(index); clipNames.removeAt(index)
        if (index < clipSpecs.size) clipSpecs.removeAt(index)
        onClipListChanged("Removed $name.")
        renderClips()
    }

    /** Read duration/resolution/fps/audio for clips not probed yet. */
    private fun probeClipsAsync() {
        val todo = clipUris.mapIndexedNotNull { i, uri ->
            if (clipSpecs.getOrNull(i) == null && uri !in clipProbeErrors)
                uri to (clipNames.getOrNull(i) ?: "clip") else null
        }
        if (todo.isEmpty()) return
        Thread {
            for ((uri, name) in todo) {
                try {
                    val probed = FilmJoiner.probe(this, uri, name)
                    uiHandler.post {
                        val idx = clipUris.indexOf(uri)
                        if (idx >= 0) {
                            while (clipSpecs.size <= idx) clipSpecs.add(null)
                            clipSpecs[idx] = probed.spec
                            renderClips()
                        }
                    }
                } catch (e: Throwable) {
                    uiHandler.post {
                        clipProbeErrors[uri] = e.message ?: "Could not read clip"
                        renderClips()
                    }
                }
            }
        }.start()
    }

    private fun smallClipButton(label: String, description: String,
                                onClick: () -> Unit): Button =
        Design.secondaryButton(this, label, onClick).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = Design.dp(this@MainActivity, Design.SP_S)
            }
            contentDescription = description
            textSize = 14f
        }

    private fun renderClips() {
        if (!::clipsBox.isInitialized) return
        clipsBox.removeAllViews()
        if (clipUris.isEmpty()) {
            clipsBox.addView(Design.body(this,
                "No clips imported yet. Generate your 5 shots in Flow, " +
                    "download them, then import them here in shot order.",
                Design.SILVER))
        }
        // Filmstrip of imported clips (+ joined state at the end).
        if (clipUris.isNotEmpty()) {
            val strip = Design.row(this)
            clipUris.forEachIndexed { i, _ ->
                val frame = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = Design.bg(this@MainActivity, Design.RAISED,
                        Design.R_INPUT, Design.ACCENT)
                    minimumHeight = Design.dp(this@MainActivity, 52)
                    val pad = Design.dp(this@MainActivity, Design.SP_XS)
                    setPadding(pad, pad, pad, pad)
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i > 0) leftMargin =
                            Design.dp(this@MainActivity, Design.SP_S)
                    }
                    contentDescription = "Clip ${i + 1} of ${clipUris.size}"
                }
                frame.addView(Design.text(this, "${i + 1}", 17f,
                    Design.SILVER, bold = true).apply {
                    gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
                })
                frame.addView(Design.text(this,
                    clipSpecs.getOrNull(i)?.let {
                        Joiner.formatDurationUs(it.durationUs) } ?: "…",
                    10.5f, Design.SILVER_DIM, bold = true).apply {
                    gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
                })
                strip.addView(frame)
            }
            if (joinedFile?.exists() == true) {
                val done = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = Design.bg(this@MainActivity,
                        Design.GREEN_SOFT, Design.R_INPUT, Design.GREEN)
                    minimumHeight = Design.dp(this@MainActivity, 52)
                    val pad = Design.dp(this@MainActivity, Design.SP_XS)
                    setPadding(pad, pad, pad, pad)
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = Design.dp(this@MainActivity, Design.SP_S)
                    }
                    contentDescription = "Joined film ready"
                }
                done.addView(Design.text(this, "FILM", 13f, Design.GREEN,
                    bold = true).apply {
                    gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
                })
                done.addView(Design.text(this,
                    Joiner.formatDurationUs(joinedDurationUs), 10.5f,
                    Design.SILVER, bold = true).apply {
                    gravity = Gravity.CENTER; layoutParams = Design.wrapWrap()
                })
                strip.addView(done)
            }
            clipsBox.addView(strip)
            clipsBox.addView(Design.spacer(this, Design.SP_M))
        }
        clipUris.forEachIndexed { i, uri ->
            val spec = clipSpecs.getOrNull(i)
            val row = Design.row(this)
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f)
            }
            labels.addView(Design.text(this,
                "${i + 1}. ${clipNames.getOrNull(i) ?: "clip"}",
                14.5f, Design.SILVER, bold = true))
            labels.addView(Design.text(this,
                spec?.let { Joiner.clipMetaLine(it) }
                    ?: clipProbeErrors[uri]
                    ?: "reading clip info…",
                12.5f,
                if (clipProbeErrors.containsKey(uri)) Design.RED
                else Design.SILVER_DIM))
            row.addView(labels)
            row.addView(smallClipButton("↑", "Move clip ${i + 1} earlier") {
                moveClip(i, -1)
            })
            row.addView(smallClipButton("↓", "Move clip ${i + 1} later") {
                moveClip(i, 1)
            })
            row.addView(smallClipButton("✕", "Remove clip ${i + 1}") {
                removeClip(i)
            })
            clipsBox.addView(row)
            clipsBox.addView(Design.spacer(this, Design.SP_S))
        }
        val knownSpecs = clipSpecs.filterNotNull()
        val totalUs = Joiner.totalDurationUs(knownSpecs.map { it.durationUs })
        if (clipUris.isNotEmpty()) {
            clipsBox.addView(Design.body(this,
                if (knownSpecs.size == clipUris.size)
                    "Total film: ${Joiner.formatDurationUs(totalUs)} " +
                        "(${clipUris.size} clip(s), order above = film order)"
                else "Reading clip info… (${knownSpecs.size}/${clipUris.size})",
                Design.SILVER))
            clipsBox.addView(Design.spacer(this, Design.SP_M))
        }
        clipsBox.addView(Design.secondaryButton(this,
            "Import downloaded clips (${clipUris.size}/${Joiner.MAX_CLIPS})") {
            importClips()
        })
        clipsBox.addView(Design.spacer(this, Design.SP_S))
        if (joining.get()) {
            clipsBox.addView(Design.dangerButton(this,
                if (joinCancel.get()) "Cancelling join…" else "Cancel join") {
                joinCancel.set(true)
                joinStatusView.text = "Cancelling join…"
                renderClips()
            })
        } else {
            clipsBox.addView(Design.primaryButton(this,
                if (totalUs > 0 && knownSpecs.size == clipUris.size &&
                    clipUris.size >= Joiner.MIN_CLIPS)
                    "Join into film · ${Joiner.formatDurationUs(totalUs)}"
                else "Join into film") {
                joinClips()
            })
        }
        val joined = joinedFile
        if (joined != null && joined.exists() && !joining.get()) {
            clipsBox.addView(Design.spacer(this, Design.SP_M))
            clipsBox.addView(Design.statusPill(this,
                "Joined film ready · ${Joiner.formatDurationUs(joinedDurationUs)}",
                Design.GREEN, Design.GREEN_SOFT))
            clipsBox.addView(Design.spacer(this, Design.SP_S))
            clipsBox.addView(Design.body(this,
                "${joined.name} · ${joined.length() / 1024} KB" +
                    if (savedFilmUri != null)
                        "\nSaved: $savedFilmLocation"
                    else "\nNot saved to gallery yet.",
                Design.SILVER))
            clipsBox.addView(Design.spacer(this, Design.SP_S))
            clipsBox.addView(Design.primaryButton(this,
                if (savingFilm.get()) "Saving to gallery…"
                else if (savedFilmUri != null) "Save to gallery again"
                else "Save to gallery") {
                saveJoinedToGallery()
            })
            clipsBox.addView(Design.spacer(this, Design.SP_S))
            val shareRow = Design.row(this)
            shareRow.addView(Design.secondaryButton(this, "Share film") {
                shareJoinedFilm()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            shareRow.addView(smallClipButton("Open film",
                "Open joined film in gallery or player") {
                openJoinedFilm()
            })
            clipsBox.addView(shareRow)
        }
        clipsBox.addView(Design.spacer(this, Design.SP_S))
        clipsBox.addView(Design.secondaryButton(this, "Share clips in order") {
            shareClips()
        })
    }

    private fun joinClips() {
        if (joining.get()) {
            showError("A join is already running — wait or cancel it.")
            return
        }
        if (clipUris.size < Joiner.MIN_CLIPS) {
            showError("Import at least ${Joiner.MIN_CLIPS} downloaded " +
                "clips first, in film order, then join.")
            return
        }
        val unreadable = clipUris.firstOrNull { it in clipProbeErrors }
        if (unreadable != null) {
            showError(clipProbeErrors[unreadable]
                ?: "A clip could not be read — remove it and import again.")
            return
        }
        val specs = clipSpecs.filterNotNull()
        if (specs.size != clipUris.size) {
            showError("Still reading clip info — wait a moment, then join.")
            probeClipsAsync()
            return
        }
        val problems = Joiner.mismatches(specs)
        if (problems.isNotEmpty()) {
            val msg = problems.joinToString("\n") +
                "\nNothing was joined. FlowMobile joins losslessly " +
                "only — it does not re-encode mismatched clips."
            joinStatusView.text = msg
            showError(msg)
            return
        }
        clearError()
        val uris = clipUris.toList()
        val names = clipNames.toList()
        val title = project?.title?.takeIf { it.isNotBlank() }
            ?: project?.topic ?: "FlowMobile film"
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(File(filesDir, "joined"),
            Joiner.filmFileName(title, stamp))
        if (!joining.compareAndSet(false, true)) return
        joinCancel.set(false)
        joinProgress.visibility = View.VISIBLE
        joinProgress.progress = 0
        joinStatusView.text = "Joining ${uris.size} clips losslessly…"
        renderClips()
        Thread {
            try {
                val result = FilmJoiner.join(this, uris, names, outFile,
                    onProgress = { percent, segment, total ->
                        uiHandler.post {
                            joinProgress.progress = percent
                            joinStatusView.text =
                                "Joining clip $segment of $total… $percent%"
                        }
                    },
                    isCancelled = { joinCancel.get() })
                uiHandler.post {
                    joining.set(false)
                    joinProgress.visibility = View.GONE
                    joinedFile = result.file
                    joinedDurationUs = result.durationUs
                    savedFilmUri = null; savedFilmLocation = ""
                    persistJoinedState()
                    joinStatusView.text =
                        "Joined film ready: ${result.file.name} · " +
                            "${Joiner.formatDurationUs(result.durationUs)} · " +
                            "${Joiner.formatBytes(result.sizeBytes)}.\n" +
                            "Quality kept 100% — no compression, " +
                            "${result.width}×${result.height} kept, " +
                            "size ${result.sizePercent}% of clips. " +
                            "Now Save to gallery."
                    Toast.makeText(this, "Film joined — " +
                        Joiner.formatDurationUs(result.durationUs),
                        Toast.LENGTH_LONG).show()
                    renderClips(); renderFilmstrip()
                }
            } catch (e: Throwable) {
                uiHandler.post {
                    val wasCancelled = joinCancel.get()
                    joining.set(false)
                    joinProgress.visibility = View.GONE
                    val msg = e.message ?: "Join failed."
                    joinStatusView.text = msg
                    if (wasCancelled && msg.contains("cancelled", true)) {
                        Toast.makeText(this, "Join cancelled — no file saved",
                            Toast.LENGTH_LONG).show()
                    } else {
                        showError(msg)
                    }
                    renderClips()
                }
            }
        }.start()
    }

    private fun saveJoinedToGallery() {
        val file = joinedFile
        if (file == null || !file.exists()) {
            showError("Join the clips into a film first, then save.")
            return
        }
        if (!savingFilm.compareAndSet(false, true)) return
        joinStatusView.text = "Saving to gallery…"
        renderClips()
        Thread {
            try {
                val saved = FilmJoiner.saveToGallery(this, file, file.name)
                uiHandler.post {
                    savingFilm.set(false)
                    savedFilmUri = saved.uri
                    savedFilmLocation = saved.locationText
                    persistJoinedState()
                    joinStatusView.text =
                        if (saved.inGallery)
                            "Saved to gallery: ${saved.displayName}\n" +
                                "Find it in ${saved.locationText}."
                        else "Saved: ${saved.displayName}\n${saved.locationText}."
                    Toast.makeText(this,
                        if (saved.inGallery) "Saved to gallery — Movies/FlowMobile"
                        else "Saved in app Movies folder",
                        Toast.LENGTH_LONG).show()
                    renderClips(); renderFilmstrip()
                }
            } catch (e: Throwable) {
                uiHandler.post {
                    savingFilm.set(false)
                    val msg = e.message ?: "Save failed."
                    joinStatusView.text = msg
                    showError(msg)
                    renderClips()
                }
            }
        }.start()
    }

    private fun joinedShareUri(): Uri? {
        savedFilmUri?.let { return it }
        val file = joinedFile ?: return null
        if (!file.exists()) return null
        return try { JoinedFilmProvider.uriFor(this, file) }
        catch (e: Exception) { null }
    }

    private fun shareJoinedFilm() {
        val uri = joinedShareUri()
        if (uri == null) { showError("Join the clips into a film first, then share."); return }
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = Joiner.MIME_MP4
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(contentResolver, "FlowMobile film", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share joined film"))
        } catch (e: Exception) {
            showError("Share failed: ${e.message}")
        }
    }

    private fun openJoinedFilm() {
        val uri = joinedShareUri()
        if (uri == null) { showError("Join the clips into a film first, then open."); return }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, Joiner.MIME_MP4)
                clipData = ClipData.newUri(contentResolver, "FlowMobile film", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open film with"))
        } catch (e: Exception) {
            showError("No gallery/player could open the film: ${e.message}. " +
                "Use Share film instead.")
        }
    }

    private fun shareClips() {
        if (clipUris.isEmpty()) { showError("Import clips first, then share."); return }
        try {
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "video/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(clipUris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share clips in order"))
        } catch (e: Exception) {
            showError("Share failed: ${e.message}")
        }
    }

    /** Clip list persists on its own — joining must work even with
     *  no saved project (old bug: clips only saved inside a project). */
    private fun saveClips() {
        try {
            val json = JSONObject().apply {
                put("clipNames", JSONArray(clipNames))
                put("clipUris", JSONArray(clipUris.map { it.toString() }))
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_CLIPS, json.toString()).apply()
        } catch (e: Exception) {
            showError("Could not save clip list: ${e.message}")
        }
    }

    private fun loadClips() {
        try {
            val raw = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_CLIPS, null) ?: return
            val json = JSONObject(raw)
            val savedUris = json.optJSONArray("clipUris") ?: return
            val savedNames = json.optJSONArray("clipNames")
            clipUris.clear(); clipNames.clear(); clipSpecs.clear()
            for (i in 0 until minOf(savedUris.length(), Joiner.MAX_CLIPS)) {
                val uri = Uri.parse(savedUris.optString(i))
                if (uri.scheme == "content" && uri !in clipUris) {
                    clipUris.add(uri)
                    clipNames.add(savedNames?.optString(i)
                        ?.ifBlank { "clip" } ?: "clip")
                    clipSpecs.add(null)
                }
            }
            restoreJoinedState()
            probeClipsAsync()
        } catch (e: Exception) {
            showError("Saved clip list was damaged and ignored: ${e.message}")
        }
    }

    private fun persistJoinedState() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_JOINED_NAME, joinedFile?.name ?: "")
            .putLong(KEY_JOINED_DURATION, joinedDurationUs)
            .putString(KEY_SAVED_URI, savedFilmUri?.toString() ?: "")
            .putString(KEY_SAVED_LOCATION, savedFilmLocation)
            .apply()
    }

    private fun restoreJoinedState() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val name = prefs.getString(KEY_JOINED_NAME, "") ?: ""
        // Clean stale .part files from a join killed by process death.
        try {
            File(filesDir, "joined").listFiles()
                ?.filter { it.name.endsWith(".part") }
                ?.forEach { it.delete() }
        } catch (e: Throwable) { }
        if (name.isNotBlank() && name.endsWith(".mp4") &&
            !name.contains('/') && !name.contains("..")) {
            val file = File(File(filesDir, "joined"), name)
            if (file.exists() && file.length() > 0L &&
                prefs.getLong(KEY_JOINED_DURATION, 0L) > 0L) {
                joinedFile = file
                joinedDurationUs = prefs.getLong(KEY_JOINED_DURATION, 0L)
                val saved = prefs.getString(KEY_SAVED_URI, "") ?: ""
                if (saved.isNotBlank()) savedFilmUri = Uri.parse(saved)
                savedFilmLocation =
                    prefs.getString(KEY_SAVED_LOCATION, "") ?: ""
            }
        }
    }

    private fun saveProject(showOk: Boolean) {
        val p = project
        if (p == null) { if (showOk) showError("No plan to save yet — make a plan first."); return }
        try {
            syncEditors()
            // Merge disk statuses (red team: whole-blob save overwrote
            // a generated status marked by the auto service).
            try {
                val diskRaw = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getString(KEY_PROJECT, null)
                if (!diskRaw.isNullOrBlank()) {
                    val diskShots = JSONObject(diskRaw).optJSONArray("shots")
                    if (diskShots != null) {
                        val rank = mapOf("planned" to 0, "copied" to 1,
                            "failed" to 2, "generated" to 3, "downloaded" to 4)
                        for (i in 0 until diskShots.length()) {
                            val ds = diskShots.getJSONObject(i)
                            val shot = p.shots.firstOrNull {
                                it.index == ds.optInt("index", -1) } ?: continue
                            val diskStatus = ds.optString("status", "")
                            if ((rank[diskStatus] ?: -1) > (rank[shot.status] ?: -1)) {
                                shot.status = diskStatus
                            }
                        }
                    }
                }
            } catch (e: Exception) { /* merge is best-effort */ }
            val json = JSONObject().apply {
                put("topic", if (::topicInput.isInitialized)
                    topicInput.text.toString().ifBlank { p.topic } else p.topic)
                put("character", if (::characterInput.isInitialized)
                    characterInput.text.toString().ifBlank { p.characterLock } else p.characterLock)
                put("style", if (::styleInput.isInitialized)
                    styleInput.text.toString().ifBlank { p.styleLock } else p.styleLock)
                put("aspect", p.aspect)
                put("genre", p.genre); put("story", p.story)
                put("title", p.title); put("logline", p.logline)
                put("bible", p.bible); put("script", p.script); put("kind", p.kind)
                put("seedOffset", p.seedOffset)
                put("shots", JSONArray().apply {
                    p.shots.forEach { s -> put(JSONObject().apply {
                        put("index", s.index); put("beat", s.beat); put("title", s.title)
                        put("imagePrompt", s.imagePrompt); put("videoPrompt", s.videoPrompt)
                        put("status", s.status)
                        put("script", s.script)
                        put("continuityIn", s.continuityIn)
                        put("continuityOut", s.continuityOut)
                        put("dialogue", JSONArray().apply {
                            s.dialogue.forEach { d -> put(JSONObject().apply {
                                put("speaker", d.speaker); put("line", d.line)
                                put("delivery", d.delivery)
                            }) }
                        })
                    }) }
                })
                put("clipNames", JSONArray(clipNames))
                put("clipUris", JSONArray(clipUris.map { it.toString() }))
            }
            val saved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_PROJECT, json.toString()).commit()
            if (saved) lastLoadedHash = json.toString().hashCode()
            if (showOk) Toast.makeText(this,
                if (saved) "Project saved on this phone"
                else "Save FAILED (storage full?) — project not saved",
                Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            showError("Save failed: ${e.message}")
        }
    }


    private fun loadProject(silentIfNone: Boolean = false) {
        try {
            val raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PROJECT, null)
            if (raw.isNullOrBlank()) {
                if (!silentIfNone) showError("No saved project on this phone yet.")
                return
            }
            if (silentIfNone && raw.hashCode() == lastLoadedHash && project != null) return
            if (raw.length > 500_000) throw IllegalStateException("saved project oversized")
            val dirtyTopic = if (::topicInput.isInitialized) topicInput.text.toString() else ""
            val dirtyCharacter = if (::characterInput.isInitialized) characterInput.text.toString() else ""
            val dirtyStyle = if (::styleInput.isInitialized) styleInput.text.toString() else ""
            // Preserve unsaved prompt edits when reloading the same film
            // (auto service status change must not wipe editor work).
            val editedPrompts = if (project != null && promptEditors.isNotEmpty())
                promptEditors.map { it.first.text.toString() to it.second.text.toString() }
            else emptyList()
            val editedForTopic = project?.topic
            val editedForSeed = project?.seedOffset
            val json = JSONObject(raw)
            val shotsJson = json.getJSONArray("shots")
            if (shotsJson.length() !in 1..5) {
                throw IllegalStateException("saved shot count ${shotsJson.length()} invalid")
            }
            val shots = (0 until shotsJson.length()).map { i ->
                val s = shotsJson.getJSONObject(i)
                val dialogueJson = s.optJSONArray("dialogue")
                val dialogue = if (dialogueJson == null) emptyList() else
                    (0 until dialogueJson.length()).map { j ->
                        val d = dialogueJson.getJSONObject(j)
                        DialogueLine(d.optString("speaker"), d.optString("line"),
                            d.optString("delivery"))
                    }
                ShotPlan(s.getInt("index"), s.getString("beat"), s.getString("title"),
                    s.getString("imagePrompt"), s.getString("videoPrompt"), s.getString("status"),
                    script = s.optString("script", ""),
                    dialogue = dialogue,
                    continuityIn = s.optString("continuityIn", ""),
                    continuityOut = s.optString("continuityOut", ""))
            }
            aspect = json.optString("aspect", "9:16")
            updateSegmented()
            project = ProjectPlan(json.getString("topic"), json.getString("character"),
                json.getString("style"), aspect, json.optString("genre", "drama"),
                json.getString("story"), shots,
                title = json.optString("title", ""),
                logline = json.optString("logline", ""),
                bible = json.optString("bible", ""),
                // Old saves have only "story": use it as the script.
                script = json.optString("script", json.optString("story", "")),
                kind = json.optString("kind", ""),
                seedOffset = json.optInt("seedOffset", 0))
            // Preserve unsaved edits (red team: onResume load wiped them).
            topicInput.setText(dirtyTopic.ifBlank { project!!.topic })
            characterInput.setText(dirtyCharacter.ifBlank { project!!.characterLock })
            styleInput.setText(dirtyStyle.ifBlank { project!!.styleLock })
            // Clips live in their own store now (loadClips); adopt the
            // project-embedded list only as a one-time migration so an
            // onResume reload can never wipe reorder/remove edits.
            if (clipUris.isEmpty()) {
                val savedUris = json.optJSONArray("clipUris")
                val savedNames = json.optJSONArray("clipNames")
                if (savedUris != null) {
                    for (i in 0 until minOf(savedUris.length(), Joiner.MAX_CLIPS)) {
                        val uri = Uri.parse(savedUris.optString(i))
                        if (uri.scheme == "content" && uri !in clipUris) {
                            clipUris.add(uri)
                            clipNames.add(savedNames?.optString(i)?.ifBlank { "clip" } ?: "clip")
                            clipSpecs.add(null)
                        }
                    }
                    if (clipUris.isNotEmpty()) { saveClips(); probeClipsAsync() }
                }
            }
            if (editedPrompts.isNotEmpty() && editedForTopic == project!!.topic &&
                editedForSeed == project!!.seedOffset) {
                editedPrompts.forEachIndexed { i, (img, vid) ->
                    if (i < project!!.shots.size) {
                        if (img.isNotBlank()) project!!.shots[i].imagePrompt = img
                        if (vid.isNotBlank()) project!!.shots[i].videoPrompt = vid
                    }
                }
            }
            lastLoadedHash = raw.hashCode()
            renderAll(); clearError()
            if (!silentIfNone) Toast.makeText(this, "Saved project loaded", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // Quarantine corrupt save so it does not error on every resume.
            try {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val bad = prefs.getString(KEY_PROJECT, null)
                if (bad != null) {
                    prefs.edit().putString("project_json_bad", bad)
                        .remove(KEY_PROJECT).commit()
                }
            } catch (ignored: Exception) { }
            showError("Load failed (saved data damaged, quarantined): ${e.message}. Make a new plan to continue.")
        }
    }


    private fun runSelfTest() {
        val lines = mutableListOf<String>()
        // 1. Planner
        try {
            val test = Planner.plan("a mountain village boy", "boy, red jacket", "cinematic", "9:16")
            val lockOk = test.shots.all { "red jacket" in it.videoPrompt && "red jacket" in it.imagePrompt }
            val scriptWords = test.script.split(Regex("\\s+")).count { it.isNotBlank() }
            val dialogueOk = test.shots.all { it.dialogue.isNotEmpty() }
            val chainOk = (0 until test.shots.lastIndex).all {
                test.shots[it].continuityOut == test.shots[it + 1].continuityIn &&
                    test.shots[it].continuityOut.isNotBlank()
            }
            val bannedOk = Planner.BANNED_PHRASES.none { it in test.script.lowercase() }
            lines.add(if (test.shots.size == 5 && test.totalCredits == 50 && lockOk &&
                scriptWords >= 700 && dialogueOk && chainOk && bannedOk)
                "✓ Planner: 5 shots, 50 credits, lock in every prompt, script $scriptWords words, " +
                    "dialogue + verbatim continuity chain, no banned AI-cliche phrases"
            else "✗ Planner FAILED: shots=${test.shots.size} credits=${test.totalCredits} lock=$lockOk " +
                "scriptWords=$scriptWords dialogue=$dialogueOk chain=$chainOk bannedOk=$bannedOk")
        } catch (e: Exception) { lines.add("✗ Planner crashed: ${e.message}") }
        // 2. Clipboard
        lines.add(try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val prior = cm.primaryClip
            cm.setPrimaryClip(ClipData.newPlainText("selftest", "flowmobile-selftest"))
            val ok = cm.primaryClip?.getItemAt(0)?.text?.toString() == "flowmobile-selftest"
            if (prior != null) cm.setPrimaryClip(prior)
            else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            if (ok) "✓ Clipboard copy/read works (your old clipboard restored)"
            else "✗ Clipboard read-back mismatch — copy prompts by long-press"
        } catch (e: Exception) { "✗ Clipboard failed: ${e.message}" })
        // 3. Flow app installed? Else browser can open Flow (does not open it, spends nothing)
        lines.add(try {
            if (packageManager.getLaunchIntentForPackage(FLOW_APP_PACKAGE) != null)
                "✓ Official Google Flow app is installed — prompts will open there"
            else {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(FLOW_URL))
                if (packageManager.resolveActivity(intent, 0) != null)
                    "✓ Flow app not found, but a browser can open flow.google.com (not opened by this test)"
                else "✗ No Flow app and no browser for flow.google.com — install Google Flow or enable Chrome"
            }
        } catch (e: Exception) { "✗ Flow app/browser check failed: ${e.message}" })
        // 4. Local storage round-trip
        lines.add(try {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            prefs.edit().putString("selftest", "ok").commit()
            if (prefs.getString("selftest", null) == "ok") "✓ Local save/load storage works"
            else "✗ Local storage read-back mismatch"
        } catch (e: Exception) { "✗ Local storage failed: ${e.message}" })
        // 5. Accessibility service actually alive (heartbeat, not just the toggle)
        val age = AutoRun.heartbeatAgeMs(this)
        lines.add(when {
            age < 0L -> "✗ Auto service never seen alive — enable FlowMobile Auto: Settings → Additional settings → " +
                "Accessibility → Installed apps → FlowMobile Auto → ON → Allow"
            age <= AutoRun.HEARTBEAT_FRESH_MS ->
                "✓ Auto accessibility service alive (heartbeat ${age / 1000}s ago)"
            else -> "✗ Auto service NOT alive (heartbeat ${age / 1000}s ago) — check Accessibility is still on " +
                "and FlowMobile battery is Unrestricted (ColorOS kills services)"
        })
        // 6. Auto queue state
        val q = AutoRun.load(this)
        lines.add(
            if (q.armed) "✓ Auto queue: ARMED, phase ${q.phase}, shot ${q.currentShot?.index} " +
                "(${q.pos + 1} of ${q.shots.size}), up to ${q.totalCredits} credits — STOP AUTO-RUN disarms"
            else "✓ Auto queue: idle/off (last stop: ${q.stopReason.ifBlank { "none" }})"
        )
        // 7. Joiner pure logic (timestamp math / mismatch / filename)
        lines.add(try {
            val offsets = Joiner.segmentOffsetsUs(
                listOf(8_000_000L, 8_000_000L, 8_000_000L))
            val name = Joiner.filmFileName("The Boy Who Flew!", "20261217_1830")
            val spec = Joiner.ClipSpec("a.mp4", 8_000_000L, "video/avc",
                720, 1280, 24, 0, 1, "audio/mp4a-latm", 48000, 2, 2)
            val mismatch = Joiner.mismatches(
                listOf(spec, spec.copy(name = "b.mp4", width = 1080)))
            if (offsets == listOf(0L, 8_000_000L, 16_000_000L) &&
                name == "The_Boy_Who_Flew_20261217_1830.mp4" &&
                mismatch.size == 1 &&
                Joiner.GALLERY_RELATIVE_PATH == "Movies/FlowMobile")
                "✓ Joiner: concat offsets, mismatch refusal, filename, " +
                    "gallery path Movies/FlowMobile all check out"
            else "✗ Joiner self-check mismatch — do not trust joining"
        } catch (e: Exception) { "✗ Joiner self-check crashed: ${e.message}" })
        // 8. Safety surface
        lines.add("✓ Safety by design: no INTERNET permission, no WebView, auto taps only inside the Flow app, " +
            "only while armed, + New once per run, Create=navigation only, Veo 3.1 Video mode verified, " +
            "exact/geometric submit, once per shot")
        lines.add("Note: calibrated to your 17 Dec Flow screenshots + recordings (home + New, Loading, " +
            "Create opens composer, Video tab + Veo 3.1 - Lite, settings sheet header 10 AI credits " +
            "at x1 / Omni 24 never used, arrow submits, Generating card, failed/refunded card stops). " +
            AutoRun.CREDIT_NOTE + " " + AutoRun.IMAGE_CREDIT_NOTE + " Still unknown: submit arrow " +
            "description, download path from a finished video card, and the animate/reference path " +
            "from a finished image card. Auto submit/download/animate are untested on this phone " +
            "until you run them (1 shot first, account you can afford to lose).")
        selfTestView.text = lines.joinToString("\n")
    }
}
