// AC-04,05 (T9.2): Production encoder, secret-safe diagnostics, and request-to-error correlation.
package com.foodrescue.backend

import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.OutputStreamAppender
import com.foodrescue.backend.common.exception.ApiExceptionHandler
import com.foodrescue.backend.middleware.request.RequestIdFilter
import com.foodrescue.backend.monitoring.logging.SafeLogEncoder
import com.foodrescue.backend.monitoring.logging.LogRedactor
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.dao.DataAccessResourceFailureException
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayOutputStream

class MonitoringLoggingTests {
    private val mapper=JsonMapper.builder().build()
    private fun capture(name: String,json: Boolean=true,block: (ch.qos.logback.classic.Logger)->Unit): String {
        val logger=LoggerFactory.getLogger(name) as ch.qos.logback.classic.Logger
        val previous=logger.isAdditive;val level=logger.level
        val bytes=ByteArrayOutputStream()
        val encoder=SafeLogEncoder().apply { context=LoggerFactory.getILoggerFactory() as LoggerContext;this.json=json;start() }
        val appender=OutputStreamAppender<ILoggingEvent>().apply { context=encoder.context;this.encoder=encoder;outputStream=bytes;start() }
        logger.addAppender(appender);logger.isAdditive=false;logger.level=ch.qos.logback.classic.Level.INFO
        try {block(logger)} finally {logger.detachAppender(appender);appender.stop();logger.isAdditive=previous;logger.level=level}
        return bytes.toString(Charsets.UTF_8)
    }

    @Test fun `AC-05 both log formats remove credentials PII and exception cause messages`() {
        val secrets=listOf("PW_SENTINEL","ACCESS_SENTINEL","REFRESH_SENTINEL","KEY_SENTINEL","123456789012345","PICKUP_SENTINEL","private@example.test","ROOT_CAUSE_SENTINEL")
        for(json in listOf(true,false)) {
            val text=capture("monitoring.redaction.test",json) { log ->
                MDC.put("requestId","correlation-test")
                try {log.error("password=PW_SENTINEL accessToken=ACCESS_SENTINEL refreshToken=REFRESH_SENTINEL apiKey=KEY_SENTINEL accountNumber=123456789012345 pickupCode=PICKUP_SENTINEL email=private@example.test\nforged-line",
                    IllegalStateException("ROOT_CAUSE_SENTINEL",RuntimeException("ROOT_CAUSE_SENTINEL")))} finally {MDC.remove("requestId")}
            }
            secrets.forEach {assertFalse(text.contains(it),"Leaked $it")};assertEquals(1,text.lineSequence().filter(String::isNotBlank).count())
            assertTrue(text.contains("IllegalStateException"));assertTrue(text.contains("correlation-test"))
            if(json) {val node=mapper.readTree(text);assertEquals("ERROR",node["level"].asString());assertNotNull(node["exception"]["frames"])}
        }
    }

    @Test fun `AC-05 JSON secrets bearer JWT and PEM blocks are removed before line formatting`() {
        val text=LogRedactor.redact("""{"password":"PW_VALUE with spaces","refresh_token":"REFRESH_VALUE","checksumKey":"KEY_VALUE","account_number":"BANK_VALUE","pickup_code":"PICKUP_VALUE"} Bearer TOKEN_VALUE eyJabcdefghijk.abcdefghijklm.abcdef -----BEGIN PRIVATE KEY-----
            PEM_VALUE
            -----END PRIVATE KEY-----""")
        for(secret in listOf("PW_VALUE","REFRESH_VALUE","KEY_VALUE","BANK_VALUE","PICKUP_VALUE","TOKEN_VALUE","eyJabcdefghijk","PEM_VALUE"))assertFalse(text.contains(secret),secret)
    }

    @Test fun `AC-04 error logs correlate with response and MDC is cleaned for 500 and 503`() {
        for((exception,status) in listOf(IllegalStateException("PASSWORD_SENTINEL") to 500,DataAccessResourceFailureException("SQL_SECRET_SENTINEL") to 503)) {
            val request=MockHttpServletRequest("GET","/api/v1/accounts/me");request.addHeader("X-Request-ID","untrusted")
            val response=MockHttpServletResponse()
            val logs=capture(ApiExceptionHandler::class.java.name) {
                RequestIdFilter().doFilter(request,response,jakarta.servlet.FilterChain {_,_ ->
                    val r=ApiExceptionHandler().handle(exception,request);response.status=r.statusCode.value()
                    response.writer.write(mapper.writeValueAsString(r.body))
                })
            }
            val id=response.getHeader("X-Request-ID");assertNotEquals("untrusted",id)
            assertEquals(status,response.status);assertEquals(id,mapper.readTree(response.contentAsString)["requestId"].asString())
            val event=mapper.readTree(logs);assertEquals(id,event["requestId"].asString());assertTrue(event["message"].asString().contains(status.toString()))
            assertFalse(logs.contains("PASSWORD_SENTINEL"));assertFalse(logs.contains("SQL_SECRET_SENTINEL"));assertNull(MDC.get("requestId"))
        }
    }
}
