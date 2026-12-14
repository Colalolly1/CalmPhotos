package com.calmphotos.edit

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import coil.imageLoader
import com.calmphotos.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A photo read for editing: a copy small enough for the screen, and the size of the real one. */
class Opened(val bitmap: Bitmap, val fullWidth: Int, val fullHeight: Int)

/** Where an edited copy went. [folder] is the media store's path, such as "DCIM/Camera/". */
class SavedCopy(val uri: Uri, val folder: String) {
    /** The folder as Albums names it: "Camera". */
    val album: String get() = folder.trimEnd('/').substringAfterLast('/')
}

/**
 * Reads a photo, applies an [Edit] to it and saves the result as a new photo
 * beside the original. The original is never written to, so there is nothing
 * to undo and Android has no reason to ask for consent.
 */
object PhotoEdits {

    /**
     * The most pixels a saved photo is worked on at. Two copies are in memory
     * at once, the photo and the edited one, at four bytes a pixel, so this is
     * about 250 MB at the very most. A camera that shoots larger than this is
     * saved a little smaller.
     */
    private const val MOST_PIXELS = 32_000_000L

    /** Below this there is no point shrinking further to save memory. */
    private const val FEWEST_PIXELS = 2_000_000L

    private const val JPEG_QUALITY = 95

    /** Where a copy goes when the original's folder is one photos can't be added to. */
    private const val SPARE_FOLDER = "Pictures/Edited/"

    /** The photo at [uri], upright, no longer than [longest] on its long side. */
    suspend fun open(context: Context, uri: Uri, longest: Int): Opened = withContext(Dispatchers.IO) {
        decode(context.contentResolver, uri, longest = longest)
    }

