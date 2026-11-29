package com.foodrescue.app.core.network

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

/** Runs one Retrofit call and turns every failure into [ApiException] with a typed [ApiError]. */
suspend fun <T> apiCall(block: suspend () -> T): T = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (http: HttpException) {
    throw ApiException(errorOf(http.code(), http.response()))
} catch (io: IOException) {
    throw ApiException(ApiError.Network(io))
} catch (api: ApiException) {
    throw api
} catch (other: kotlinx.serialization.SerializationException) {
    throw ApiException(ApiError.Server(200, "BAD_RESPONSE", other.message.orEmpty(), null))
}

/** For endpoints answering 202/204 without a body: returns Unit or throws [ApiException]. */
suspend fun apiCallNoContent(block: suspend () -> Response<Unit>) {
    val response = apiCall(block)
    if (!response.isSuccessful) throw ApiException(errorOf(response.code(), response))
}

internal fun errorOf(status: Int, response: Response<*>?): ApiError {
    val raw = runCatching { response?.errorBody()?.string() }.getOrNull()
    val body = raw?.takeIf { it.isNotBlank() }?.let { runCatching { ApiJson.decodeFromString(ApiErrorBody.serializer(), it) }.getOrNull() }
    val requestId = body?.requestId ?: response?.headers()?.get(REQUEST_ID_HEADER)
    return ApiError.from(status, body?.copy(requestId = requestId) ?: ApiErrorBody(requestId = requestId), response?.headers()?.get("Retry-After"))
}

const val REQUEST_ID_HEADER = "X-Request-ID"
const val IDEMPOTENCY_HEADER = "Idempotency-Key"
