package com.stdeel.core

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

private fun Bitmap.photo(): Photo {
    val output = ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.JPEG,88,output))
    return Photo(asImageBitmap(),output.toByteArray())
}

fun loadPhoto(context: Context, uri: Uri): Photo {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)) { decoder,info,_ ->
            val scale = 1920f/maxOf(info.size.width,info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1),
                (info.size.height*scale).toInt().coerceAtLeast(1))
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }.photo()
    }
    fun input() = checkNotNull(resolver.openInputStream(uri))
    val options = BitmapFactory.Options().apply { inJustDecodeBounds=true }
    input().use { BitmapFactory.decodeStream(it,null,options) }
    options.inJustDecodeBounds=false
    while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize > 2400) options.inSampleSize*=2
    val bitmap = input().use { checkNotNull(BitmapFactory.decodeStream(it,null,options)) }
    val exif = input().use { ExifInterface(it) }
    val matrix = Matrix()
    if (exif.isFlipped) matrix.postScale(-1f,1f)
    matrix.postRotate(exif.rotationDegrees.toFloat())
    return Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true).photo()
}

fun previewPhoto(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1280) {
        options.inSampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

fun cropPhoto(photo: Photo, edit: CropEdit): Photo {
    if (edit == CropEdit()) return photo
    val bitmap = photo.bitmap.asAndroidBitmap()
    val bounds = edit.sourcePixels(bitmap.width, bitmap.height)
    val matrix = Matrix().apply { setRotate(edit.turns * 90f) }
    return Bitmap.createBitmap(bitmap, bounds.left, bounds.top, bounds.width, bounds.height, matrix, false).photo()
}
