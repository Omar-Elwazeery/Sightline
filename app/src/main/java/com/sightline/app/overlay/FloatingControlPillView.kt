package com.sightline.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.OverlayState
import kotlin.math.abs

/**
 * Leica-editorial floating coaching capsule & compact 2-row utility drawer:
 * - Warm obsidian background with hairline ivory/amber/green perimeter states.
 * - Pre-allocates drawables and caches a PillRenderSnapshot for zero allocation during IMU updates.
 */
@SuppressLint("ClickableViewAccessibility")
class FloatingControlPillView(
    context: Context,
    private val onSelectMode: (CoachMode) -> Unit,
    private val onToggleAi: () -> Unit,
    private val onToggleSubjectPick: () -> Unit,
    private val onClearSubjectPin: () -> Unit,
    private val onToggleGuides: () -> Unit,
    private val onToggleResize: () -> Unit,
    private val onTriggerHunt: () -> Unit = {},
    private val onToggleManualFrame: () -> Unit = {},
    private val onCyclePose: () -> Unit = {},
    private val onOpenLab: () -> Unit = {},
    private val onCloseOverlay: () -> Unit,
    private val onDragDelta: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit
) : LinearLayout(context) {

    private data class PillRenderSnapshot(
        val aiSuggestEnabled: Boolean,
        val isSubjectPickMode: Boolean,
        val coachStatus: CoachStatus,
        val headline: String,
        val modeTag: String,
        val isSubjectPinned: Boolean,
        val coachMode: CoachMode,
        val showGuideLines: Boolean,
        val isResizeMode: Boolean,
        val isManualFrameMode: Boolean,
        val hasActiveManualFrame: Boolean,
        val activePoseId: String?
    )

    private val density = resources.displayMetrics.density
    private var drawerOpen = false
    private var lastAiEnabled = false
    private var lastPinned = false
    private var lastSnapshot: PillRenderSnapshot? = null

    private val mainCapsuleDrawable = pillDrawable(COLOR_OBSIDIAN_GLASS, COLOR_BORDER_IDLE, 22f)
    private val statusDotDrawable = circleDrawable(COLOR_ASH)
    private val pickButtonDrawable = pillDrawable(COLOR_CHIP_DARK, Color.TRANSPARENT, 14f)
    private val modeChipDrawable = pillDrawable(COLOR_CHIP_DARK, Color.TRANSPARENT, 14f)
    private val gridToggleDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val frameToggleDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val huntDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val boxDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val poseCycleDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val labDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val pauseAiDrawable = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
    private val modeButtonDrawables = mutableMapOf<CoachMode, GradientDrawable>()

    private val mainCapsule: LinearLayout
    private val statusDot: View
    private val headlineText: TextView
    private val pickButton: TextView
    private val modeChip: TextView
    private val closeButton: TextView

    private val modeDrawer: LinearLayout
    private val modeButtons = mutableMapOf<CoachMode, TextView>()
    private val gridToggleChip: TextView
    private val frameToggleChip: TextView
    private val huntChip: TextView
    private val boxChip: TextView
    private val poseCycleChip: TextView
    private val labChip: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        // 1. Single-line top coaching capsule
        mainCapsule = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = mainCapsuleDrawable
            setPadding(dp(12), dp(7), dp(9), dp(7))
        }

        statusDot = View(context).apply {
            background = statusDotDrawable
        }

        headlineText = TextView(context).apply {
            text = "Point at subject"
            setTextColor(COLOR_IVORY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isSingleLine = true
            maxWidth = dp(162)
            ellipsize = TextUtils.TruncateAt.END
        }

        pickButton = TextView(context).apply {
            text = "◎"
            setTextColor(COLOR_STONE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            gravity = Gravity.CENTER
            background = pickButtonDrawable
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setOnClickListener {
                if (lastPinned) onClearSubjectPin() else onToggleSubjectPick()
            }
        }

        modeChip = TextView(context).apply {
            text = "Auto ▾"
            setTextColor(COLOR_IVORY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            background = modeChipDrawable
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                if (!lastAiEnabled) {
                    onToggleAi()
                } else {
                    drawerOpen = !drawerOpen
                    modeDrawer.visibility = if (drawerOpen) View.VISIBLE else View.GONE
                }
            }
        }

        closeButton = TextView(context).apply {
            text = "✕"
            setTextColor(COLOR_STONE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isSingleLine = true
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener { onCloseOverlay() }
        }

        mainCapsule.addView(statusDot, LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
        mainCapsule.addView(headlineText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        mainCapsule.addView(pickButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(5)
        })
        mainCapsule.addView(modeChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(4)
        })
        mainCapsule.addView(closeButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        attachDragListener(mainCapsule)

        // 2. Concise darkroom drawer (modes + 2 clean utility rows so chips never clip)
        modeDrawer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = pillDrawable(COLOR_OBSIDIAN_GLASS, COLOR_BORDER_IDLE, 18f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = View.GONE
        }

        val modesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (mode in CoachMode.entries) {
            val bg = pillDrawable(COLOR_CHIP_DARKER, Color.TRANSPARENT, 11f)
            modeButtonDrawables[mode] = bg
            val btn = TextView(context).apply {
                text = mode.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                background = bg
                setPadding(dp(8), dp(5), dp(8), dp(5))
                setOnClickListener {
                    onSelectMode(mode)
                    drawerOpen = false
                    modeDrawer.visibility = View.GONE
                }
            }
            modeButtons[mode] = btn
            modesRow.addView(btn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            })
        }

        val actionsRowA = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        val actionsRowB = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }

        huntChip = makeUtilChip("⌖ Hunt", huntDrawable) {
            drawerOpen = false
            modeDrawer.visibility = View.GONE
            onTriggerHunt()
        }
        boxChip = makeUtilChip("▢ Box", boxDrawable) {
            drawerOpen = false
            modeDrawer.visibility = View.GONE
            onToggleManualFrame()
        }
        poseCycleChip = makeUtilChip("⚲ Next Pose", poseCycleDrawable) {
            onCyclePose()
        }
        gridToggleChip = makeUtilChip("⊞ Grid", gridToggleDrawable) { onToggleGuides() }
        frameToggleChip = makeUtilChip("◫ Frame", frameToggleDrawable) {
            drawerOpen = false
            modeDrawer.visibility = View.GONE
            onToggleResize()
        }
        labChip = makeUtilChip("◈ Lab", labDrawable) {
            drawerOpen = false
            modeDrawer.visibility = View.GONE
            onOpenLab()
        }
        val pauseAiChip = makeUtilChip("❚❚ Pause", pauseAiDrawable) {
            drawerOpen = false
            modeDrawer.visibility = View.GONE
            onToggleAi()
        }.apply {
            setTextColor(COLOR_STONE)
        }

        actionsRowA.addView(huntChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        actionsRowA.addView(boxChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        actionsRowA.addView(poseCycleChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        actionsRowA.addView(labChip)

        actionsRowB.addView(gridToggleChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        actionsRowB.addView(frameToggleChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        actionsRowB.addView(pauseAiChip)

        modeDrawer.addView(modesRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
        modeDrawer.addView(actionsRowA, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6)
        })
        modeDrawer.addView(actionsRowB, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        addView(mainCapsule)
        addView(modeDrawer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
    }

    fun updateState(state: OverlayState) {
        val coaching = state.coaching
        val snapshot = PillRenderSnapshot(
            aiSuggestEnabled = state.aiSuggestEnabled,
            isSubjectPickMode = state.isSubjectPickMode,
            coachStatus = coaching.status,
            headline = coaching.headline,
            modeTag = coaching.modeTag,
            isSubjectPinned = coaching.isSubjectPinned,
            coachMode = state.coachMode,
            showGuideLines = state.showGuideLines,
            isResizeMode = state.isResizeMode,
            isManualFrameMode = state.isManualFrameMode,
            hasActiveManualFrame = state.activeManualFrame != null,
            activePoseId = state.activePoseId
        )
        if (snapshot == lastSnapshot) return
        lastSnapshot = snapshot

        lastAiEnabled = state.aiSuggestEnabled
        lastPinned = coaching.isSubjectPinned

        if (!state.aiSuggestEnabled) {
            mainCapsuleDrawable.setStroke(dp(1), COLOR_BORDER_IDLE)
            statusDotDrawable.setColor(COLOR_ASH)
            headlineText.text = coaching.headline
            headlineText.setTextColor(COLOR_STONE)
            pickButton.visibility = View.GONE
            modeChip.text = "Start Coach"
            modeChip.setTextColor(COLOR_OBSIDIAN)
            modeChipDrawable.setColor(COLOR_AMBER)
            if (drawerOpen) {
                drawerOpen = false
                modeDrawer.visibility = View.GONE
            }
        } else {
            pickButton.visibility = View.VISIBLE
            when {
                state.isSubjectPickMode -> {
                    mainCapsuleDrawable.setStroke(dp(1), COLOR_BORDER_AMBER)
                    statusDotDrawable.setColor(COLOR_AMBER)
                    headlineText.text = "Tap subject to lock"
                    headlineText.setTextColor(COLOR_IVORY)
                    pickButton.text = "Cancel"
                    pickButton.setTextColor(COLOR_OBSIDIAN)
                    pickButtonDrawable.setColor(COLOR_AMBER)
                }
                coaching.isSubjectPinned -> {
                    val isLocked = coaching.status == CoachStatus.LOCKED
                    mainCapsuleDrawable.setStroke(dp(1), if (isLocked) COLOR_BORDER_GREEN else COLOR_BORDER_AMBER)
                    statusDotDrawable.setColor(if (isLocked) COLOR_LOCK_GREEN else COLOR_AMBER)
                    headlineText.text = coaching.headline
                    headlineText.setTextColor(if (isLocked) COLOR_LOCK_GREEN else COLOR_IVORY)
                    pickButton.text = "× Pin"
                    pickButton.setTextColor(COLOR_OBSIDIAN)
                    pickButtonDrawable.setColor(COLOR_IVORY)
                }
                else -> {
                    val isLocked = coaching.status == CoachStatus.LOCKED
                    val dotColor = when (coaching.status) {
                        CoachStatus.LOCKED -> COLOR_LOCK_GREEN
                        CoachStatus.ADJUST -> COLOR_AMBER
                        CoachStatus.SEARCHING -> COLOR_ASH
                    }
                    mainCapsuleDrawable.setStroke(
                        dp(1),
                        when (coaching.status) {
                            CoachStatus.LOCKED -> COLOR_BORDER_GREEN
                            CoachStatus.ADJUST -> COLOR_BORDER_AMBER
                            CoachStatus.SEARCHING -> COLOR_BORDER_IDLE
                        }
                    )
                    statusDotDrawable.setColor(dotColor)
                    headlineText.text = coaching.headline
                    headlineText.setTextColor(if (isLocked) COLOR_LOCK_GREEN else COLOR_IVORY)
                    pickButton.text = "◎"
                    pickButton.setTextColor(COLOR_STONE)
                    pickButtonDrawable.setColor(COLOR_CHIP_DARK)
                }
            }

            val rawLabel = if (state.coachMode == CoachMode.AUTO && coaching.modeTag != "Auto") {
                coaching.modeTag
            } else {
                state.coachMode.label
            }
            val compactTag = when (rawLabel) {
                "Portrait" -> "Face ▾"
                "Landscape" -> "Land ▾"
                "Center" -> "Ctr ▾"
                "Object" -> "Obj ▾"
                "Pose" -> "Pose ▾"
                else -> "Auto ▾"
            }
            modeChip.text = compactTag
            modeChip.setTextColor(COLOR_IVORY)
            modeChipDrawable.setColor(COLOR_CHIP_DARK)
        }

        for ((mode, btn) in modeButtons) {
            val active = mode == state.coachMode
            btn.setTextColor(if (active) COLOR_OBSIDIAN else COLOR_STONE)
            modeButtonDrawables[mode]?.setColor(if (active) COLOR_AMBER else COLOR_CHIP_DARKER)
        }

        styleUtilChip(
            view = gridToggleChip,
            bg = gridToggleDrawable,
            active = state.showGuideLines,
            label = if (state.showGuideLines) "⊞ Grid On" else "⊞ Grid Off"
        )
        styleUtilChip(
            view = frameToggleChip,
            bg = frameToggleDrawable,
            active = state.isResizeMode,
            label = "◫ Frame"
        )
        styleUtilChip(
            view = boxChip,
            bg = boxDrawable,
            active = state.isManualFrameMode || state.activeManualFrame != null,
            label = "▢ Box"
        )
        poseCycleChip.visibility = if (state.coachMode == CoachMode.POSE || state.activePoseId != null) View.VISIBLE else View.GONE
    }

    private fun makeUtilChip(label: String, bg: GradientDrawable, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_STONE)
            background = bg
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { onClick() }
        }

    private fun styleUtilChip(view: TextView, bg: GradientDrawable, active: Boolean, label: String) {
        view.text = label
        view.setTextColor(if (active) COLOR_OBSIDIAN else COLOR_STONE)
        bg.setColor(if (active) COLOR_AMBER else COLOR_CHIP_DARKER)
    }

    private fun attachDragListener(target: View) {
        var lastX = 0f
        var lastY = 0f
        var moved = false
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX
                    lastY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastX).toInt()
                    val dy = (event.rawY - lastY).toInt()
                    if (abs(dx) > 5 || abs(dy) > 5) moved = true
                    if (moved) {
                        onDragDelta(dx, dy)
                        lastX = event.rawX
                        lastY = event.rawY
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) onDragFinished()
                    true
                }
                else -> false
            }
        }
    }

    private fun pillDrawable(fill: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fill)
            if (stroke != Color.TRANSPARENT) {
                setStroke(dp(1), stroke)
            }
        }

    private fun circleDrawable(fill: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
        }

    private fun dp(v: Int): Int = (v * density).toInt()

    companion object {
        private val COLOR_OBSIDIAN_GLASS = Color.parseColor("#EE11100E")
        private val COLOR_OBSIDIAN = Color.parseColor("#090908")
        private val COLOR_IVORY = Color.parseColor("#F4F1EA")
        private val COLOR_STONE = Color.parseColor("#9C968B")
        private val COLOR_ASH = Color.parseColor("#5D5952")
        private val COLOR_AMBER = Color.parseColor("#E8A838")
        private val COLOR_LOCK_GREEN = Color.parseColor("#34D399")
        private val COLOR_CHIP_DARK = Color.parseColor("#252420")
        private val COLOR_CHIP_DARKER = Color.parseColor("#1A1917")
        private val COLOR_BORDER_IDLE = Color.parseColor("#30F4F1EA")
        private val COLOR_BORDER_AMBER = Color.parseColor("#66E8A838")
        private val COLOR_BORDER_GREEN = Color.parseColor("#6634D399")
    }
}
