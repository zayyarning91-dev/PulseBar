package com.pulsebar.stats.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import com.pulsebar.stats.metrics.MetricFormatter
import com.pulsebar.stats.model.BatterySnapshot
import com.pulsebar.stats.model.OverlaySlot
import kotlin.math.ceil
import kotlin.math.max

/**
 * Pure Canvas renderer for ultra-low RAM & CPU footprint.
 * Supports multi-row layouts, tight customizable letterSpacing & itemGap, and overheat highlighting.
 */
class OverlayTextView(context: Context) : View(context) {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val bgRect = RectF()
    private val density = context.resources.displayMetrics.density

    private var currentSlot: OverlaySlot? = null
    private var rowItems: List<List<MetricFormatter.FormattedValue>> = emptyList()
    private var measuredContentW = 0f
    private var measuredContentH = 0f

    fun update(slot: OverlaySlot, snapshot: BatterySnapshot, overheatTempC: Float) {
        currentSlot = slot
        val spPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            slot.fontSizeSp,
            context.resources.displayMetrics
        )
        textPaint.textSize = spPx
        textPaint.letterSpacing = slot.letterSpacingEm
        textPaint.typeface = Typeface.create(
            Typeface.DEFAULT,
            if (slot.boldText) Typeface.BOLD else Typeface.NORMAL
        )
        bgPaint.color = (slot.bgColor and 0x00FFFFFF) or ((slot.bgAlpha.coerceIn(0, 255)) shl 24)

        val formatted = slot.metrics.map { MetricFormatter.format(it, snapshot, overheatTempC) }
        val numRows = slot.rows.coerceIn(1, max(1, formatted.size.coerceAtMost(3)))
        rowItems = if (formatted.isEmpty()) {
            emptyList()
        } else {
            val perRow = ceil(formatted.size.toFloat() / numRows).toInt()
            formatted.chunked(perRow)
        }

        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val slot = currentSlot
        if (slot == null || rowItems.isEmpty()) {
            setMeasuredDimension(0, 0)
            return
        }
        val gapPx = slot.itemGapDp * density
        val padH = slot.padHorizontalDp * density
        val padV = slot.padVerticalDp * density
        val fm = textPaint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val rowGap = if (rowItems.size > 1) 1f * density else 0f

        var maxRowW = 0f
        for (row in rowItems) {
            var rowW = 0f
            row.forEachIndexed { idx, item ->
                rowW += textPaint.measureText(item.text)
                if (idx < row.lastIndex) rowW += gapPx
            }
            if (rowW > maxRowW) maxRowW = rowW
        }

        measuredContentW = maxRowW + padH * 2f
        measuredContentH = (lineH * rowItems.size) + (rowGap * (rowItems.size - 1)) + padV * 2f

        setMeasuredDimension(ceil(measuredContentW).toInt(), ceil(measuredContentH).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val slot = currentSlot ?: return
        if (rowItems.isEmpty()) return

        if (slot.bgAlpha > 0) {
            bgRect.set(0f, 0f, width.toFloat(), height.toFloat())
            val radius = 4f * density
            canvas.drawRoundRect(bgRect, radius, radius, bgPaint)
        }

        val gapPx = slot.itemGapDp * density
        val padH = slot.padHorizontalDp * density
        val padV = slot.padVerticalDp * density
        val fm = textPaint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val rowGap = if (rowItems.size > 1) 1f * density else 0f

        var yBaseline = padV - fm.ascent
        for (row in rowItems) {
            var x = padH
            for ((idx, item) in row.withIndex()) {
                textPaint.color = if (item.isAlert) ALERT_RED else slot.textColor
                canvas.drawText(item.text, x, yBaseline, textPaint)
                x += textPaint.measureText(item.text)
                if (idx < row.lastIndex) x += gapPx
            }
            yBaseline += lineH + rowGap
        }
    }

    companion object {
        private const val ALERT_RED = 0xFFFF5252.toInt()
    }
}
