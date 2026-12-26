package com.example.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Standard HIGHWAY EYE NETWORK Terms & Conditions printed across all three
 * official document types:
 * 1. Invoices (bottom of every invoice)
 * 2. Estimates / Quotations (below price & payment details)
 * 3. Service Reports (bottom of every service report)
 */
object DocumentTermsPolicy {

    const val HEADING = "GENERAL TERMS & CONDITIONS – APPLICABLE TO ALL DOCUMENTS"
    const val COMPANY_NAME = "HIGHWAY EYE NETWORK"
    const val SUB_HEADING = "CCTV INSTALLATION – TERMS & CONDITIONS"
    const val WARRANTY_NOTE =
        "Note: All eligible equipment warranties are subject to the manufacturer's warranty policy."
    const val FOOTER_THANKS = "Thank You for Choosing Our Services!"

    data class TermSection(
        val number: Int,
        val title: String,
        val bullets: List<String>
    )

    val SECTIONS: List<TermSection> = listOf(
        TermSection(
            number = 1,
            title = "Free Service Visits",
            bullets = listOf(
                "Four (4) service visits are FREE after new CCTV installation.",
                "After four free visits, additional service visits will be chargeable."
            )
        ),
        TermSection(
            number = 2,
            title = "Product Warranty",
            bullets = listOf(
                "Eligible CCTV equipment carries a 1-year warranty, subject to manufacturer terms and conditions."
            )
        ),
        TermSection(
            number = 3,
            title = "Cable & Wire Warranty Exclusion",
            bullets = listOf(
                "No warranty or guarantee for CCTV cables and wires.",
                "Cable damage due to monkey bites, rat bites, or other animal bites is not covered.",
                "Cable cuts and physical damage are not covered."
            )
        ),
        TermSection(
            number = 4,
            title = "Burnt Equipment – No Warranty",
            bullets = listOf(
                "No warranty or guarantee for burnt DVR, NVR, power adapters, or PoE switches.",
                "Damage caused by voltage fluctuations, power surges, short circuits, or electrical faults is not covered under our service warranty.",
                "Repair or replacement of burnt equipment will be chargeable to the customer."
            )
        ),
        TermSection(
            number = 5,
            title = "Additional Service Charges",
            bullets = listOf(
                "After four free service visits, all additional visits and services will be chargeable.",
                "Replacement of damaged cables, wires, and equipment will be chargeable."
            )
        )
    )

    fun asPlainTextLines(): List<String> = buildList {
        add(HEADING)
        add(COMPANY_NAME)
        add(SUB_HEADING)
        SECTIONS.forEach { sec ->
            add("${sec.number}. ${sec.title}")
            sec.bullets.forEach { add("- $it") }
        }
        add(WARRANTY_NOTE)
        add(COMPANY_NAME)
        add(FOOTER_THANKS)
    }

