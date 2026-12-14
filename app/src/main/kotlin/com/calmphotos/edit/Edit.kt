package com.calmphotos.edit

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A crop as fractions of the picture: 0 is its left or top edge, 1 its right or bottom. */
data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val isFull get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f

    companion object { val Full = Crop(0f, 0f, 1f, 1f) }
}

/** A crop in whole pixels. */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Brightness and contrast each run from this many steps down to this many up. */
const val LIGHT_STEPS = 10

/** No crop is dragged smaller than this fraction of the picture. */
const val LEAST_CROP = 0.08f

/**
 * Everything the editor can do to a photo. Nothing here touches a pixel: it is
 * a description, applied once to the small copy on screen and once to the
 * full-size photo when saving, so what you see is what is saved.
 *
 * The picture is turned first, then mirrored, then cropped, then lightened.
 * [crop] is measured on the picture as it looks after the turning and mirroring.
 */
data class Edit(
    /** Quarter turns clockwise, 0 to 3. */
    val turns: Int = 0,
    val mirrored: Boolean = false,
    val crop: Crop = Crop.Full,
    val brightness: Int = 0,
    val contrast: Int = 0,
) {
    val changesShape get() = turns != 0 || mirrored || !crop.isFull
    val changesLight get() = brightness != 0 || contrast != 0
    val changesAnything get() = changesShape || changesLight

    /** True when the picture lies on its side, so its width and height swap. */
    val sideways get() = turns % 2 == 1

    /**
     * A quarter turn to the left of the picture as it looks now, crop and all.
     * A mirrored picture turns the other way underneath, because the mirror
     * comes after the turn.
     */
    fun turnedLeft() = copy(
        turns = (turns + if (mirrored) 1 else 3) % 4,
        crop = Crop(crop.top, 1f - crop.right, crop.bottom, 1f - crop.left),
    )

    /** Mirrored left to right as it looks now. */
    fun flipped() = copy(
        mirrored = !mirrored,
        crop = Crop(1f - crop.right, crop.top, 1f - crop.left, crop.bottom),
    )

    /** Width and height of the saved photo, from a source [w] by [h] pixels. */
    fun outputSize(w: Int, h: Int): Pair<Int, Int> {
        val px = crop.toPixels(if (sideways) h else w, if (sideways) w else h)
        return px.width to px.height
    }
}

/** The shapes a crop can be held to. */
enum class Shape(val label: String, private val across: Int, private val down: Int) {
    FREE("Free", 0, 0),
    ORIGINAL("Original", 0, 0),
    SQUARE("Square", 1, 1),
    FOUR_THREE("4:3", 4, 3),
    THREE_FOUR("3:4", 3, 4),
    WIDE("16:9", 16, 9),
    TALL("9:16", 9, 16);

    /** The same shape once the picture has been turned on its side. */
    val turned: Shape
        get() = when (this) {
            FOUR_THREE -> THREE_FOUR
            THREE_FOUR -> FOUR_THREE
            WIDE -> TALL
            TALL -> WIDE
            else -> this
        }

    /**
     * Width over height of a crop of this shape, in fractions of a picture
     * [w] by [h] pixels. Null leaves the crop free.
     */
    fun ratio(w: Int, h: Int): Float? = when (this) {
        FREE -> null
        ORIGINAL -> 1f
        else -> across.toFloat() / down * h / w
    }
}

/** Which part of the crop frame a finger has hold of: [h] and [v] say which edges move. */
enum class Grip(val h: Int, val v: Int) {
    TOP_LEFT(-1, -1), TOP(0, -1), TOP_RIGHT(1, -1),
    LEFT(-1, 0), MOVE(0, 0), RIGHT(1, 0),
    BOTTOM_LEFT(-1, 1), BOTTOM(0, 1), BOTTOM_RIGHT(1, 1);

    companion object {
        fun of(h: Int, v: Int): Grip = entries.first { it.h == h && it.v == v }
    }
}

/** Clamped, and safe when rounding has left the limits a hair the wrong way round. */
private fun Float.within(lo: Float, hi: Float): Float = if (hi < lo) (lo + hi) / 2f else coerceIn(lo, hi)

