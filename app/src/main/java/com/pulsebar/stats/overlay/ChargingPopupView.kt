package com.pulsebar.stats.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact English overlay prompt shown when a charger is plugged in.
 */
class ChargingPopupView(
    context: Context,
    chargingSlotName: String,
    private val autoDismissSec: Int,
    private val onDecision: (switchToCharging: Boolean) -> Unit
) : LinearLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private var secondsLeft = autoDismissSec
    private val keepBtn: Button
    private var decided = false

    private val countdown = object : Runnable {
        override fun run() {
            if (decided) return
            secondsLeft--
            if (secondsLeft <= 0) {
                finish(false)
            } else {
                keepBtn.text = "Keep ($secondsLeft)"
                handler.postDelayed(this, 1000L)
            }
        }
    }

    init {
        orientation = VERTICAL
        val d = context.resources.displayMetrics.density
        setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())

        background = GradientDrawable().apply {
            setColor(0xF0181A20.toInt())
            cornerRadius = 16 * d
            setStroke((1 * d).toInt(), 0x44FFFFFF)
        }
        elevation = 8 * d

        val title = TextView(context).apply {
            text = "Charger connected"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        addView(title)

        val message = TextView(context).apply {
            text = "Switch to \"$chargingSlotName\" slot?"
            setTextColor(0xFFD0D4DC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, (4 * d).toInt(), 0, (10 * d).toInt())
        }
        addView(message)

        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
        }

        keepBtn = Button(context).apply {
            text = "Keep ($secondsLeft)"
            isAllCaps = false
            setTextColor(0xFFB8BEC8.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            minimumHeight = (36 * d).toInt()
            minHeight = (36 * d).toInt()
            setOnClickListener { finish(false) }
        }

        val switchBtn = Button(context).apply {
            text = "Switch"
            isAllCaps = false
            setTextColor(0xFF0A0F14.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            minimumHeight = (36 * d).toInt()
            minHeight = (36 * d).toInt()
            background = GradientDrawable().apply {
                setColor(0xFF3DDC84.toInt())
                cornerRadius = 10 * d
            }
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            setOnClickListener { finish(true) }
        }

        val keepLp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        }
        actions.addView(keepBtn, keepLp)
        actions.addView(switchBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(actions)

        handler.postDelayed(countdown, 1000L)
    }

    private fun finish(switchToCharging: Boolean) {
        if (decided) return
        decided = true
        handler.removeCallbacks(countdown)
        onDecision(switchToCharging)
    }

    fun cancel() {
        decided = true
        handler.removeCallbacks(countdown)
    }
}
