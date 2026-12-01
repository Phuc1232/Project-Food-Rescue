package com.foodrescue.app.core.network

import kotlinx.serialization.Serializable

/** Server error body: {code,message,requestId,timestamp,fieldErrors}. */
@Serializable
data class ApiErrorBody(
    val code: String = "",
    val message: String = "",
    val requestId: String? = null,
    val timestamp: String? = null,
    val fieldErrors: List<FieldViolation> = emptyList(),
)

@Serializable
data class FieldViolation(val field: String = "", val message: String = "", val code: String? = null)

/** Typed failure of one API call; see docs/android-integration.md section 5. */
sealed class ApiError(open val code: String, open val serverMessage: String, open val requestId: String?) {
    data class Validation(override val code: String, override val serverMessage: String, override val requestId: String?,
        val fields: List<FieldViolation>) : ApiError(code, serverMessage, requestId)
    data class Unauthorized(override val code: String, override val serverMessage: String, override val requestId: String?) : ApiError(code, serverMessage, requestId)
    data class Forbidden(override val code: String, override val serverMessage: String, override val requestId: String?) : ApiError(code, serverMessage, requestId)
    data class NotFound(override val code: String, override val serverMessage: String, override val requestId: String?) : ApiError(code, serverMessage, requestId)
    data class Conflict(override val code: String, override val serverMessage: String, override val requestId: String?) : ApiError(code, serverMessage, requestId)
    data class RateLimited(override val code: String, override val serverMessage: String, override val requestId: String?,
        val retryAfterSeconds: Long?) : ApiError(code, serverMessage, requestId)
    data class Server(val status: Int, override val code: String, override val serverMessage: String, override val requestId: String?) : ApiError(code, serverMessage, requestId)
    /** No HTTP answer (offline, DNS, TLS, timeout). The outcome of a write is unknown. */
    data class Network(val cause: Throwable) : ApiError("NETWORK", cause.message.orEmpty(), null)

    companion object {
        fun from(status: Int, body: ApiErrorBody?, retryAfter: String?): ApiError {
            val code = body?.code?.ifBlank { null } ?: "HTTP_$status"
            val message = body?.message.orEmpty()
            val id = body?.requestId
            return when (status) {
                400, 413, 415, 422 -> Validation(code, message, id, body?.fieldErrors.orEmpty())
                401 -> Unauthorized(code, message, id)
                403 -> Forbidden(code, message, id)
                404 -> NotFound(code, message, id)
                409 -> Conflict(code, message, id)
                429 -> RateLimited(code, message, id, retryAfter?.trim()?.toLongOrNull())
                else -> Server(status, code, message, id)
            }
        }
    }
}

/** Thrown by remote repositories so existing ViewModels (which catch Exception) keep working. */
class ApiException(val error: ApiError) : Exception("${error.code}: ${error.serverMessage}", (error as? ApiError.Network)?.cause)

/** Vietnamese text for a failure, with the request id kept for support. */
fun ApiError.userMessage(): String {
    val text = when (this) {
        is ApiError.Network -> "Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại."
        is ApiError.Unauthorized -> "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
        is ApiError.Forbidden -> "Bạn không có quyền thực hiện thao tác này."
        is ApiError.NotFound -> "Không tìm thấy dữ liệu hoặc dữ liệu không còn khả dụng."
        is ApiError.Conflict -> "Dữ liệu vừa thay đổi. Vui lòng tải lại rồi thử lại."
        is ApiError.RateLimited -> "Bạn thao tác quá nhanh." + (retryAfterSeconds?.let { " Thử lại sau $it giây." } ?: "")
        is ApiError.Validation -> fields.firstOrNull()?.message?.ifBlank { null } ?: serverMessage.ifBlank { "Thông tin chưa hợp lệ." }
        is ApiError.Server -> when (code) {
            "PAYMENT_PROVIDER_UNAVAILABLE" -> "Chưa xác định được trạng thái mã QR. Nếu đã chuyển khoản, vui lòng không chuyển thêm. Bạn có thể kiểm tra lại trong chi tiết đơn."
            "PAYMENT_PROVIDER_REJECTED" -> "payOS đã từ chối tạo mã QR. Bạn có thể thử lại nếu đơn còn thời gian giữ hộp."
            else -> "Máy chủ đang gặp sự cố. Vui lòng thử lại sau."
        }
    }
    return requestId?.let { "$text (Mã yêu cầu: $it)" } ?: text
}

fun Throwable.apiErrorOrNull(): ApiError? = (this as? ApiException)?.error
