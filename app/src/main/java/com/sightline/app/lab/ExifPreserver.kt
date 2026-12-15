package com.sightline.app.lab

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max

data class ExifSummary(
    val make: String? = null,
    val model: String? = null,
    val focalLength35mm: String? = null,
    val fNumber: String? = null,
    val exposureTime: String? = null,
    val iso: String? = null,
    val dateTime: String? = null,
    val orientation: Int = ExifInterface.ORIENTATION_NORMAL
) {
    fun formatSpecsLine(): String {
        val parts = buildList {
            focalLength35mm?.let { add("${it}mm") }
            fNumber?.let { add("f/$it") }
            exposureTime?.let { add("${it}s") }
            iso?.let { add("ISO $it") }
        }
        return if (parts.isNotEmpty()) parts.joinToString("  ·  ") else "Sightline Lab"
    }

    fun formatCameraLine(): String =
        listOfNotNull(make?.trim(), model?.trim())
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
            .ifEmpty { "Shot on Phone" }

    fun formatRetroDate(): String {
        val raw = dateTime ?: return "26 12 14"
        // EXIF format: "YYYY:MM:DD HH:MM:SS"
        val datePart = raw.substringBefore(' ').split(':')
        if (datePart.size == 3) {
            val yy = datePart[0].takeLast(2)
            val mm = datePart[1]
            val dd = datePart[2]
            return "'$yy $mm $dd"
        }
        return raw.take(10)
    }
}

/**
 * Reads EXIF camera/exposure/date metadata from any content Uri and preserves it onto
 * exported MediaStore JPEGs using androidx.exifinterface.media.ExifInterface.
 */
object ExifPreserver {

    fun readSummary(context: Context, uri: Uri): ExifSummary {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val focal35 = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)
                    ?.trim()
                    ?.takeIf { (it.toIntOrNull() ?: 0) > 0 }
                    ?: exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                        .takeIf { it > 0.5 }?.let { "%.0f".format(it) }
                val fNum = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                    .takeIf { it > 0 }?.let {
                        if (it == it.toInt().toDouble()) "${it.toInt()}" else "%.1f".format(it)
                    }
                val expRaw = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                val expStr = expRaw.takeIf { it > 0 }?.let {
                    if (it < 0.5) "1/${(1.0 / it + 0.5).toInt()}" else "%.1f".format(it)
                }
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED)
                ExifSummary(
                    make = exif.getAttribute(ExifInterface.TAG_MAKE),
                    model = exif.getAttribute(ExifInterface.TAG_MODEL),
                    focalLength35mm = focal35,
                    fNumber = fNum,
                    exposureTime = expStr,
                    iso = iso,
                    dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME),
                    orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                )
            } ?: ExifSummary()
        }.getOrDefault(ExifSummary())
    }

    fun decodeUprightBitmap(context: Context, uri: Uri, maxEdge: Int = 1440): Bitmap? {
        val summary = readSummary(context, uri)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        val longEdge = max(rawW, rawH)
        while (longEdge / (sampleSize * 2) >= maxEdge) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val upright = applyExifOrientation(decoded, summary.orientation)
        if (upright !== decoded) decoded.recycle()
        return upright
    }

    fun saveJpegToGalleryWithExif(
        context: Context,
        bitmap: Bitmap,
        summary: ExifSummary,
        displayName: String = "Sightline_${System.currentTimeMillis()}.jpg"
    ): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Sightline")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val outUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(outUri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            resolver.openFileDescriptor(outUri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                summary.make?.let { exif.setAttribute(ExifInterface.TAG_MAKE, it) }
                summary.model?.let { exif.setAttribute(ExifInterface.TAG_MODEL, it) }
                summary.dateTime?.let { exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, it) }
                summary.iso?.let { exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it) }
                exif.saveAttributes()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(outUri, done, null, null)
            }
            outUri
        } catch (_: Throwable) {
            runCatching { resolver.delete(outUri, null, null) }
            null
        }
    }

    private fun applyExifOrientation(bmp: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
}