    fun asPlainText(): String = asPlainTextLines().joinToString("\n")

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) {
                    lines.add(current.toString())
                    current = StringBuilder(word)
                } else {
                    lines.add(word)
                }
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
    }

    /**
     * Measures the vertical height of the two-column Terms & Conditions box so callers
     * can decide whether it fits on the current page or needs a new page.
     */
    fun measureBoxHeight(contentWidth: Float): Float {
        val boxPad = 9f
        val colGap = 12f
        val colWidth = (contentWidth - boxPad * 2f - colGap) / 2f

        val secTitlePaint = Paint().apply {
            textSize = 7.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint().apply {
            textSize = 6.7f
        }
        val lineStep = 8.4f
        val sectionTitleStep = 9.4f
        val sectionGap = 4f

        fun columnHeight(sections: List<TermSection>, includeNote: Boolean): Float {
            var h = 0f
            sections.forEach { sec ->
                h += sectionTitleStep
                sec.bullets.forEach { bullet ->
                    h += wrapText("- $bullet", bodyPaint, colWidth).size * lineStep
                }
                h += sectionGap
            }
            if (includeNote) {
                h += wrapText(WARRANTY_NOTE, secTitlePaint, colWidth).size * 8.6f + 2f
            }
            return h
        }

        val leftH = columnHeight(SECTIONS.take(3), includeNote = false)
        val rightH = columnHeight(SECTIONS.drop(3), includeNote = true)
        val headerH = 29f
        val footerH = 19f
        return boxPad + headerH + maxOf(leftH, rightH) + footerH + boxPad
    }

    /**
     * Renders the standard HIGHWAY EYE NETWORK Terms & Conditions card in a crisp
     * two-column bordered layout on the PDF canvas. Returns the Y coordinate below the box.
     */
    fun drawOnCanvas(
        canvas: Canvas,
        margin: Float,
        topY: Float,
        contentWidth: Float
    ): Float {
        val boxPad = 9f
        val colGap = 12f
        val colWidth = (contentWidth - boxPad * 2f - colGap) / 2f
        val boxHeight = measureBoxHeight(contentWidth)

        val bgPaint = Paint().apply {
            color = Color.rgb(246, 248, 252)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val accentPaint = Paint().apply {
            color = Color.rgb(255, 153, 51)
            strokeWidth = 2f
        }
        val greenAccentPaint = Paint().apply {
            color = Color.rgb(19, 136, 8)
            strokeWidth = 2f
        }
        val dividerPaint = Paint().apply {
            color = Color.rgb(210, 218, 228)
            strokeWidth = 0.7f
        }
        val headingPaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            textSize = 8.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val subHeadingPaint = Paint().apply {
            color = Color.rgb(180, 83, 9)
            textSize = 7.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val secTitlePaint = Paint().apply {
            color = Color.rgb(20, 44, 80)
            textSize = 7.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.rgb(30, 36, 46)
            textSize = 6.7f
            isAntiAlias = true
        }
        val footerThanksPaint = Paint().apply {
            color = Color.rgb(19, 136, 8)
            textSize = 7.6f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }

        val rect = RectF(margin, topY, margin + contentWidth, topY + boxHeight)
        canvas.drawRoundRect(rect, 5f, 5f, bgPaint)
        canvas.drawRoundRect(rect, 5f, 5f, borderPaint)

        // Header strip
        var y = topY + boxPad + 7f
        canvas.drawText(HEADING, margin + boxPad, y, headingPaint)
        y += 10f
        canvas.drawText("$COMPANY_NAME  •  $SUB_HEADING", margin + boxPad, y, subHeadingPaint)
        y += 5f
        val midX = margin + contentWidth / 2f
        canvas.drawLine(margin + boxPad, y, midX, y, accentPaint)
        canvas.drawLine(midX, y, margin + contentWidth - boxPad, y, greenAccentPaint)
        val colsStartY = y + 9f

        val lineStep = 8.4f
        val sectionTitleStep = 9.4f
        val sectionGap = 4f

        fun drawColumn(x: Float, startY: Float, sections: List<TermSection>, includeNote: Boolean): Float {
            var cy = startY
            sections.forEach { sec ->
                canvas.drawText("${sec.number}. ${sec.title}", x, cy, secTitlePaint)
                cy += sectionTitleStep
                sec.bullets.forEach { bullet ->
                    wrapText("- $bullet", bodyPaint, colWidth).forEach { line ->
                        canvas.drawText(line, x, cy, bodyPaint)
                        cy += lineStep
                    }
                }
                cy += sectionGap
            }
            if (includeNote) {
                wrapText(WARRANTY_NOTE, secTitlePaint, colWidth).forEach { line ->
                    canvas.drawText(line, x, cy, secTitlePaint)
                    cy += 8.6f
                }
            }
            return cy
        }

        val leftX = margin + boxPad
        val rightX = leftX + colWidth + colGap
        val leftEnd = drawColumn(leftX, colsStartY, SECTIONS.take(3), includeNote = false)
        val rightEnd = drawColumn(rightX, colsStartY, SECTIONS.drop(3), includeNote = true)

        val colBottom = maxOf(leftEnd, rightEnd)
        canvas.drawLine(leftX + colWidth + colGap / 2f, colsStartY - 5f, leftX + colWidth + colGap / 2f, colBottom - 4f, dividerPaint)

        val footerLineY = topY + boxHeight - boxPad - 12f
        canvas.drawLine(margin + boxPad, footerLineY, margin + contentWidth - boxPad, footerLineY, dividerPaint)
        canvas.drawText(
            "$COMPANY_NAME  —  $FOOTER_THANKS",
            margin + contentWidth / 2f,
            footerLineY + 10.5f,
            footerThanksPaint
        )

        return topY + boxHeight
    }
}