/** The largest crop of [ratio] the picture holds, as near as it can be to where this one is. */
fun Crop.reshaped(ratio: Float): Crop {
    val w = min(1f, ratio)
    val h = min(1f, w / ratio)
    val cx = ((left + right) / 2f).within(w / 2f, 1f - w / 2f)
    val cy = ((top + bottom) / 2f).within(h / 2f, 1f - h / 2f)
    return Crop(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
}

/**
 * This crop after [grip] has been dragged by ([dx], [dy]), in fractions of the
 * picture. It never leaves the picture and never shrinks below [least]. With a
 * [ratio] the shape is held: a corner pulls against the opposite corner, an
 * edge grows the crop evenly about its middle.
 *
 * Always called on the crop as it was when the finger went down, with the whole
 * distance travelled since. Adding up small moves would let the frame drift
 * away from the finger whenever it hit an edge.
 */
fun Crop.dragged(grip: Grip, dx: Float, dy: Float, ratio: Float? = null, least: Float = LEAST_CROP): Crop {
    if (grip == Grip.MOVE) {
        val mx = dx.within(-left, 1f - right)
        val my = dy.within(-top, 1f - bottom)
        return Crop(left + mx, top + my, right + mx, bottom + my)
    }
    if (ratio == null) {
        // A crop already thinner than the least is never forced wider.
        val lw = min(least, width)
        val lh = min(least, height)
        return Crop(
            left = if (grip.h < 0) (left + dx).within(0f, right - lw) else left,
            top = if (grip.v < 0) (top + dy).within(0f, bottom - lh) else top,
            right = if (grip.h > 0) (right + dx).within(left + lw, 1f) else right,
            bottom = if (grip.v > 0) (bottom + dy).within(top + lh, 1f) else bottom,
        )
    }
    val w: Float
    val h: Float
    when {
        grip.h != 0 && grip.v != 0 -> {
            // A corner. Whichever way the finger has gone further sets the size.
            val byWidth = width + grip.h * dx
            val byHeight = (height + grip.v * dy) * ratio
            val wanted = if (abs(byWidth - width) >= abs(byHeight - width)) byWidth else byHeight
            val roomW = if (grip.h < 0) right else 1f - left
            val roomH = if (grip.v < 0) bottom else 1f - top
            val most = min(roomW, roomH * ratio)
            w = wanted.within(min(most, max(least, least * ratio)), most)
            h = w / ratio
        }
        grip.h != 0 -> {
            val cy = (top + bottom) / 2f
            val roomW = if (grip.h < 0) right else 1f - left
            val most = min(roomW, 2f * min(cy, 1f - cy) * ratio)
            w = (width + grip.h * dx).within(min(most, max(least, least * ratio)), most)
            h = w / ratio
        }
        else -> {
            val cx = (left + right) / 2f
            val roomH = if (grip.v < 0) bottom else 1f - top
            val most = min(roomH, 2f * min(cx, 1f - cx) / ratio)
            h = (height + grip.v * dy).within(min(most, max(least, least / ratio)), most)
            w = h * ratio
        }
    }
    // The edges the grip doesn't hold stay where they are; an edge grip keeps
    // the crop centred across the other way.
    val l = when { grip.h < 0 -> right - w; grip.h > 0 -> left; else -> (left + right - w) / 2f }
    val t = when { grip.v < 0 -> bottom - h; grip.v > 0 -> top; else -> (top + bottom - h) / 2f }
    return Crop(l, t, l + w, t + h)
}

/** The crop in whole pixels of a picture [w] by [h], never empty and never outside it. */
fun Crop.toPixels(w: Int, h: Int): PixelRect {
    val l = (left * w).roundToInt().coerceIn(0, w - 1)
    val t = (top * h).roundToInt().coerceIn(0, h - 1)
    val r = (right * w).roundToInt().coerceIn(l + 1, w)
    val b = (bottom * h).roundToInt().coerceIn(t + 1, h)
    return PixelRect(l, t, r, b)
}

/**
 * Brightness and contrast as a 4x5 colour matrix, the layout both Android and
 * Compose take. Contrast stretches the tones about mid-grey; brightness lifts
 * or lowers them all. Alpha is left alone.
 */
fun lightMatrix(brightness: Int, contrast: Int): FloatArray {
    val gain = 1f + contrast * if (contrast >= 0) 0.08f else 0.06f
    val lift = 127.5f * (1f - gain) + brightness * 6f
    return floatArrayOf(
        gain, 0f, 0f, 0f, lift,
        0f, gain, 0f, 0f, lift,
        0f, 0f, gain, 0f, lift,
        0f, 0f, 0f, 1f, 0f,
    )
}
