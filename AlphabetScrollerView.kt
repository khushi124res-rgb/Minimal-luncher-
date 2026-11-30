package com.minimallauncher.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.GestureDetectorCompat
import com.minimallauncher.app.R
import kotlin.math.abs
import kotlin.math.exp

class AlphabetScrollerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val letters = listOf("★") + ('A'..'Z').map { it.toString() }
    private var selectedIndex = -1
    private var touchY = -1f
    var isLeftHanded: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onLetterSelected: ((letter: String, isTouching: Boolean) -> Unit)? = null
    var onDoubleTapLock: (() -> Unit)? = null

    private val gestureDetector = GestureDetectorCompat(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                onDoubleTapLock?.invoke()
                return true
            }
        }
    )

    private val defaultPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary_dark)
        textAlign = Paint.Align.CENTER
        textSize = 11f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_teal)
        textAlign = Paint.Align.CENTER
        textSize = 14f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun setTextColor(color: Int) {
        defaultPaint.color = color
        invalidate()
    }

    fun setAccentColor(color: Int) {
        activePaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (letters.isEmpty() || height <= 0) return
        val step = height.toFloat() / letters.size
        val baseX = if (isLeftHanded) width * 0.35f else width * 0.65f
        val maxWaveOffset = width * 0.32f
        val waveDir = if (isLeftHanded) 1f else -1f

        for (i in letters.indices) {
            val centerY = step * i + step / 2f
            val paint = if (i == selectedIndex) activePaint else defaultPaint

            val waveOffset = if (touchY >= 0f) {
                val dist = abs(centerY - touchY) / (step * 2.2f)
                (exp(-(dist * dist)) * maxWaveOffset * waveDir)
            } else 0f

            val y = centerY - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(letters[i], baseX + waveOffset, y, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touchY = event.y
                val index = ((event.y / height) * letters.size)
                    .toInt()
                    .coerceIn(0, letters.lastIndex)
                if (index != selectedIndex) {
                    selectedIndex = index
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                invalidate()
                onLetterSelected?.invoke(letters[index], true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val last = if (selectedIndex in letters.indices) letters[selectedIndex] else ""
                selectedIndex = -1
                touchY = -1f
                invalidate()
                onLetterSelected?.invoke(last, false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
