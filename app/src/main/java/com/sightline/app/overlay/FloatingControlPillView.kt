package com.sightline.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.OverlayState
import kotlin.math.abs

/**
 * Ultra-lightweight pure-View draggable & collapsible floating control pill.
 * Avoids embedding ComposeView inside the background service so live RAM stays minimal.
 */
@SuppressLint("ClickableViewAccessibility")
class FloatingControlPillView(
    context: Context,
    initiallyCollapsed: Boolean,
    private val onSelectRule: (CompositionRule) -> Unit,
    private val onCycleTransform: () -> Unit,
    private val onCycleColor: () -> Unit,
    private val onOpacityChanged: (Float) -> Unit,
    private val onToggleAi: () -> Unit,
    private val onApplySuggestion: () -> Unit,
    private val onToggleResize: () -> Unit,
    private val onToggleAutoFit: () -> Unit,
    private val onToggleHorizonLevel: () -> Unit,
    private val onToggleHaptic: () -> Unit,
    private val onCollapsedChanged: (Boolean) -> Unit,
    private val onCloseOverlay: () -> Unit,
    private val onDragDelta: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private var isCollapsed = initiallyCollapsed

    private val collapsedContainer: LinearLayout
    private val collapsedRuleText: TextView
    private val collapsedStatusDot: View

    private val expandedContainer: LinearLayout
    private val ruleChipViews = mutableMapOf<CompositionRule, TextView>()
    private val aiButton: TextView
    private val flipButton: TextView
    private val frameButton: TextView
    private val autoFitButton: TextView
    private val levelButton: TextView
    private val colorDotButton: TextView
    private val hapticButton: TextView
    private val opacitySeekBar: SeekBar
    private val opacityPercentText: TextView
    private val suggestionRow: LinearLayout
    private val suggestionText: TextView
    private val suggestionApplyBtn: TextView

    init {
        // 1. Collapsed edge handle
        collapsedContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = pillDrawable(Color.parseColor("#E6101520"), Color.parseColor("#66F5B942"), 20f)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            minimumWidth = dp(42)
            minimumHeight = dp(52)
        }
        collapsedStatusDot = View(context).apply {
            background = circleDrawable(Color.parseColor("#64748B"))
        }
        collapsedRuleText = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            text = "3rds"
        }
        collapsedContainer.addView(collapsedStatusDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
            bottomMargin = dp(4)
        })
        collapsedContainer.addView(collapsedRuleText)
        attachDragAndTapListener(collapsedContainer) {
            setCollapsed(false)
        }

        // 2. Expanded panel
        expandedContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillDrawable(Color.parseColor("#EB0E131D"), Color.parseColor("#47FFFFFF"), 18f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        // Header (drag handle + Collapse + Close)
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(context).apply {
            text = "Sightline"
            setTextColor(Color.parseColor("#F5B942"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val collapseBtn = makeHeaderIconBtn("—") { setCollapsed(true) }
        val closeBtn = makeHeaderIconBtn("✕") { onCloseOverlay() }

        headerRow.addView(titleView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(collapseBtn, LinearLayout.LayoutParams(dp(28), dp(26)).apply { marginEnd = dp(4) })
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(28), dp(26)))
        attachDragOnlyListener(headerRow)
        expandedContainer.addView(headerRow, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        // Scrollable 7-rule selector row
        val ruleScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val ruleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for (rule in CompositionRule.entries) {
            val chip = TextView(context).apply {
                text = rule.shortLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(9), dp(5), dp(9), dp(5))
                setOnClickListener { onSelectRule(rule) }
            }
            ruleChipViews[rule] = chip
            ruleRow.addView(chip, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(5)
            })
        }
        ruleScroll.addView(ruleRow)
        expandedContainer.addView(ruleScroll, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        // Primary quick actions row 1: AI Suggest, Flip, Frame, Color
        val actionRow1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        aiButton = makeActionChip("AI Off") { onToggleAi() }
        flipButton = makeActionChip("Flip") { onCycleTransform() }
        frameButton = makeActionChip("Frame") { onToggleResize() }
        colorDotButton = makeActionChip("Color") { onCycleColor() }

        actionRow1.addView(aiButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.25f).apply { marginEnd = dp(4) })
        actionRow1.addView(flipButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.9f).apply { marginEnd = dp(4) })
        actionRow1.addView(frameButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        actionRow1.addView(colorDotButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        expandedContainer.addView(actionRow1, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(5)
        })

        // Secondary quick actions row 2: Auto-Fit, Level, Haptic
        val actionRow2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        autoFitButton = makeActionChip("AutoFit") { onToggleAutoFit() }
        levelButton = makeActionChip("Level") { onToggleHorizonLevel() }
        hapticButton = makeActionChip("Haptic") { onToggleHaptic() }

        actionRow2.addView(autoFitButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        actionRow2.addView(levelButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        actionRow2.addView(hapticButton, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        expandedContainer.addView(actionRow2, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        // Opacity slider row
        val opacityRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val opLabel = TextView(context).apply {
            text = "Opacity"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        }
        opacitySeekBar = SeekBar(context).apply {
            max = 85
            progress = 55
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val value = (progress + 15) / 100f
                        opacityPercentText.text = "${progress + 15}%"
                        onOpacityChanged(value)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        opacityPercentText = TextView(context).apply {
            text = "70%"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            gravity = Gravity.END
        }
        opacityRow.addView(opLabel)
        opacityRow.addView(opacitySeekBar, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        opacityRow.addView(opacityPercentText, LinearLayout.LayoutParams(dp(34), LayoutParams.WRAP_CONTENT))
        expandedContainer.addView(opacityRow, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT))

        // Live AI suggestion banner (visible only when AI Suggest is ON and suggestion present)
        suggestionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable(Color.parseColor("#2934D399"), Color.parseColor("#6634D399"), 10f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            visibility = View.GONE
        }
        suggestionText = TextView(context).apply {
            setTextColor(Color.parseColor("#D1FAE5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 2
        }
        suggestionApplyBtn = TextView(context).apply {
            text = "Apply"
            setTextColor(Color.parseColor("#0B0F17"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = pillDrawable(Color.parseColor("#34D399"), Color.TRANSPARENT, 8f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onApplySuggestion() }
        }
        suggestionRow.addView(suggestionText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        })
        suggestionRow.addView(suggestionApplyBtn)
        expandedContainer.addView(suggestionRow, LinearLayout.LayoutParams(dp(236), LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(7)
        })

        addView(collapsedContainer)
        addView(expandedContainer)
        applyCollapsedVisibility()
    }

    fun updateState(state: OverlayState) {
        collapsedRuleText.text = state.activeRule.shortLabel
        val dotColor = when {
            state.aiSuggestEnabled && state.alignmentFeedback.isLocked -> Color.parseColor("#34D399")
            state.aiSuggestEnabled -> Color.parseColor("#F5B942")
            else -> Color.parseColor("#64748B")
        }
        collapsedStatusDot.background = circleDrawable(dotColor)

        for ((rule, chip) in ruleChipViews) {
            val active = rule == state.activeRule
            chip.setTextColor(if (active) Color.parseColor("#0B0F17") else Color.parseColor("#E2E8F0"))
            chip.background = pillDrawable(
                fill = if (active) Color.parseColor("#F5B942") else Color.parseColor("#1E293B"),
                stroke = if (active) Color.TRANSPARENT else Color.parseColor("#33FFFFFF"),
                radiusDp = 10f
            )
        }

        // Action chips state
        styleToggleChip(aiButton, state.aiSuggestEnabled, if (state.aiSuggestEnabled) "AI On" else "AI Off", "#34D399")
        flipButton.alpha = if (state.activeRule.supportsTransform) 1f else 0.38f
        flipButton.isEnabled = state.activeRule.supportsTransform
        styleToggleChip(frameButton, state.isResizeMode, "Frame", "#F5B942")
        styleToggleChip(autoFitButton, state.autoFitViewfinder, "AutoFit", "#38BDF8")
        styleToggleChip(levelButton, state.showHorizonLevel, "Level", "#34D399")
        styleToggleChip(hapticButton, state.hapticLockEnabled, "Haptic", "#A78BFA")

        colorDotButton.setTextColor(state.guideColor.argb)
        colorDotButton.text = "● ${state.guideColor.displayName}"

        val pct = (state.opacity * 100f).toInt().coerceIn(15, 100)
        opacitySeekBar.progress = pct - 15
        opacityPercentText.text = "$pct%"

        val suggestion = state.currentSuggestion
        if (state.aiSuggestEnabled && suggestion != null) {
            suggestionRow.visibility = View.VISIBLE
            suggestionText.text = suggestion.reason
            val showApply = !state.autoApplySuggestions && suggestion.rule != state.activeRule
            suggestionApplyBtn.visibility = if (showApply) View.VISIBLE else View.GONE
        } else {
            suggestionRow.visibility = View.GONE
        }
    }

    private fun styleToggleChip(view: TextView, active: Boolean, label: String, activeHex: String) {
        view.text = label
        val activeColor = Color.parseColor(activeHex)
        view.setTextColor(if (active) Color.parseColor("#0B0F17") else Color.parseColor("#CBD5E1"))
        view.background = pillDrawable(
            fill = if (active) activeColor else Color.parseColor("#1A2233"),
            stroke = if (active) Color.TRANSPARENT else Color.parseColor("#29FFFFFF"),
            radiusDp = 9f
        )
    }

    private fun setCollapsed(collapsed: Boolean) {
        if (isCollapsed == collapsed) return
        isCollapsed = collapsed
        applyCollapsedVisibility()
        onCollapsedChanged(collapsed)
    }

    private fun applyCollapsedVisibility() {
        collapsedContainer.visibility = if (isCollapsed) View.VISIBLE else View.GONE
        expandedContainer.visibility = if (isCollapsed) View.GONE else View.VISIBLE
    }

    private fun makeHeaderIconBtn(symbol: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = symbol
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            background = pillDrawable(Color.parseColor("#1E293B"), Color.TRANSPARENT, 8f)
            setOnClickListener { onClick() }
        }

    private fun makeActionChip(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(Color.parseColor("#1A2233"), Color.parseColor("#29FFFFFF"), 9f)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setOnClickListener { onClick() }
        }

    private fun attachDragAndTapListener(target: View, onTap: () -> Unit) {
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
                    if (abs(dx) > 4 || abs(dy) > 4) moved = true
                    if (moved) {
                        onDragDelta(dx, dy)
                        lastX = event.rawX
                        lastY = event.rawY
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) onDragFinished() else onTap()
                    true
                }
                else -> false
            }
        }
    }

    private fun attachDragOnlyListener(target: View) {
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
                    if (abs(dx) > 4 || abs(dy) > 4) moved = true
                    if (moved) {
                        onDragDelta(dx, dy)
                        lastX = event.rawX
                        lastY = event.rawY
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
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
}
