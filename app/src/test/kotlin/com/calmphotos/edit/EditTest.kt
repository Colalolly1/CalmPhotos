package com.calmphotos.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditTest {

    private val near = 1e-5f

    private fun assertCrop(expected: Crop, actual: Crop) {
        assertEquals("left", expected.left, actual.left, near)
        assertEquals("top", expected.top, actual.top, near)
        assertEquals("right", expected.right, actual.right, near)
        assertEquals("bottom", expected.bottom, actual.bottom, near)
    }

    private fun assertInside(c: Crop) {
        assertTrue("left ${c.left}", c.left >= -near)
        assertTrue("top ${c.top}", c.top >= -near)
        assertTrue("right ${c.right}", c.right <= 1f + near)
        assertTrue("bottom ${c.bottom}", c.bottom <= 1f + near)
        assertTrue("width ${c.width}", c.width > 0f)
        assertTrue("height ${c.height}", c.height > 0f)
    }

    /** Where a point of the untouched photo ends up on the edited one: turned, then mirrored. */
    private fun Edit.place(x: Float, y: Float): Pair<Float, Float> {
        var px = x
        var py = y
        repeat(turns) { val nx = 1f - py; py = px; px = nx }
        if (mirrored) px = 1f - px
        return px to py
    }

    private val everyStart = listOf(
        Edit(), Edit(turns = 1), Edit(turns = 2), Edit(turns = 3),
        Edit(mirrored = true), Edit(turns = 1, mirrored = true), Edit(turns = 2, mirrored = true), Edit(turns = 3, mirrored = true),
    )

    @Test fun `a turn to the left moves every point a quarter turn anticlockwise on screen`() {
        for (start in everyStart) {
            val (x, y) = start.place(0.2f, 0.7f)
            val (tx, ty) = start.turnedLeft().place(0.2f, 0.7f)
            // Anticlockwise on a screen, where y runs down: (x, y) goes to (y, 1 - x).
            assertEquals("$start x", y, tx, near)
            assertEquals("$start y", 1f - x, ty, near)
        }
    }

    @Test fun `a flip mirrors every point left to right on screen`() {
        for (start in everyStart) {
            val (x, y) = start.place(0.2f, 0.7f)
            val (fx, fy) = start.flipped().place(0.2f, 0.7f)
            assertEquals("$start x", 1f - x, fx, near)
            assertEquals("$start y", y, fy, near)
        }
    }

    @Test fun `four turns come back to the start, crop and all`() {
        val crop = Crop(0.1f, 0.2f, 0.6f, 0.9f)
        for (start in everyStart.map { it.copy(crop = crop) }) {
            val round = start.turnedLeft().turnedLeft().turnedLeft().turnedLeft()
            assertEquals(start.turns, round.turns)
            assertEquals(start.mirrored, round.mirrored)
            assertCrop(start.crop, round.crop)
        }
    }

    @Test fun `the crop keeps hold of the same part of the photo through turns and flips`() {
        // A point of the photo inside the crop, and one outside it.
        val start = Edit(crop = Crop(0.1f, 0.2f, 0.6f, 0.9f))
        val steps = listOf<(Edit) -> Edit>({ it.turnedLeft() }, { it.flipped() }, { it.turnedLeft() }, { it.turnedLeft() }, { it.flipped() })
        var e = start
        for (step in steps) {
            e = step(e)
            assertInside(e.crop)
            val (ix, iy) = e.place(0.3f, 0.5f)
            assertTrue("inside stays inside at $e", ix in e.crop.left..e.crop.right && iy in e.crop.top..e.crop.bottom)
            val (ox, oy) = e.place(0.8f, 0.5f)
            assertFalse("outside stays outside at $e", ox in e.crop.left..e.crop.right && oy in e.crop.top..e.crop.bottom)
        }
    }

    @Test fun `two flips undo each other`() {
        val start = Edit(turns = 1, crop = Crop(0.1f, 0.2f, 0.6f, 0.9f))
        val back = start.flipped().flipped()
        assertEquals(start.turns, back.turns)
        assertEquals(start.mirrored, back.mirrored)
        assertCrop(start.crop, back.crop)
    }

    @Test fun `an untouched edit changes nothing, and each kind of change is noticed`() {
        assertFalse(Edit().changesAnything)
        assertTrue(Edit(turns = 1).changesShape)
        assertTrue(Edit(mirrored = true).changesShape)
        assertTrue(Edit(crop = Crop(0f, 0f, 0.5f, 1f)).changesShape)
        assertFalse(Edit(brightness = 2).changesShape)
        assertTrue(Edit(brightness = 2).changesLight)
        assertTrue(Edit(contrast = -1).changesAnything)
    }

    @Test fun `the saved size follows the crop, and a photo on its side swaps width and height`() {
        assertEquals(4000 to 3000, Edit().outputSize(4000, 3000))
        assertEquals(3000 to 4000, Edit(turns = 1).outputSize(4000, 3000))
        assertEquals(2000 to 3000, Edit(crop = Crop(0f, 0f, 0.5f, 1f)).outputSize(4000, 3000))
        // Half the width of the turned photo, which is 3000 across.
        assertEquals(1500 to 4000, Edit(turns = 3, crop = Crop(0.5f, 0f, 1f, 1f)).outputSize(4000, 3000))
    }

    @Test fun `shapes come out at their true proportions in pixels`() {
        val w = 4000
        val h = 3000
        assertNull(Shape.FREE.ratio(w, h))
        for ((shape, across, down) in listOf(
            Triple(Shape.SQUARE, 1, 1), Triple(Shape.FOUR_THREE, 4, 3), Triple(Shape.THREE_FOUR, 3, 4),
            Triple(Shape.WIDE, 16, 9), Triple(Shape.TALL, 9, 16),
        )) {
            val crop = Crop.Full.reshaped(shape.ratio(w, h)!!)
            assertInside(crop)
            val px = crop.toPixels(w, h)
            assertEquals("$shape", across.toFloat() / down, px.width.toFloat() / px.height, 0.002f)
            // The largest that fits: it touches two opposite edges.
            assertTrue("$shape fills one way", px.width == w || px.height == h)
        }
        assertCrop(Crop.Full, Crop(0.2f, 0.2f, 0.5f, 0.6f).reshaped(Shape.ORIGINAL.ratio(w, h)!!))
    }

    @Test fun `a shape stays as near as it can to where the crop was`() {
        // A tall sliver against the right edge of a 4000 by 3000 photo, made square.
        val square = Crop(0.8f, 0.1f, 1f, 0.9f).reshaped(Shape.SQUARE.ratio(4000, 3000)!!)
        assertInside(square)
        assertEquals(1f, square.right, near)
        assertEquals(3000, square.toPixels(4000, 3000).width)
    }

    @Test fun `turning swaps tall shapes for wide ones`() {
        assertEquals(Shape.THREE_FOUR, Shape.FOUR_THREE.turned)
        assertEquals(Shape.WIDE, Shape.TALL.turned)
        assertEquals(Shape.SQUARE, Shape.SQUARE.turned)
        assertEquals(Shape.FREE, Shape.FREE.turned)
        for (s in Shape.entries) assertEquals(s, s.turned.turned)
    }

    @Test fun `a free drag moves only the edges it holds`() {
        val start = Crop(0.2f, 0.2f, 0.8f, 0.8f)
        assertCrop(Crop(0.3f, 0.1f, 0.8f, 0.8f), start.dragged(Grip.TOP_LEFT, 0.1f, -0.1f))
        assertCrop(Crop(0.2f, 0.2f, 0.9f, 0.8f), start.dragged(Grip.RIGHT, 0.1f, 0.5f))
        assertCrop(Crop(0.2f, 0.2f, 0.8f, 0.6f), start.dragged(Grip.BOTTOM, 0.3f, -0.2f))
    }

    @Test fun `a free drag stops at the picture's edge and at the least size`() {
        val start = Crop(0.2f, 0.2f, 0.8f, 0.8f)
        assertCrop(Crop(0f, 0f, 0.8f, 0.8f), start.dragged(Grip.TOP_LEFT, -5f, -5f))
        assertCrop(Crop(0.2f, 0.2f, 1f, 1f), start.dragged(Grip.BOTTOM_RIGHT, 5f, 5f))
        val pinched = start.dragged(Grip.BOTTOM_RIGHT, -5f, -5f)
        assertEquals(LEAST_CROP, pinched.width, near)
        assertEquals(LEAST_CROP, pinched.height, near)
        assertEquals(0.2f, pinched.left, near)
    }

    @Test fun `moving the frame keeps its size and stops at the edges`() {
        val start = Crop(0.2f, 0.2f, 0.8f, 0.8f)
        assertCrop(Crop(0.3f, 0.1f, 0.9f, 0.7f), start.dragged(Grip.MOVE, 0.1f, -0.1f))
        assertCrop(Crop(0.4f, 0f, 1f, 0.6f), start.dragged(Grip.MOVE, 9f, -9f))
        // A shape makes no difference to moving.
        assertCrop(Crop(0f, 0.4f, 0.6f, 1f), start.dragged(Grip.MOVE, -9f, 9f, ratio = 1f))
    }

    @Test fun `a held shape survives any drag and never leaves the picture`() {
        val ratios = listOf(1f, 0.75f, 1.6f, 0.3f)
        val pulls = listOf(-2f, -0.3f, -0.05f, 0f, 0.05f, 0.3f, 2f)
        for (ratio in ratios) {
            val start = Crop(0.3f, 0.3f, 0.7f, 0.7f).reshaped(ratio).let {
                // Somewhere in the middle and smaller, so there is room to grow each way.
                val w = it.width * 0.4f
                val h = it.height * 0.4f
                Crop(0.5f - w / 2, 0.45f - h / 2, 0.5f + w / 2, 0.45f + h / 2)
            }
            for (grip in Grip.entries) for (dx in pulls) for (dy in pulls) {
                val c = start.dragged(grip, dx, dy, ratio)
                assertInside(c)
                assertEquals("$grip $dx $dy ratio", ratio, c.width / c.height, 0.001f)
            }
        }
    }

    @Test fun `with a held shape a corner pulls against the opposite corner`() {
        val start = Crop(0.3f, 0.3f, 0.5f, 0.5f)
        val grown = start.dragged(Grip.BOTTOM_RIGHT, 0.2f, 0.05f, ratio = 1f)
        assertCrop(Crop(0.3f, 0.3f, 0.7f, 0.7f), grown)
        val up = start.dragged(Grip.TOP_LEFT, -0.02f, -0.1f, ratio = 1f)
        assertCrop(Crop(0.2f, 0.2f, 0.5f, 0.5f), up)
        // Dragging inward along one side alone still shrinks it.
        val shrunk = Crop(0.2f, 0.2f, 0.8f, 0.8f).dragged(Grip.BOTTOM_RIGHT, -0.3f, 0f, ratio = 1f)
        assertCrop(Crop(0.2f, 0.2f, 0.5f, 0.5f), shrunk)
    }

    @Test fun `with a held shape an edge grows the crop evenly about its middle`() {
        val start = Crop(0.3f, 0.4f, 0.5f, 0.6f)
        val wider = start.dragged(Grip.RIGHT, 0.2f, 0f, ratio = 1f)
        assertCrop(Crop(0.3f, 0.3f, 0.7f, 0.7f), wider)
        val taller = start.dragged(Grip.TOP, 0f, -0.2f, ratio = 1f)
        assertCrop(Crop(0.2f, 0.2f, 0.6f, 0.6f), taller)
    }

    @Test fun `pixels are never empty and never outside the photo`() {
        assertEquals(PixelRect(0, 0, 4000, 3000), Crop.Full.toPixels(4000, 3000))
        assertEquals(PixelRect(1000, 750, 3000, 2250), Crop(0.25f, 0.25f, 0.75f, 0.75f).toPixels(4000, 3000))
        val sliver = Crop(0.9999f, 0.9999f, 1f, 1f).toPixels(10, 10)
        assertEquals(1, sliver.width)
        assertEquals(1, sliver.height)
        assertTrue(sliver.right <= 10 && sliver.bottom <= 10)
        val one = Crop.Full.toPixels(1, 1)
        assertEquals(PixelRect(0, 0, 1, 1), one)
    }

    @Test fun `no light change is the identity, and contrast pivots on mid-grey`() {
        val same = lightMatrix(0, 0)
        assertEquals(1f, same[0], near)
        assertEquals(0f, same[4], near)
        assertEquals(1f, same[18], near)
        for (contrast in -LIGHT_STEPS..LIGHT_STEPS) {
            val m = lightMatrix(0, contrast)
            assertEquals("mid-grey at contrast $contrast", 127.5f, m[0] * 127.5f + m[4], 0.01f)
            assertTrue("contrast never inverts", m[0] > 0f)
            // The three colours are treated alike, and alpha is left alone.
            assertEquals(m[0], m[6], near)
            assertEquals(m[0], m[12], near)
            assertEquals(m[4], m[9], near)
            assertEquals(m[4], m[14], near)
            assertEquals(0f, m[19], near)
        }
        assertTrue(lightMatrix(3, 0)[4] > 0f)
        assertTrue(lightMatrix(-3, 0)[4] < 0f)
        assertTrue(lightMatrix(0, 5)[0] > 1f)
        assertTrue(lightMatrix(0, -5)[0] < 1f)
    }
}
