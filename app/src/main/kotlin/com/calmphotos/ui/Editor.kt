package com.calmphotos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.calmphotos.data.MediaItem
import com.calmphotos.edit.Crop
import com.calmphotos.edit.Edit
import com.calmphotos.edit.Grip
import com.calmphotos.edit.LIGHT_STEPS
import com.calmphotos.edit.Opened
import com.calmphotos.edit.PhotoEdits
import com.calmphotos.edit.SavedCopy
import com.calmphotos.edit.Shape
import com.calmphotos.edit.dragged
import com.calmphotos.edit.lightMatrix
import com.calmphotos.edit.reshaped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Room left round the picture while cropping, so a corner at its very edge can still be caught. */
private val CROP_MARGIN = 28.dp

/** How near a finger has to land to catch an edge or corner of the crop frame. */
private val GRIP_REACH = 30.dp

/** What is cut away is dimmed, not hidden, so you can see what you are losing. */
private val SHADE = Color.Black.copy(alpha = 0.6f)

private enum class Tool(val label: String) { CROP("Crop"), LIGHT("Light") }

/**
 * The editor: crop, turn, mirror, brightness and contrast. It opens over the
 * viewer on the same black, with the picture between the words rather than
 * under them, since here you need to see all of it.
 *
 * Nothing is written until Save copy, and then to a new photo. The original is
 * never touched, so leaving is always safe.
 */
@Composable
fun Editor(item: MediaItem, onClose: () -> Unit, onSaved: (SavedCopy) -> Unit) {
    val ctx = LocalContext.current
    // The copy worked on is as long as the screen: all it can show.
    val longest = remember { ctx.resources.displayMetrics.let { max(it.widthPixels, it.heightPixels) } }
    var failed by remember(item.uri) { mutableStateOf(false) }
    val opened by produceState<Opened?>(null, item.uri) {
        value = try {
            PhotoEdits.open(ctx, item.uri, longest)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            failed = true
            null
        }
    }
    EditorScreen(
        opened = opened,
        failed = failed,
        onClose = onClose,
        onSaved = onSaved,
        save = { edit -> PhotoEdits.save(ctx, item, edit) },
    )
}

