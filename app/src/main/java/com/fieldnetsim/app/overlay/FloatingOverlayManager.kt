package com.fieldnetsim.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.fieldnetsim.app.model.EngineStats
import com.fieldnetsim.app.model.ImpairmentConfig
import com.fieldnetsim.app.model.OverlayStyle
import com.fieldnetsim.app.model.SimPrefs
import com.fieldnetsim.app.model.SimPresets
import com.fieldnetsim.app.model.SimStateBus
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * High-speed Android WindowManager floating overlay supporting:
 * 1) Scrollable ▾ dropdown menu (works at ANY screen position inside any app!)
 * 2) Clean mutually-exclusive Trigger Modes:
 *    - Tap Toggle (0ms ACTION_DOWN when locked)
 *    - Push-to-Hold (finger ON = 0ms ON, finger OFF = 0ms Normal — never hijacked by Combo!)
 *    - Click-Through Combo (fires on ACTION_UP only when Accessibility helper is truly active)
 * 3) Lock / Unlock Position right inside the ▾ dropdown menu (and Stream Deck header)
 * 4) Adjustable Opacity & Scale
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onToggleArmed: () -> Unit,
    private val onApplyConfig: (ImpairmentConfig) -> Unit,
    private val onRestoreNormal: () -> Unit,
    private val onOverlayPrefsChanged: () -> Unit = {}
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = SimPrefs(context)

    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentStyle: OverlayStyle = OverlayStyle.FIELD_PILL
    private var currentScale: Float = 1.0f
    private var lastStats: EngineStats = EngineStats()
    private val comboInFlight = AtomicBoolean(false)
    private var holdSessionActive = false

    // Field Pill references
    private var pillDot: View? = null
    private var pillTitle: TextView? = null
    private var pillSub: TextView? = null
    private var pillContainer: LinearLayout? = null
    private var presetDrawerScroll: ScrollView? = null
    private var drawerLockBtn: TextView? = null
    private var drawerHoldBtn: TextView? = null
    private var drawerComboBtn: TextView? = null
    private var drawerOpen = false

    // Stream Deck references
    private var deckStatusText: TextView? = null
    private var deckLockBtn: TextView? = null
    private var deckBody: LinearLayout? = null
    private var deckCollapsed = false
    private var deckBtnNormal: TextView? = null
    private var deckBtnJitter: TextView? = null
    private var deckBtnLowUp: TextView? = null
    private var deckBtnDrop: TextView? = null

    fun show(style: OverlayStyle, stats: EngineStats) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            lastStats = stats
            val desiredScale = prefs.getOverlayScale()
            val desiredAlpha = prefs.getOverlayAlpha()

            if (rootView != null && currentStyle == style && abs(currentScale - desiredScale) < 0.01f) {
                rootView?.alpha = desiredAlpha
                refreshMenuButtons()
                renderStats(stats)
                return@post
            }

            removeOverlayLocked()
            currentStyle = style
            currentScale = desiredScale
            drawerOpen = false
            deckCollapsed = false

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = prefs.getOverlayX(dp(16))
                y = prefs.getOverlayY(dp(140))
            }
            layoutParams = params

            val view = when (style) {
                OverlayStyle.FIELD_PILL -> buildFieldPillView(params)
                OverlayStyle.STREAM_DECK -> buildStreamDeckView(params)
            }
            view.alpha = desiredAlpha
            rootView = view
            runCatching {
                wm.addView(view, params)
                SimStateBus.updateOverlayVisible(true)
                refreshMenuButtons()
                renderStats(stats)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            removeOverlayLocked()
        }
    }

    fun updateStats(stats: EngineStats) {
        mainHandler.post {
            lastStats = stats
            if (rootView != null) {
                renderStats(stats)
            }
        }
    }

    private fun removeOverlayLocked() {
        rootView?.let { v ->
            runCatching { wm.removeView(v) }
        }
        rootView = null
        pillDot = null
        pillTitle = null
        pillSub = null
        pillContainer = null
        presetDrawerScroll = null
        drawerLockBtn = null
        drawerHoldBtn = null
        drawerComboBtn = null
        deckStatusText = null
        deckLockBtn = null
        deckBody = null
        deckBtnNormal = null
        deckBtnJitter = null
        deckBtnLowUp = null
        deckBtnDrop = null
        comboInFlight.set(false)
        holdSessionActive = false
        SimStateBus.updateOverlayVisible(false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildFieldPillView(params: WindowManager.LayoutParams): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdp(12), sdp(8), sdp(10), sdp(8))
            background = roundedBg(0xEB0E1624.toInt(), 0xFF22C55E.toInt(), sdp(24), dp(2))
            elevation = dp(8).toFloat()
        }
        pillContainer = pill

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(sdp(12), sdp(12)).apply {
                marginEnd = sdp(8)
            }
            background = circleBg(0xFF22C55E.toInt())
        }
        pillDot = dot
        pill.addView(dot)

        val mainTapArea = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, sdp(6), 0)
        }
        val title = TextView(context).apply {
            text = "NORMAL"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * currentScale)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        val sub = TextView(context).apply {
            text = "Tap to trigger test"
            setTextColor(0xFF94A3B8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f * currentScale)
            includeFontPadding = false
        }
        pillTitle = title
        pillSub = sub
        mainTapArea.addView(title)
        mainTapArea.addView(sub)
        pill.addView(mainTapArea)

        val chevron = TextView(context).apply {
            text = "▾"
            setTextColor(0xFFCBD5E1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * currentScale)
            setPadding(sdp(12), sdp(4), sdp(6), sdp(4))
            setOnClickListener {
                drawerOpen = !drawerOpen
                presetDrawerScroll?.visibility = if (drawerOpen) View.VISIBLE else View.GONE
                text = if (drawerOpen) "▴" else "▾"
                refreshMenuButtons()
            }
        }
        pill.addView(chevron)

        attachFastTouchHoldAndDrag(
            target = mainTapArea,
            params = params,
            onInstantTapDown = { rawX, rawY -> handleInstantTapDown(mainTapArea, rawX, rawY) },
            onTapUpForCombo = { rawX, rawY -> handleComboTapUp(mainTapArea, rawX, rawY) },
            onHoldPress = { handleHoldStart(mainTapArea) },
            onHoldRelease = { handleHoldEnd() }
        )
        wrapper.addView(pill)

        // Scrollable dropdown menu under the arrow button (capped height so it ALWAYS scrolls cleanly!)
        val maxDrawerHeight = (context.resources.displayMetrics.heightPixels * 0.42f)
            .toInt()
            .coerceIn(dp(220), dp(340))

        val drawerScroll = ScrollView(context).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            background = roundedBg(0xF50F172A.toInt(), 0xFF334155.toInt(), dp(16), dp(1))
            layoutParams = LinearLayout.LayoutParams(
                dp(235),
                maxDrawerHeight
            ).apply {
                topMargin = dp(6)
            }
        }
        presetDrawerScroll = drawerScroll

        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        fun closeDrawer() {
            drawerOpen = false
            drawerScroll.visibility = View.GONE
            chevron.text = "▾"
        }

        // 1) Lock / Unlock Position
        val lockBtn = makeDrawerButton("Lock Position (Instant Tap)", 0xFF38BDF8.toInt()) {
            val nextLocked = !prefs.isOverlayLocked()
            prefs.setOverlayLocked(nextLocked)
            refreshMenuButtons()
            renderStats(lastStats)
            onOverlayPrefsChanged()
            closeDrawer()
        }
        drawerLockBtn = lockBtn
        drawer.addView(lockBtn)

        // 2) Push-to-Hold mode (auto-locks AND disables Combo so Push-to-Hold works at 0ms cleanly!)
        val holdBtn = makeDrawerButton("Mode: Tap Toggle (Switch to Hold)", 0xFFF59E0B.toInt()) {
            val nextHold = !prefs.isHoldToTrigger()
            prefs.setHoldToTrigger(nextHold)
            if (nextHold) {
                prefs.setOverlayLocked(true)
                prefs.setComboClickThroughEnabled(false)
            }
            refreshMenuButtons()
            renderStats(lastStats)
            onOverlayPrefsChanged()
            closeDrawer()
        }
        drawerHoldBtn = holdBtn
        drawer.addView(holdBtn)

        // 3) Click-Through Combo Mode (mutually exclusive with Push-to-Hold)
        val comboBtn = makeDrawerButton("Click-Through Behind: OFF", 0xFFA855F7.toInt()) {
            val accReady = FieldNetAccessibilityService.isEnabled(context)
            val currentlyOn = prefs.isComboClickThroughEnabled()
            if (currentlyOn && !accReady) {
                openAccessibilitySettingsFromOverlay()
            } else {
                val nextCombo = !currentlyOn
                prefs.setComboClickThroughEnabled(nextCombo)
                if (nextCombo) {
                    prefs.setHoldToTrigger(false)
                    if (!accReady) {
                        Toast.makeText(
                            context,
                            "Enable FieldNet Sim in Accessibility → Installed apps first!",
                            Toast.LENGTH_LONG
                        ).show()
                        openAccessibilitySettingsFromOverlay()
                    }
                }
            }
            refreshMenuButtons()
            renderStats(lastStats)
            onOverlayPrefsChanged()
            closeDrawer()
        }
        drawerComboBtn = comboBtn
        drawer.addView(comboBtn)

        drawer.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(2)
                bottomMargin = dp(6)
            }
            setBackgroundColor(0xFF334155.toInt())
        })

        // 4) Presets list (all scrollable!)
        drawer.addView(makeDrawerButton("Normal (Full Speed)", 0xFF22C55E.toInt()) {
            closeDrawer()
            onRestoreNormal()
        })

        for (preset in SimPresets.ALL) {
            drawer.addView(makeDrawerButton(preset.name, preset.badgeColorHex.toInt()) {
                prefs.setSelectedPresetId(preset.id)
                closeDrawer()
                // In Push-to-Hold mode, picking a preset ARMS it without sticking ON; in Tap mode, apply immediately.
                if (prefs.isHoldToTrigger()) {
                    renderStats(lastStats)
                } else {
                    onApplyConfig(preset.config)
                }
            })
        }

        drawer.addView(makeDrawerButton("Custom Lab", 0xFF38BDF8.toInt()) {
            prefs.setSelectedPresetId("custom")
            val custom = prefs.getCustomConfig().copy(enabled = true, presetId = "custom", presetName = "Custom Lab")
            closeDrawer()
            if (prefs.isHoldToTrigger()) {
                renderStats(lastStats)
            } else {
                onApplyConfig(custom)
            }
        })

        drawerScroll.addView(drawer)
        wrapper.addView(drawerScroll)
        return wrapper
    }

    private fun openAccessibilitySettingsFromOverlay() {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    private fun refreshMenuButtons() {
        val locked = prefs.isOverlayLocked()
        val holdMode = prefs.isHoldToTrigger()
        val comboOn = prefs.isComboClickThroughEnabled()
        val accReady = FieldNetAccessibilityService.isEnabled(context)

        drawerLockBtn?.apply {
            text = if (locked) "Unlock Position (Allow Drag)" else "Lock Position (Instant Tap)"
            background = roundedBg(
                fillColor = if (locked) 0xFF0C4A6E.toInt() else 0xFF1E293B.toInt(),
                strokeColor = if (locked) 0xFF38BDF8.toInt() else 0xFF475569.toInt(),
                radiusPx = dp(10),
                strokePx = dp(1)
            )
        }

        drawerHoldBtn?.apply {
            text = if (holdMode) "Mode: Push-to-Hold (ON ✓)" else "Mode: Tap Toggle (Switch to Hold)"
            background = roundedBg(
                fillColor = if (holdMode) 0xFF78350F.toInt() else 0xFF1E293B.toInt(),
                strokeColor = if (holdMode) 0xFFF59E0B.toInt() else 0xFF475569.toInt(),
                radiusPx = dp(10),
                strokePx = dp(1)
            )
        }

        drawerComboBtn?.apply {
            text = when {
                comboOn && accReady -> "Click-Through Behind: ON ✓"
                comboOn && !accReady -> "Tap to Enable Accessibility!"
                else -> "Click-Through Behind: OFF"
            }
            background = roundedBg(
                fillColor = if (comboOn && accReady) 0xFF4C1D95.toInt() else if (comboOn) 0xFF7C2D12.toInt() else 0xFF1E293B.toInt(),
                strokeColor = if (comboOn && accReady) 0xFFA855F7.toInt() else if (comboOn) 0xFFF59E0B.toInt() else 0xFF475569.toInt(),
                radiusPx = dp(10),
                strokePx = dp(1)
            )
        }

        deckLockBtn?.text = if (locked) "LOCKED" else "DRAG"
        deckLockBtn?.setTextColor(if (locked) 0xFF38BDF8.toInt() else 0xFF94A3B8.toInt())
    }

    private fun makeDrawerButton(label: String, accentColor: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg(0xFF1E293B.toInt(), accentColor, dp(10), dp(1))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(5)
            }
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildStreamDeckView(params: WindowManager.LayoutParams): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = roundedBg(0xEE0B1220.toInt(), 0xFF334155.toInt(), dp(16), dp(1))
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(4))
        }
        val statusTxt = TextView(context).apply {
            text = "● NORMAL"
            setTextColor(0xFF22C55E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * currentScale)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        deckStatusText = statusTxt
        header.addView(statusTxt)

        val lockBtn = TextView(context).apply {
            text = if (prefs.isOverlayLocked()) "LOCKED" else "DRAG"
            setTextColor(0xFF38BDF8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(2), dp(6), dp(2))
            setOnClickListener {
                prefs.setOverlayLocked(!prefs.isOverlayLocked())
                refreshMenuButtons()
                onOverlayPrefsChanged()
            }
        }
        deckLockBtn = lockBtn
        header.addView(lockBtn)

        val collapseBtn = TextView(context).apply {
            text = "—"
            setTextColor(0xFFCBD5E1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(0), dp(4), dp(0))
            setOnClickListener {
                deckCollapsed = !deckCollapsed
                deckBody?.visibility = if (deckCollapsed) View.GONE else View.VISIBLE
                text = if (deckCollapsed) "+" else "—"
            }
        }
        header.addView(collapseBtn)

        attachFastTouchHoldAndDrag(
            target = header,
            params = params,
            onInstantTapDown = { _, _ ->
                if (deckCollapsed) {
                    deckCollapsed = false
                    deckBody?.visibility = View.VISIBLE
                    collapseBtn.text = "—"
                }
            },
            onTapUpForCombo = { _, _ ->
                if (deckCollapsed) {
                    deckCollapsed = false
                    deckBody?.visibility = View.VISIBLE
                    collapseBtn.text = "—"
                }
            },
            onHoldPress = {},
            onHoldRelease = {}
        )
        card.addView(header)

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        deckBody = body

        val btnNorm = makeInstantDeckKey("NORM", 0xFF16A34A.toInt(), supportHoldRelease = false) { onRestoreNormal() }
        val btnJitter = makeInstantDeckKey("JITTER", 0xFF9333EA.toInt(), supportHoldRelease = true) {
            val preset = SimPresets.byId("stream_jitter") ?: SimPresets.ALL[4]
            prefs.setSelectedPresetId(preset.id)
            onApplyConfig(preset.config)
        }
        val btnLowUp = makeInstantDeckKey("LOW UP", 0xFF0284C7.toInt(), supportHoldRelease = true) {
            val preset = SimPresets.byId("weak_upload") ?: SimPresets.ALL[5]
            prefs.setSelectedPresetId(preset.id)
            onApplyConfig(preset.config)
        }
        val btnDrop = makeInstantDeckKey("DROP", 0xFFDC2626.toInt(), supportHoldRelease = true) {
            val preset = SimPresets.byId("quick_blackout") ?: SimPresets.ALL[2]
            prefs.setSelectedPresetId(preset.id)
            onApplyConfig(preset.config)
        }

        deckBtnNormal = btnNorm
        deckBtnJitter = btnJitter
        deckBtnLowUp = btnLowUp
        deckBtnDrop = btnDrop

        body.addView(btnNorm)
        body.addView(btnJitter)
        body.addView(btnLowUp)
        body.addView(btnDrop)
        card.addView(body)

        return card
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeInstantDeckKey(
        label: String,
        color: Int,
        supportHoldRelease: Boolean,
        onTrigger: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * currentScale)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(sdp(10), sdp(10), sdp(10), sdp(10))
            background = roundedBg(0xFF1E293B.toInt(), color, sdp(10), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(5)
            }
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onTrigger()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (supportHoldRelease && prefs.isHoldToTrigger()) {
                            onRestoreNormal()
                        }
                        true
                    }
                    else -> true
                }
            }
        }
    }

    /** Push-to-Hold press: activates immediately on finger-down (0ms)! */
    private fun handleHoldStart(sourceView: View) {
        sourceView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        holdSessionActive = true
        val armed = prefs.getActiveConfigForSelectedPreset().copy(enabled = true)
        optimisticFlipUi(startingTest = true)
        onApplyConfig(armed)
    }

    /** Push-to-Hold release: restores Normal the instant finger lifts (0ms)! */
    private fun handleHoldEnd() {
        if (comboInFlight.get()) return
        if (!holdSessionActive) return
        holdSessionActive = false
        optimisticFlipUi(startingTest = false)
        onRestoreNormal()
    }

    /** Standard instant tap on ACTION_DOWN. */
    private fun handleInstantTapDown(sourceView: View, rawX: Float, rawY: Float) {
        sourceView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val isCurrentlyNormal = !lastStats.impairmentActive
        optimisticFlipUi(startingTest = isCurrentlyNormal)
        onToggleArmed()
    }

    /**
     * Click-Through Combo handler — ONLY runs when Accessibility helper is truly active!
     * Fires on ACTION_UP after finger lifts so Android never cancels dispatchGesture.
     */
    private fun handleComboTapUp(sourceView: View, rawX: Float, rawY: Float) {
        sourceView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val isCurrentlyNormal = !lastStats.impairmentActive
        val accService = FieldNetAccessibilityService.getInstance()

        if (!isCurrentlyNormal) {
            optimisticFlipUi(startingTest = false)
            onRestoreNormal()
            return
        }

        if (accService == null) {
            optimisticFlipUi(startingTest = true)
            onToggleArmed()
            return
        }

        executeComboClickThrough(accService, rawX, rawY)
    }

    private fun executeComboClickThrough(
        accService: FieldNetAccessibilityService,
        rawX: Float,
        rawY: Float
    ) {
        if (!comboInFlight.compareAndSet(false, true)) return
        val params = layoutParams ?: run {
            comboInFlight.set(false)
            onToggleArmed()
            return
        }
        val view = rootView ?: run {
            comboInFlight.set(false)
            onToggleArmed()
            return
        }

        val behindFirst = prefs.isComboBehindFirst()
        val delayMs = prefs.getComboDelayMs()

        if (!behindFirst) {
            optimisticFlipUi(startingTest = true)
            onToggleArmed()
        }

        val originalFlags = params.flags
        params.flags = originalFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(view, params) }

        val restored = AtomicBoolean(false)
        val restoreTouchable = Runnable {
            if (restored.compareAndSet(false, true)) {
                params.flags = originalFlags
                rootView?.let { v -> runCatching { wm.updateViewLayout(v, params) } }
                comboInFlight.set(false)
            }
        }
        mainHandler.postDelayed(restoreTouchable, 260L)

        mainHandler.postDelayed({
            val started = accService.dispatchQuickTap(rawX, rawY, durationMs = 25L) { completed ->
                mainHandler.post {
                    mainHandler.postDelayed(restoreTouchable, 20L)
                    if (behindFirst) {
                        if (delayMs <= 0L) {
                            optimisticFlipUi(startingTest = true)
                            onToggleArmed()
                        } else {
                            mainHandler.postDelayed({
                                optimisticFlipUi(startingTest = true)
                                onToggleArmed()
                            }, delayMs)
                        }
                    }
                    if (!completed) {
                        pillSub?.text = "Tap cancelled — try quick tap"
                    }
                }
            }
            if (!started) {
                restoreTouchable.run()
                if (behindFirst) {
                    optimisticFlipUi(startingTest = true)
                    onToggleArmed()
                }
            }
        }, 25L)
    }

    private fun optimisticFlipUi(startingTest: Boolean) {
        if (currentStyle != OverlayStyle.FIELD_PILL) return
        if (!startingTest) {
            renderStats(lastStats.copy(impairmentActive = false, blackoutActive = false, remainingRecoverMs = 0L))
        } else {
            val armed = prefs.getActiveConfigForSelectedPreset()
            renderStats(
                lastStats.copy(
                    impairmentActive = true,
                    blackoutActive = armed.blackout,
                    presetId = armed.presetId,
                    presetName = armed.presetName,
                    remainingRecoverMs = armed.autoRecoverMs,
                    totalRecoverMs = armed.autoRecoverMs
                )
            )
        }
    }

    private fun renderStats(stats: EngineStats) {
        val armed = prefs.getActiveConfigForSelectedPreset()
        val locked = prefs.isOverlayLocked()
        val holdMode = prefs.isHoldToTrigger()
        val comboOn = prefs.isComboClickThroughEnabled()
        val accReady = FieldNetAccessibilityService.isEnabled(context)
        val comboReady = comboOn && accReady

        val activeSubText = when {
            holdMode && holdSessionActive -> "Release finger to stop"
            stats.remainingRecoverMs > 0 -> {
                if (stats.remainingRecoverMs < 1000L) "${stats.remainingRecoverMs}ms left"
                else String.format("%.1fs left", stats.remainingRecoverMs / 1000.0)
            }
            stats.presetId == "mike_template" -> "40ms ±30 • 2% loss (ON)"
            else -> "ACTIVE • Tap to stop"
        }

        if (currentStyle == OverlayStyle.FIELD_PILL) {
            when {
                stats.blackoutActive -> {
                    pillDot?.background = circleBg(0xFFEF4444.toInt())
                    pillContainer?.background = roundedBg(0xF02B0B0E.toInt(), 0xFFEF4444.toInt(), sdp(24), dp(2))
                    pillTitle?.text = "BLACKOUT"
                    pillSub?.text = activeSubText
                    pillSub?.setTextColor(0xFFFCA5A5.toInt())
                }
                stats.impairmentActive -> {
                    pillDot?.background = circleBg(0xFFF59E0B.toInt())
                    pillContainer?.background = roundedBg(0xF0261A07.toInt(), 0xFFF59E0B.toInt(), sdp(24), dp(2))
                    pillTitle?.text = stats.presetName.uppercase().take(14)
                    pillSub?.text = activeSubText
                    pillSub?.setTextColor(0xFFFDE68A.toInt())
                }
                else -> {
                    pillDot?.background = circleBg(0xFF22C55E.toInt())
                    pillContainer?.background = roundedBg(0xEB0E1624.toInt(), 0xFF22C55E.toInt(), sdp(24), dp(2))
                    pillTitle?.text = when {
                        comboReady -> "COMBO READY"
                        holdMode && locked -> "HOLD TO TEST"
                        else -> "NORMAL"
                    }
                    val prefix = when {
                        holdMode && !locked -> "UNLOCKED • "
                        locked -> "🔒 "
                        else -> ""
                    }
                    pillSub?.text = "$prefix${armed.presetName.take(15)}"
                    pillSub?.setTextColor(
                        when {
                            comboReady -> 0xFFD8B4FE.toInt()
                            holdMode -> 0xFFFDE68A.toInt()
                            else -> 0xFF94A3B8.toInt()
                        }
                    )
                }
            }
        } else {
            val deckModeTag = if (holdMode) "HOLD" else "TAP"
            when {
                stats.blackoutActive -> {
                    deckStatusText?.text = "● BLACKOUT • $activeSubText"
                    deckStatusText?.setTextColor(0xFFEF4444.toInt())
                }
                stats.impairmentActive -> {
                    deckStatusText?.text = "● ${stats.presetName.uppercase().take(14)} • $activeSubText"
                    deckStatusText?.setTextColor(0xFFF59E0B.toInt())
                }
                else -> {
                    deckStatusText?.text = "● DECK ($deckModeTag) • NORMAL"
                    deckStatusText?.setTextColor(0xFF22C55E.toInt())
                }
            }

            highlightDeckKey(deckBtnNormal, !stats.impairmentActive, 0xFF16A34A.toInt())
            highlightDeckKey(deckBtnJitter, stats.impairmentActive && stats.presetId == "stream_jitter", 0xFF9333EA.toInt())
            highlightDeckKey(deckBtnLowUp, stats.impairmentActive && stats.presetId == "weak_upload", 0xFF0284C7.toInt())
            highlightDeckKey(deckBtnDrop, stats.blackoutActive, 0xFFDC2626.toInt())
        }
    }

    private fun highlightDeckKey(view: TextView?, active: Boolean, color: Int) {
        view ?: return
        view.background = roundedBg(
            fillColor = if (active) color else 0xFF1E293B.toInt(),
            strokeColor = color,
            radiusPx = sdp(10),
            strokePx = dp(2)
        )
    }

    /**
     * Touch state machine:
     * - Push-to-Hold (when LOCKED): Finger DOWN = 0ms ON, Finger UP/CANCEL = 0ms Normal!
     * - Click-Through Combo (ONLY when comboOn AND Accessibility helper is truly running):
     *   fires on ACTION_UP so physical finger never cancels Android's synthetic tap!
     * - Tap Toggle (when LOCKED): Finger DOWN = 0ms instant toggle!
     * - UNLOCKED: smooth drag & save exact position; quick tap still toggles cleanly!
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachFastTouchHoldAndDrag(
        target: View,
        params: WindowManager.LayoutParams,
        onInstantTapDown: (rawX: Float, rawY: Float) -> Unit,
        onTapUpForCombo: (rawX: Float, rawY: Float) -> Unit,
        onHoldPress: () -> Unit,
        onHoldRelease: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slop = dp(7)

        target.setOnTouchListener { _, event ->
            val locked = prefs.isOverlayLocked()
            val holdMode = prefs.isHoldToTrigger()
            // CRITICAL: Only enter Combo mode when Accessibility helper is actually active!
            val comboTrulyReady = !holdMode &&
                prefs.isComboClickThroughEnabled() &&
                FieldNetAccessibilityService.getInstance() != null

            if (locked) {
                if (comboTrulyReady) {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        onTapUpForCombo(event.rawX, event.rawY)
                    }
                    return@setOnTouchListener true
                }

                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (holdMode) {
                            onHoldPress()
                        } else {
                            onInstantTapDown(event.rawX, event.rawY)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (holdMode) {
                            onHoldRelease()
                        }
                    }
                }
                return@setOnTouchListener true
            }

            // UNLOCKED MODE (draggable)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > slop || abs(dy) > slop) {
                        moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        rootView?.let { v ->
                            runCatching { wm.updateViewLayout(v, params) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.saveOverlayPosition(params.x, params.y)
                    } else if (comboTrulyReady) {
                        onTapUpForCombo(event.rawX, event.rawY)
                    } else {
                        onInstantTapDown(event.rawX, event.rawY)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun roundedBg(fillColor: Int, strokeColor: Int, radiusPx: Int, strokePx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillColor)
            setStroke(strokePx, strokeColor)
        }
    }

    private fun circleBg(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    private fun sdp(value: Int): Int = (dp(value) * currentScale).toInt().coerceAtLeast(1)
}
