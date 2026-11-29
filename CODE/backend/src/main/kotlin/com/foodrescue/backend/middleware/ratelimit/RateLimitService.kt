// AC-15,25,26: RateLimitService responsibility.
package com.foodrescue.backend.middleware.ratelimit

import com.foodrescue.backend.common.exception.ApiException
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Service
class RateLimitService(private val store: RateLimitStore, private val properties: RateLimitProperties) {
    private val secretSpec = SecretKeySpec(properties.secret.toByteArray(), "HmacSHA256")

    fun check(policy: RateLimitPolicy, key: String, increment: Boolean = true) {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(secretSpec)
        val hashed = mac.doFinal(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val (count, retry) = try {
            if (increment) store.count(policy.name, hashed, true) else store.peek(policy.name, hashed)
        } catch (_: DataAccessException) {
            throw ApiException(503, "SERVICE_UNAVAILABLE", "Service unavailable")
        }
        if (if (increment) count > policy.quota else count >= policy.quota)
            throw ApiException(429, "RATE_LIMITED", "Too many requests", retryAfter = retry)
    }
}
