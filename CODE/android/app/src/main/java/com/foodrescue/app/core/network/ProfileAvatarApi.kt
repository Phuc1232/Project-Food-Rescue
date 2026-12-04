package com.foodrescue.app.core.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ThumbnailUtils
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.foodrescue.app.di.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.PUT
import retrofit2.http.Url
import java.io.File

@Serializable internal data class AvatarSelection(val fileId: String)

internal interface ProfileAvatarApi {
    @PUT suspend fun select(@Url path: String, @Body body: AvatarSelection): Response<Unit>
    @DELETE suspend fun remove(@Url path: String): Response<Unit>
}

internal suspend fun saveProfileAvatar(context: Context, endpoint: String, uri: Uri?) {
    val api = NetworkModule.api<ProfileAvatarApi>()
    if (uri == null) {
        apiCallNoContent { api.remove(endpoint) }
        return
    }
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1024) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val bitmap = requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
        val exif = resolver.openInputStream(uri)?.use { runCatching { ExifInterface(it) }.getOrNull() }
        val transform = Matrix().apply {
            if (exif?.isFlipped == true) postScale(-1f, 1f)
            postRotate((exif?.rotationDegrees ?: 0).toFloat())
        }
        val corrected = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
        val size = minOf(384, corrected.width, corrected.height)
        val thumbnail = ThumbnailUtils.extractThumbnail(corrected, size, size)
        val temp = File.createTempFile("avatar-", ".jpg", context.cacheDir)
        try {
            temp.outputStream().use { check(thumbnail.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
            val uploaded = NetworkModule.fileUploader.upload(Uri.fromFile(temp).toString(), "avatar.jpg")
            apiCallNoContent { api.select(endpoint, AvatarSelection(uploaded.id)) }
        } finally {
            temp.delete()
            listOf(bitmap, corrected, thumbnail).distinct().forEach { it.recycle() }
        }
    }
}