@Composable
internal fun EditorScreen(
    opened: Opened?,
    failed: Boolean,
    onClose: () -> Unit,
    onSaved: (SavedCopy) -> Unit,
    save: suspend (Edit) -> SavedCopy,
) {
    var edit by remember { mutableStateOf(Edit()) }
    var shape by remember { mutableStateOf(Shape.FREE) }
    var tool by remember { mutableStateOf(Tool.CROP) }
    var saving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val latestOnSaved by rememberUpdatedState(onSaved)
    val latestSave by rememberUpdatedState(save)

    // The real photo's size as it now stands, turned or not.
    val fullW = opened?.let { if (edit.sideways) it.fullHeight else it.fullWidth } ?: 0
    val fullH = opened?.let { if (edit.sideways) it.fullWidth else it.fullHeight } ?: 0

    fun leave() { if (edit.changesAnything) leaving = true else onClose() }

    fun saveCopy() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                latestOnSaved(latestSave(edit))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                problem = if (e is OutOfMemoryError || e.cause is OutOfMemoryError) {
                    "This photo is too large for the phone to edit. Nothing was changed."
                } else {
                    "The photo couldn't be saved. Nothing was changed."
                }
            } finally {
                saving = false
            }
        }
    }

    // Back peels one layer, as everywhere else, and never loses work unasked.
    BackHandler {
        when {
            saving -> Unit
            leaving -> leaving = false
            problem != null -> problem = null
            else -> leave()
        }
    }

    CompositionLocalProvider(LocalOnBlack provides true) {
        // The viewer is still underneath. Nothing gets through to it.
        Box(Modifier.fillMaxSize().background(Ink.black).pointerInput(Unit) { detectTapGestures { } }) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Hideable("Cancel", shown = !saving) { leave() }
                    Text(
                        text = when {
                            saving -> "Saving…"
                            opened != null -> edit.outputSize(opened.fullWidth, opened.fullHeight).let { (w, h) -> "$w × $h" }
                            else -> ""
                        },
                        style = Type.dayMeta.copy(color = Ink.dim),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    Hideable("Save copy", shown = !saving && opened != null && edit.changesAnything) { saveCopy() }
                }

                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        failed -> Text(
                            "This photo can't be opened for editing.",
                            style = Type.body.copy(color = Ink.white),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(PagePadding),
                        )
                        opened == null -> Text("Opening…", style = Type.body.copy(color = Ink.dim))
                        else -> EditCanvas(
                            image = remember(opened) { opened.bitmap.asImageBitmap() },
                            edit = edit,
                            // While saving it shows what is being saved.
                            cropping = tool == Tool.CROP && !saving,
                            ratio = shape.ratio(fullW, fullH),
                            onCrop = { edit = edit.copy(crop = it) },
                        )
                    }
                }

                if (opened != null) {
                    // The same height whichever tool is up, so the picture keeps its place.
                    Column(Modifier.fillMaxWidth().height(96.dp), verticalArrangement = Arrangement.Center) {
                        when {
                            saving -> Text(
                                "Saving a copy. The original stays as it is.",
                                style = Type.label.copy(color = Ink.white),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            tool == Tool.CROP -> {
                                Row(
                                    Modifier.fillMaxWidth().height(48.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Shape.entries.forEach { s ->
                                        Chip(s.label, selected = shape == s, snug = true) {
                                            shape = s
                                            s.ratio(fullW, fullH)?.let { edit = edit.copy(crop = edit.crop.reshaped(it)) }
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // The crop goes round with the picture, and a tall shape becomes a wide one.
                                    Word("Rotate") { edit = edit.turnedLeft(); shape = shape.turned }
                                    Word("Flip") { edit = edit.flipped() }
                                }
                            }
                            else -> {
                                Stepper("Brightness", "Darker", "Brighter", edit.brightness) { edit = edit.copy(brightness = it) }
                                Stepper("Contrast", "Less", "More", edit.contrast) { edit = edit.copy(contrast = it) }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!saving) {
                            Tool.entries.forEach { t -> TabWord(t.label, selected = tool == t) { tool = t } }
                            Spacer(Modifier.weight(1f))
                            // Undoes the tool in front, not the other one.
                            if (tool == Tool.CROP && edit.changesShape) {
                                Word("Reset", quiet = true) {
                                    edit = edit.copy(turns = 0, mirrored = false, crop = Crop.Full)
                                    shape = Shape.FREE
                                }
                            }
                            if (tool == Tool.LIGHT && edit.changesLight) {
                                Word("Reset", quiet = true) { edit = edit.copy(brightness = 0, contrast = 0) }
                            }
                        }
                    }
                }
            }

            // The sheets are white paper, so their words go back to ink.
            CompositionLocalProvider(LocalOnBlack provides false) {
                if (leaving) {
                    Sheet(onDismiss = { leaving = false }) {
                        Text("Leave without saving? Your changes will be lost.", style = Type.body)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedWord("Keep editing", Modifier.weight(1f)) { leaving = false }
                            FilledWord("Leave", Modifier.weight(1f)) { leaving = false; onClose() }
                        }
                    }
                }
                problem?.let { text ->
                    Sheet(onDismiss = { problem = null }) {
                        Text(text, style = Type.body)
                        Spacer(Modifier.height(16.dp))
                        FilledWord("OK", Modifier.fillMaxWidth()) { problem = null }
                    }
                }
            }
        }
    }
}

/**
 * A word that keeps its place when it has nothing to do. Hidden rather than
 * greyed, as everywhere on E-Ink, but the words beside it don't shuffle along.
 */
