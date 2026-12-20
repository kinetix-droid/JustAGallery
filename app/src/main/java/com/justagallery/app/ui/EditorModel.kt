package com.justagallery.app.ui

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** One point in the undo history. */
internal data class EditState(
    val turns: Int = 0,
    val flip: Boolean = false,
    val aspect: String = "Original",
    val crop: Rect = FullCrop,
    val filter: Int = 0,
    val marks: List<Mark> = emptyList(),
    val values: List<Float> = List(Adjustment.entries.size) { 0f },
    val straighten: Float = 0f, // degrees, clockwise as seen on screen
    val texts: List<TextLayer> = emptyList()
) {
    fun value(a: Adjustment) = values[a.ordinal]
    fun detail() = Detail(value(Adjustment.Highlights), value(Adjustment.Shadows), value(Adjustment.Sharpness),
        value(Adjustment.Blacks), value(Adjustment.Whites), value(Adjustment.Midtones), value(Adjustment.Vibrance))
}

/**
 * Live editing state. Every field is its own snapshot state, so dragging a dial only redraws the canvas and the
 * readout; the screen itself does not recompose.
 */
@Stable
internal class EditorModel {
    var turns by mutableIntStateOf(0)
    var flip by mutableStateOf(false)
    var aspect by mutableStateOf("Original")
    var crop by mutableStateOf(FullCrop)
    var filter by mutableIntStateOf(0)
    var marks by mutableStateOf(emptyList<Mark>())
    var straighten by mutableFloatStateOf(0f)
    var texts by mutableStateOf(emptyList<TextLayer>())
    /** Index in [texts] of the text being moved or restyled, or -1. */
    var selectedText by mutableIntStateOf(-1)
    var textColor by mutableStateOf(Color.White)
    var textSize by mutableFloatStateOf(0.4f)
    private var nextTextId = 1
    private val values = List(Adjustment.entries.size) { mutableFloatStateOf(0f) }

    // Brush settings are not part of the photo, so they are not in the history
    var brush by mutableStateOf("pixelate") // pixelate, blur, pen or eraser
    var brushSize by mutableFloatStateOf(0.5f)
    var penColor by mutableStateOf(Color.Red)

    private var last = EditState()
    private val past = mutableStateListOf<EditState>()
    private val future = mutableStateListOf<EditState>()
    private var nextMarkId = 1

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun value(a: Adjustment) = values[a.ordinal].floatValue
    fun set(a: Adjustment, v: Float) { values[a.ordinal].floatValue = v }

    fun snapshot() = EditState(turns, flip, aspect, crop, filter, marks, values.map { it.floatValue }, straighten, texts)

    // An aspect choice that did not move the crop box changes nothing in the saved picture
    val hasChanges by derivedStateOf { snapshot().copy(aspect = "Original") != EditState() }

    /** Call when a gesture ends: the change since the last call becomes one undo step. */
    fun commit() {
        val now = snapshot()
        if (now == last) return
        past.add(last)
        if (past.size > 60) past.removeAt(0)
        future.clear()
        last = now
    }

    fun undo() {
        commit()
        if (past.isEmpty()) return
        future.add(last)
        show(past.removeAt(past.lastIndex)) // removeAt, not removeLast(): that one crashes below Android 15
    }

    fun redo() {
        commit()
        if (future.isEmpty()) return
        past.add(last)
        show(future.removeAt(future.lastIndex))
    }

    private fun show(s: EditState) {
        last = s
        turns = s.turns; flip = s.flip; aspect = s.aspect; crop = s.crop; filter = s.filter; marks = s.marks; straighten = s.straighten
        texts = s.texts; if (selectedText !in texts.indices) selectedText = -1
        s.values.forEachIndexed { i, v -> values[i].floatValue = v }
    }

    fun reset() { commit(); val clean = EditState(); if (last != clean) { past.add(last); future.clear(); show(clean) } }

    /** Turns the picture clockwise as seen on screen, keeping the crop box on the same content. */
    fun rotate() {
        val r = crop
        turns = (turns + if (flip) 3 else 1) % 4
        crop = Rect(1f - r.bottom, r.left, 1f - r.top, r.right)
        commit()
    }

    fun mirror() {
        val r = crop
        flip = !flip
        straighten = 0f - straighten // a mirrored tilt leans the other way
        set(Adjustment.TiltH, 0f - value(Adjustment.TiltH))
        crop = Rect(1f - r.right, r.top, 1f - r.left, r.bottom)
        commit()
    }

    fun addText(text: String) {
        texts = texts + TextLayer(nextTextId++, text, textColor.toArgb(), textSize, 0.5f, 0.5f)
        selectedText = texts.lastIndex
        commit()
    }

    fun editSelectedText(text: String) {
        val i = selectedText
        if (i !in texts.indices) return
        texts = texts.toMutableList().also { it[i] = it[i].copy(text = text) }
        commit()
    }

    /** Colour and size of the chosen text follow the swatches and slider; the next text starts from them too. */
    fun styleSelectedText() {
        val i = selectedText
        if (i !in texts.indices) return
        texts = texts.toMutableList().also { it[i] = it[i].copy(color = textColor.toArgb(), size = textSize) }
    }

    fun addMark(points: List<Offset>) {
        marks = if (brush == "eraser") erase(marks, points, brushSize)
        else marks + Mark(nextMarkId++, brush, penColor.toArgb(), brushSize, points)
        commit()
    }

}
