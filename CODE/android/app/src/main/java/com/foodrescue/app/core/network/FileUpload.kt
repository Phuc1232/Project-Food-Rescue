package com.foodrescue.app.core.network

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

/** POST api/v1/files: multipart part "file"; server checks the signature (JPEG/PNG/WebP/PDF) and size (<= 10 MB). */
interface FileApi {
    @Multipart @POST("api/v1/files") suspend fun upload(@Part file: MultipartBody.Part): StoredFileDto
}

@Serializable data class StoredFileDto(val id: String, val originalName: String = "", val mimeType: String = "", val sizeBytes: Long = 0)

/** Uploads a user-chosen file and returns the stored file (id is attached to applications, documents, evidence). */
interface FileUploading { suspend fun upload(uri: String, fallbackName: String = "tai-lieu"): StoredFileDto }

/** Reads a content:// or file:// URI chosen by the user and uploads it; returns the server file id. */
class FileUploader(context: Context, private val api: FileApi) : FileUploading {
    private val resolver = context.applicationContext.contentResolver

    override suspend fun upload(uri: String, fallbackName: String): StoredFileDto {
        val parsed = Uri.parse(uri)
        val (bytes, name, mime) = withContext(Dispatchers.IO) {
            val type = resolver.getType(parsed) ?: when {
                uri.endsWith(".pdf", true) -> "application/pdf"
                uri.endsWith(".png", true) -> "image/png"
                uri.endsWith(".webp", true) -> "image/webp"
                else -> "image/jpeg"
            }
            val display = runCatching {
                resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: parsed.lastPathSegment ?: fallbackName
            val data = checkNotNull(resolver.openInputStream(parsed)) { "Cannot open $uri" }.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024); var total = 0L
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    total += n
                    if (total > MAX_UPLOAD_BYTES) throw ApiException(ApiError.Validation("FILE_TOO_LARGE", "Tệp vượt quá 10 MB.", null, emptyList()))
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            Triple(data, display, type)
        }
        val part = MultipartBody.Part.createFormData("file", name, bytes.toRequestBody(mime.toMediaTypeOrNull()))
        return apiCall { api.upload(part) }
    }

    companion object { const val MAX_UPLOAD_BYTES = 10L * 1024 * 1024 }
}