@Composable
private fun Hideable(text: String, shown: Boolean, onClick: () -> Unit) {
    // Out of sight is out of a screen reader's hearing too.
    val modifier = if (shown) Modifier else Modifier.alpha(0f).clearAndSetSemantics { }
    Word(text, enabled = shown, modifier = modifier, onClick = onClick)
}

/** One step at a time, by words. A slider dragged across E-Ink redraws the photo all the way along. */
@Composable
private fun Stepper(label: String, less: String, more: String, value: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Type.word.copy(color = Ink.white), modifier = Modifier.weight(1f).padding(start = 8.dp))
        Hideable(less, shown = value > -LIGHT_STEPS) { onChange(value - 1) }
        Text(
            text = when {
                value > 0 -> "+$value"
                value < 0 -> "−${-value}"
                else -> "0"
            },
            style = Type.word.copy(color = Ink.white),
            textAlign = TextAlign.Center,
            modifier = Modifier.width(40.dp),
        )
        Hideable(more, shown = value < LIGHT_STEPS) { onChange(value + 1) }
    }
}

/**
 * The picture with the edit applied, drawn straight from the one small copy:
 * turning and mirroring are done by the canvas, and the light by a colour
 * filter, so no step makes another bitmap. While cropping, the whole picture
 * shows with the frame over it; otherwise only what will be kept.
 */
@Composable
private fun EditCanvas(image: ImageBitmap, edit: Edit, cropping: Boolean, ratio: Float?, onCrop: (Crop) -> Unit) {
    val latestEdit by rememberUpdatedState(edit)
    val latestRatio by rememberUpdatedState(ratio)
    val latestOnCrop by rememberUpdatedState(onCrop)
    val density = LocalDensity.current
    val margin = with(density) { CROP_MARGIN.toPx() }
    val reach = with(density) { GRIP_REACH.toPx() }
    val line = with(density) { 2.dp.toPx() }
    val bar = with(density) { 5.dp.toPx() }
    val barLength = with(density) { 22.dp.toPx() }

    Canvas(
        Modifier.fillMaxSize().pointerInput(cropping, image) {
            if (!cropping) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // Everything is measured from the crop as it was when the finger
                // went down, so the frame can't creep away from the finger.
                val start = latestEdit
                val frame = pictureFrame(Size(size.width.toFloat(), size.height.toFloat()), margin, image, start, whole = true)
                val grip = gripAt(down.position, frame.part(start.crop), reach) ?: return@awaitEachGesture
                down.consume()
                var moving = false
                while (true) {
                    val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!finger.pressed) break
                    val moved = finger.position - down.position
                    // A finger resting on a handle shouldn't count as a change.
                    if (!moving && moved.getDistance() < viewConfiguration.touchSlop) continue
                    moving = true
                    finger.consume()
                    latestOnCrop(start.crop.dragged(grip, moved.x / frame.width, moved.y / frame.height, latestRatio))
                }
            }
        },
    ) {
        val frame = pictureFrame(size, if (cropping) margin else 0f, image, edit, whole = cropping)
        val kept = frame.part(edit.crop)
        if (!cropping) {
            clipRect(kept.left, kept.top, kept.right, kept.bottom) { picture(image, edit, frame) }
            return@Canvas
        }
        picture(image, edit, frame)
        clipRect(kept.left, kept.top, kept.right, kept.bottom, clipOp = ClipOp.Difference) {
            drawRect(SHADE, frame.topLeft, frame.size)
        }
        drawRect(Ink.white, kept.topLeft, kept.size, style = Stroke(line))
        // Heavy bars at the corners and the middle of each side: where to take hold.
        for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
            val corner = Offset(if (sx < 0) kept.left else kept.right, if (sy < 0) kept.top else kept.bottom)
            val along = min(barLength, kept.width / 3f)
            val up = min(barLength, kept.height / 3f)
            // Square ends, so the two bars meet in a full corner.
            drawLine(Ink.white, corner, corner + Offset(-sx * along, 0f), strokeWidth = bar, cap = StrokeCap.Square)
            drawLine(Ink.white, corner, corner + Offset(0f, -sy * up), strokeWidth = bar, cap = StrokeCap.Square)
        }
        if (kept.width > 4 * barLength) {
            for (y in listOf(kept.top, kept.bottom)) {
                drawLine(Ink.white, Offset(kept.center.x - barLength / 2f, y), Offset(kept.center.x + barLength / 2f, y), strokeWidth = bar)
            }
        }
        if (kept.height > 4 * barLength) {
            for (x in listOf(kept.left, kept.right)) {
                drawLine(Ink.white, Offset(x, kept.center.y - barLength / 2f), Offset(x, kept.center.y + barLength / 2f), strokeWidth = bar)
            }
        }
    }
}

