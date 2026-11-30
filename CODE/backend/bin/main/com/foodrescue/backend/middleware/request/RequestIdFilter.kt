// AC-25,26: RequestIdFilter responsibility.
package com.foodrescue.backend.middleware.request

import jakarta.servlet.FilterChain
import jakarta.servlet.http.*
import org.slf4j.MDC
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID
class RequestIdFilter : OncePerRequestFilter() {
    private val log = org.slf4j.LoggerFactory.getLogger(javaClass)
    override fun doFilterInternal(request: HttpServletRequest,response: HttpServletResponse,chain: FilterChain) {
        val id=UUID.randomUUID().toString()
        request.setAttribute("requestId",id); response.setHeader("X-Request-ID",id); MDC.put("requestId",id)
        val started = System.nanoTime()
        var failed = false
        try { chain.doFilter(request,response) }
        catch (error: Exception) { failed = true; throw error }
        finally {
            try {
                val route = request.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)?.toString() ?: "unmatched"
                log.info("HTTP request completed: method={} route={} status={} durationMs={}",
                    request.method, route, if (failed) 500 else response.status, (System.nanoTime()-started)/1_000_000)
            } finally { MDC.remove("requestId") }
        }
    }
}