    private fun decode(
        resolver: ContentResolver,
        uri: Uri,
        longest: Int = Int.MAX_VALUE,
        mostPixels: Long = Long.MAX_VALUE,
    ): Opened {
        var fullW = 0
        var fullH = 0
        // ImageDecoder turns the picture the right way up by its EXIF itself,
        // and the size it reports is already the upright one.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            fullW = info.size.width
            fullH = info.size.height
            // Software, because the edit is drawn with a plain Canvas, which
            // can't read a bitmap that lives on the graphics chip.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val bySide = longest.toDouble() / max(fullW, fullH)
            val byArea = sqrt(mostPixels.toDouble() / (fullW.toLong() * fullH))
            val scale = min(1.0, min(bySide, byArea))
            if (scale < 1.0) {
                decoder.setTargetSize(
                    (fullW * scale).roundToInt().coerceAtLeast(1),
                    (fullH * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
        return Opened(bitmap, fullW, fullH)
    }

    /**
     * [src] with [edit] applied, as a new bitmap. Quarter turns and whole-pixel
     * crops land every pixel exactly on another, so nothing is resampled or
     * softened. [opaque] lays the picture on white, for formats with no
     * transparency.
     */
    fun render(src: Bitmap, edit: Edit, opaque: Boolean = true): Bitmap {
        val ow = if (edit.sideways) src.height else src.width
        val oh = if (edit.sideways) src.width else src.height
        val crop = edit.crop.toPixels(ow, oh)
        val out = Bitmap.createBitmap(crop.width, crop.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (opaque) canvas.drawColor(Color.WHITE)
        val place = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postRotate(90f * edit.turns)
            if (edit.mirrored) postScale(-1f, 1f)
            postTranslate(ow / 2f - crop.left, oh / 2f - crop.top)
        }
        val paint = Paint()
        if (edit.changesLight) {
            paint.colorFilter = ColorMatrixColorFilter(lightMatrix(edit.brightness, edit.contrast))
        }
        canvas.drawBitmap(src, place, paint)
        return out
    }

    /** The whole photo with [edit] applied, at full size unless memory runs short. */
    private fun renderFull(context: Context, uri: Uri, edit: Edit, opaque: Boolean): Bitmap {
        var mostPixels = MOST_PIXELS
        while (true) {
            var src: Bitmap? = null
            try {
                src = decode(context.contentResolver, uri, mostPixels = mostPixels).bitmap
                return render(src, edit, opaque)
            } catch (e: OutOfMemoryError) {
                // Give back what can be given back and try at half the size.
                context.imageLoader.memoryCache?.clear()
                mostPixels /= 2
                if (mostPixels < FEWEST_PIXELS) throw IOException("Not enough memory to save this photo.", e)
            } finally {
                src?.recycle()
            }
        }
    }

    /**
     * Saves [item] with [edit] applied as a new photo and returns where it
     * went. The copy goes in the original's folder and carries its date, so it
     * sits next to it on the wall. A PNG stays a PNG; everything else becomes
     * a JPEG.
     */
    suspend fun save(context: Context, item: MediaItem, edit: Edit): SavedCopy = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val png = item.mime.equals("image/png", ignoreCase = true)
        val edited = renderFull(context, item.uri, edit, opaque = !png)
        try {
            val name = item.name.substringBeforeLast('.').ifBlank { "Photo" } + "_edited." + if (png) "png" else "jpg"
            val mime = if (png) "image/png" else "image/jpeg"
            // Android only lets an app add pictures under DCIM and Pictures.
            val wanted = item.relativePath.takeIf { it.startsWith("DCIM/") || it.startsWith("Pictures/") } ?: SPARE_FOLDER
            val (uri, folder) = try {
                insertPending(resolver, name, mime, wanted) to wanted
            } catch (e: IllegalArgumentException) {
                if (wanted == SPARE_FOLDER) throw e
                insertPending(resolver, name, mime, SPARE_FOLDER) to SPARE_FOLDER
            }
            try {
                val stream = resolver.openOutputStream(uri) ?: throw IOException("The new photo could not be opened for writing.")
                stream.use {
                    val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (!edited.compress(format, JPEG_QUALITY, it)) throw IOException("The photo could not be encoded.")
                }
                // Losing the camera details is no reason to lose the photo.
                try { carryDetails(resolver, item, uri) } catch (_: Exception) { }
                // Only now does the photo appear to this app and every other.
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                // Never leave half a file behind.
                try { resolver.delete(uri, null, null) } catch (_: Exception) { }
                throw e
            }
            SavedCopy(uri, folder)
        } finally {
            edited.recycle()
        }
    }

    private fun insertPending(resolver: ContentResolver, name: String, mime: String, folder: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return resolver.insert(collection, values) ?: throw IOException("The phone would not make room for a new photo.")
    }

    /** What the camera recorded, worth keeping on the copy. Location is left behind on purpose. */
    private val KEPT = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE,
    )

    private val exifDate = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)
    private val exifOffset = DateTimeFormatter.ofPattern("xxx", Locale.US)

    /**
     * Copies the camera details across and stamps the copy with the original's
     * moment. Android reads a photo's date from its EXIF when it is published,
     * not from anything an app says, so this is what keeps the copy beside the
     * original instead of at the top of the wall as if taken today. The offset
     * is written too, which makes the moment exact rather than a guess at the
     * time zone.
     */
    private fun carryDetails(resolver: ContentResolver, item: MediaItem, to: Uri) {
        val old = try {
            resolver.openInputStream(item.uri)?.use { ExifInterface(it) }
        } catch (_: Exception) {
            null
        }
        resolver.openFileDescriptor(to, "rw")?.use { file ->
            val fresh = ExifInterface(file.fileDescriptor)
            if (old != null) for (tag in KEPT) old.getAttribute(tag)?.let { fresh.setAttribute(tag, it) }
            // The turn is in the pixels now.
            fresh.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            val taken = Instant.ofEpochMilli(item.takenAt).atZone(ZoneId.systemDefault())
            val moment = exifDate.format(taken)
            val offset = exifOffset.format(taken)
            val millis = "%03d".format(Locale.US, item.takenAt.mod(1000L))
            fresh.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, moment)
            fresh.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
            fresh.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, millis)
            fresh.setAttribute(ExifInterface.TAG_DATETIME, moment)
            fresh.setAttribute(ExifInterface.TAG_OFFSET_TIME, offset)
            fresh.setAttribute(ExifInterface.TAG_SOFTWARE, "CalmPhotos")
            fresh.saveAttributes()
        }
    }
}
