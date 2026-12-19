package com.meadow.tools.ocr

import android.graphics.Rect

interface OcrEntity {
    val text: String
    val bounds: Rect
}

data class TextElement(
    override val text: String,
    override val bounds: Rect,
    val isVertical: Boolean = false,
    val textColor: Int? = null,
    val backgroundColor: Int? = null,
    val colorWeight: Int = 0
) : OcrEntity {
    fun offset(dx: Int, dy: Int) {
        bounds.offset(dx, dy)
    }

    fun toTextLine(): TextLine = TextLine(
        elements = listOf(this),
        text = text,
        bounds = Rect(bounds),
        isVertical = isVertical,
        textColor = textColor,
        backgroundColor = backgroundColor,
        colorWeight = colorWeight
    )

    fun toTextBlock(): TextBlock = toTextLine().toTextBlock()

    fun copy(): TextElement = copy(bounds = Rect(bounds))
}

data class TextLine(
    val elements: List<TextElement>,
    override val text: String,
    override val bounds: Rect,
    val isVertical: Boolean = false,
    val textColor: Int? = null,
    val backgroundColor: Int? = null,
    val colorWeight: Int = 0
) : OcrEntity {
    init {
        require(elements.isNotEmpty()) { "TextLine must contain at least one element" }
    }

    fun offset(dx: Int, dy: Int) {
        bounds.offset(dx, dy)
        elements.forEach { it.offset(dx, dy) }
    }

    fun toTextBlock(): TextBlock = TextBlock(
        lines = listOf(this),
        text = text,
        bounds = Rect(bounds),
        isVertical = isVertical,
        textColor = textColor,
        backgroundColor = backgroundColor,
        colorWeight = colorWeight
    )
}

data class TextBlock(
    val lines: List<TextLine>,
    override val text: String,
    override val bounds: Rect,
    val isVertical: Boolean = false,
    var translatedText: String? = null,
    var textColor: Int? = null,
    var backgroundColor: Int? = null,
    var colorWeight: Int = 0
) : OcrEntity {
    init {
        require(lines.isNotEmpty()) { "TextBlock must contain at least one line" }
    }

    fun offset(dx: Int, dy: Int) {
        bounds.offset(dx, dy)
        lines.forEach { it.offset(dx, dy) }
    }
}


