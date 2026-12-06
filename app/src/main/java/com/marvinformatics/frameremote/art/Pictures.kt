package com.marvinformatics.frameremote.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns any picture the phone can read into a JPEG the TV accepts. */
object Pictures {
    const val WIDTH = 3840
    const val HEIGHT = 2160

    /** [fill] crops to the screen's 16:9; otherwise the whole picture is kept. */
    suspend fun jpeg(context: Context, uri: Uri, fill: Boolean): ByteArray = withContext(Dispatchers.IO) {
        var bitmap = decode(context, uri)
        if (fill) {
            val w = min(bitmap.width, (bitmap.height.toLong() * WIDTH / HEIGHT).toInt())
            val h = min(bitmap.height, (bitmap.width.toLong() * HEIGHT / WIDTH).toInt())
            bitmap = Bitmap.createBitmap(bitmap, (bitmap.width - w) / 2, (bitmap.height - h) / 2, w, h)
        }
        val scale = min(1f, min(WIDTH.toFloat() / bitmap.width, HEIGHT.toFloat() / bitmap.height))
        if (scale < 1f) {
            bitmap = Bitmap.createScaledBitmap(
                bitmap,
                max(1, (bitmap.width * scale).roundToInt()),
                max(1, (bitmap.height * scale).roundToInt()),
                true,
            )
        }
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    private fun decode(context: Context, uri: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applies the camera's rotation tag.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                var sample = 1
                while (max(info.size.width, info.size.height) / (sample * 2) >= WIDTH) sample *= 2
                decoder.setTargetSampleSize(sample)
            }
        }
        return context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
            ?: error("Not a picture")
    }
}