/** The small copy, turned, mirrored and lightened, filling [frame]. */
private fun DrawScope.picture(image: ImageBitmap, edit: Edit, frame: Rect) {
    // Drawn at its own shape and turned into place: on its side, its width runs down the frame.
    val w = if (edit.sideways) frame.height else frame.width
    val h = if (edit.sideways) frame.width else frame.height
    withTransform({
        // The canvas applies these last to first: turned, then mirrored.
        if (edit.mirrored) scale(-1f, 1f, frame.center)
        rotate(90f * edit.turns, frame.center)
    }) {
        drawImage(
            image = image,
            dstOffset = IntOffset((frame.center.x - w / 2f).roundToInt(), (frame.center.y - h / 2f).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
            colorFilter = if (edit.changesLight) ColorFilter.colorMatrix(ColorMatrix(lightMatrix(edit.brightness, edit.contrast))) else null,
            filterQuality = FilterQuality.Medium,
        )
    }
}

/**
 * Where the whole turned picture sits in [space]. With [whole] it is fitted
 * inside, [margin] in from the edges. Without, it is placed so the crop alone
 * fills the space and the rest of the picture falls outside it.
 */
private fun pictureFrame(space: Size, margin: Float, image: ImageBitmap, edit: Edit, whole: Boolean): Rect {
    val pw = (if (edit.sideways) image.height else image.width).toFloat()
    val ph = (if (edit.sideways) image.width else image.height).toFloat()
    val roomW = (space.width - 2 * margin).coerceAtLeast(1f)
    val roomH = (space.height - 2 * margin).coerceAtLeast(1f)
    val crop = if (whole) Crop.Full else edit.crop
    val scale = min(roomW / (crop.width * pw), roomH / (crop.height * ph))
    val w = pw * scale
    val h = ph * scale
    val left = (space.width - crop.width * w) / 2f - crop.left * w
    val top = (space.height - crop.height * h) / 2f - crop.top * h
    return Rect(left, top, left + w, top + h)
}

/** The part of this rectangle a crop covers. */
private fun Rect.part(c: Crop) = Rect(left + c.left * width, top + c.top * height, left + c.right * width, top + c.bottom * height)

/**
 * What a finger at [at] takes hold of: an edge or corner within [reach], the
 * whole frame from inside it, or nothing from outside. A small frame keeps its
 * middle third for moving, however near the edges are.
 */
private fun gripAt(at: Offset, frame: Rect, reach: Float): Grip? {
    if (at.x < frame.left - reach || at.x > frame.right + reach) return null
    if (at.y < frame.top - reach || at.y > frame.bottom + reach) return null
    val inX = min(reach, frame.width / 3f)
    val inY = min(reach, frame.height / 3f)
    val h = when {
        at.x <= frame.left + inX -> -1
        at.x >= frame.right - inX -> 1
        else -> 0
    }
    val v = when {
        at.y <= frame.top + inY -> -1
        at.y >= frame.bottom - inY -> 1
        else -> 0
    }
    return Grip.of(h, v)
}
