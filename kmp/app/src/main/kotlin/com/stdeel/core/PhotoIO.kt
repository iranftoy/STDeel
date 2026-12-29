package com.stdeel.core

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.ui.geometry.Rect as CropBounds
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

fun cropPhoto(photo: Photo, rect: CropBounds): Photo {
    val bitmap = photo.bitmap.asAndroidBitmap()
    val x = (rect.left*bitmap.width).toInt()
    val y = (rect.top*bitmap.height).toInt()
    val width = ((rect.right*bitmap.width).toInt()-x).coerceAtLeast(1)
    val height = ((rect.bottom*bitmap.height).toInt()-y).coerceAtLeast(1)
    return Bitmap.createBitmap(bitmap,x,y,width,height).photo()
}
