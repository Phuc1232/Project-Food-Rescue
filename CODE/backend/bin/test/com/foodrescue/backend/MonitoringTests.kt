// AC-01,02,05,06 (T9.2): Admin metrics authorization and live PostgreSQL business gauges.
package com.foodrescue.backend

import com.foodrescue.backend.support.StoreTestFixtures
import com.foodrescue.backend.payment.gateway.FakePaymentGateway
import com.foodrescue.backend.payment.gateway.PaymentGateway
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.ActiveProfiles

abstract class MonitoringAccessChecks : StoreTestFixtures() {
    @Test fun `AC-01 metrics require admin while probes hide details and sensitive endpoints stay closed`() {
        val admin=makeAdmin("admin@example.test")
        val owner=user("owner@example.test")
        val store=store(owner,admin)
        val staff=staffWith(store,owner,"staff@example.test",listOf("MENU_VIEW","BOX_PACK","BOX_MANAGE","ORDER_VIEW","PICKUP_HANDLE","NO_SHOW_CONFIRM"))
        val customer=user("customer@example.test")
        for(path in listOf("/actuator/metrics","/actuator/metrics/jvm.memory.used")) {
            assertEquals(401,call(path).statusCode(),path)
            for(token in listOf(owner,staff,customer)) assertEquals(403,call(path,token=token).statusCode(),path)
            val r=call(path,token=admin);assertEquals(200,r.statusCode(),r.body())
        }
        for(path in listOf("/actuator/env","/actuator/configprops","/actuator/heapdump","/actuator/beans","/actuator/mappings")) {
            assertEquals(401,call(path).statusCode(),path)
            assertEquals(403,call(path,token=admin).statusCode(),path)
        }
        for(path in listOf("/actuator/health/liveness","/actuator/health/readiness")) {
            val r=call(path);assertEquals(200,r.statusCode());assertFalse(r.body().contains("components"))
        }
    }
}

class MonitoringTests : MonitoringAccessChecks() {
    @Autowired lateinit var gateway: PaymentGateway
    @Test fun `AC-04 provider 503 log contains the request id returned over real HTTP`() {
        val admin=makeAdmin("admin@example.test");val owner=user("owner@example.test");val customer=user("customer@example.test")
        val store=store(owner,admin);openAllWeek(store,owner);val batch=openOffer(store,owner)
        val order=json(placeOrder(customer,batch))["id"].asString()
        val fake=gateway as FakePaymentGateway;fake.failNext=com.foodrescue.backend.payment.gateway.PaymentGatewayException.Kind.TIMEOUT
        val logger=org.slf4j.LoggerFactory.getLogger(com.foodrescue.backend.common.exception.ApiExceptionHandler::class.java) as ch.qos.logback.classic.Logger
        val appender=ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>().apply { context=logger.loggerContext;start() }
        logger.addAppender(appender)
        try {
            val response=call("/api/v1/orders/$order/payment","POST",token=customer)
            assertEquals(503,response.statusCode(),response.body());val id=json(response)["requestId"].asString()
            assertEquals(id,response.headers().firstValue("X-Request-ID").orElse(""))
            assertTrue(appender.list.any { it.mdcPropertyMap["requestId"]==id && it.formattedMessage.contains("503") })
        } finally {logger.detachAppender(appender);appender.stop();fake.reset()}
    }
    @Test fun `AC-02 live gauges follow payment refund and notification state transitions without PII labels`() {
        val admin=makeAdmin("admin@example.test");val owner=user("owner@example.test");val customer=user("customer@example.test")
        val store=store(owner,admin);openAllWeek(store,owner)
        val queries=mapOf(
            "foodrescue.payments.pending_requests" to "select count(*) from payment_request p join customer_order o on o.id=p.order_id where p.status in ('PENDING','READY') and o.status='PENDING_PAYMENT'",
            "foodrescue.payments.requires_review" to "select count(*) from payment where status='REQUIRES_REVIEW'",
            "foodrescue.refund_requests.pending" to "select count(*) from refund_request where status in ('PENDING','APPROVED')",
            "foodrescue.notifications.failed" to "select count(*) from notification where status='FAILED'")
        fun verify() { for((name,sql) in queries) {
            val response=call("/actuator/metrics/$name",token=admin);assertEquals(200,response.statusCode(),response.body())
            val node=json(response);assertEquals(jdbc.queryForObject(sql,Long::class.java)!!.toDouble(),node["measurements"][0]["value"].asDouble(),name)
            assertEquals(0,node["availableTags"].size(),name)
            assertFalse(response.body().contains("@example.test"))
        } }
        verify()
        val batch=openOffer(store,owner,boxes=2)
        val created=placeOrder(customer,batch);assertEquals(201,created.statusCode(),created.body());val order=json(created)["id"].asString()
        val payment=call("/api/v1/orders/$order/payment","POST",token=customer);assertEquals(201,payment.statusCode(),payment.body());val code=json(payment)["providerOrderCode"].asLong()
        verify();assertEquals(1,jdbc.queryForObject(queries.values.first(),Int::class.java))
        val fake=gateway as FakePaymentGateway
        assertEquals(200,call("/api/v1/payments/webhooks/payos","POST",fake.webhookFor(code,30000,"METRICS-PAID")).statusCode())
        verify();assertEquals(0,jdbc.queryForObject(queries.values.first(),Int::class.java))
        assertEquals(200,call("/api/v1/payments/webhooks/payos","POST",fake.webhookFor(code,1000,"METRICS-EXCESS")).statusCode())
        assertEquals(1,jdbc.queryForObject(queries["foodrescue.payments.requires_review"]!!,Int::class.java))
        // Keep refund and excess-payment scenarios on separate orders: existing pending obligations reserve refundable funds.
        val refundOrder=json(placeOrder(customer,batch))["id"].asString()
        val refundPayment=call("/api/v1/orders/$refundOrder/payment","POST",token=customer);assertEquals(201,refundPayment.statusCode(),refundPayment.body())
        assertEquals(200,call("/api/v1/payments/webhooks/payos","POST",fake.webhookFor(json(refundPayment)["providerOrderCode"].asLong(),30000,"METRICS-REFUND")).statusCode())
        val cancel=call("/api/v1/orders/$refundOrder/cancel","POST",mapOf("reason" to "Metrics cancellation"),customer);assertEquals(200,cancel.statusCode(),cancel.body())
        assertTrue(jdbc.queryForObject(queries["foodrescue.refund_requests.pending"]!!,Int::class.java)!!>0)
        jdbc.update("update notification set status='FAILED' where id=(select id from notification limit 1)")
        verify();assertEquals(1,jdbc.queryForObject(queries["foodrescue.notifications.failed"]!!,Int::class.java))
        jdbc.update("update notification set status='SENT' where status='FAILED'");verify()
    }
}

@ActiveProfiles(profiles=["prod"],inheritProfiles=false)
@org.springframework.test.context.TestPropertySource(properties=["logging.config=classpath:logback-spring.xml"])
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class ProductionMonitoringTests : MonitoringAccessChecks() {
    @Test fun `AC-04 production uses the actual structured stdout encoder`() {
        val root=org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as ch.qos.logback.classic.Logger
        val appender=root.getAppender("CONSOLE") as ch.qos.logback.core.ConsoleAppender<*>
        val encoder=appender.encoder as com.foodrescue.backend.monitoring.logging.SafeLogEncoder
        assertTrue(encoder.json)
    }
}
