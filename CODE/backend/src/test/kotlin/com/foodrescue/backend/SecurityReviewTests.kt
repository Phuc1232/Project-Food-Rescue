// AC-01..05 (T9.3): API security boundaries and browser/native integration regressions.
package com.foodrescue.backend

import com.foodrescue.backend.support.StoreTestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.test.context.TestPropertySource
import java.net.URI
import java.net.http.*
import java.util.UUID

@TestPropertySource(properties=["auth.cors-origins=https://web.example.test"])
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class SecurityReviewTests : StoreTestFixtures() {
    private val http=HttpClient.newHttpClient()
    private fun preflight(origin: String,headers: String="authorization,content-type,idempotency-key"): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI("http://localhost:$port$contextPath/api/v1/stores/${UUID.randomUUID()}/finance/payout-account"))
            .header("Origin",origin).header("Access-Control-Request-Method","PUT").header("Access-Control-Request-Headers",headers)
            .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString())

    @Test fun `AC-04 allowed browser PUT accepts idempotency header while untrusted origins and headers are denied`() {
        val r=preflight("https://web.example.test");assertEquals(200,r.statusCode(),r.body())
        assertEquals("https://web.example.test",r.headers().firstValue("Access-Control-Allow-Origin").orElse(""))
        assertTrue(r.headers().firstValue("Access-Control-Allow-Methods").orElse("").contains("PUT"))
        assertTrue(r.headers().firstValue("Access-Control-Allow-Headers").orElse("").lowercase().contains("idempotency-key"))
        assertFalse(r.headers().firstValue("Access-Control-Allow-Credentials").isPresent)
        assertEquals(403,preflight("https://evil.example.test").statusCode())
        assertEquals(403,preflight("https://web.example.test","authorization,x-override-role").statusCode())
    }

    @Test fun `AC-01 every documented admin operation rejects each non-admin role before request processing`() {
        val admin=makeAdmin("admin@example.test");val owner=user("owner@example.test");val store=store(owner,admin)
        val staff=staffWith(store,owner,"staff@example.test",listOf("MENU_VIEW","BOX_PACK","BOX_MANAGE","ORDER_VIEW","PICKUP_HANDLE","NO_SHOW_CONFIRM"))
        val customer=user("customer@example.test")
        val spec=mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("docs/api/openapi.yaml")))
        var checked=0
        for((path,methods) in spec["paths"].properties()) {
            if(!path.startsWith("/api/v1/admin/"))continue
            val actual=path.replace(Regex("\\{[^}]+}"),UUID.randomUUID().toString())
            for((method,_) in methods.properties()) {
                if(method !in listOf("get","post","put","patch","delete"))continue
                assertEquals(401,call(actual,method.uppercase(),if(method=="get") null else emptyMap<String,String>()).statusCode(),"$method $path anonymous")
                for((role,token) in listOf("Customer" to customer,"Owner" to owner,"Staff" to staff)) {
                    val r=call(actual,method.uppercase(),if(method=="get") null else emptyMap<String,String>(),token)
                    assertEquals(403,r.statusCode(),"$role $method $path ${r.body()}")
                };checked++
            }
        }
        assertTrue(checked>30,"Inventory must exercise the whole admin surface")
    }

    @Test fun `AC-01 cross-store reads and valid writes cannot access another owner data or change state`() {
        val admin=makeAdmin("admin@example.test");val owner=user("owner@example.test");val store=store(owner,admin)
        val stranger=user("stranger@example.test");val second=store(stranger,admin,"Second store")
        for(path in listOf("/profile","/history","/staff","/menu-items","/box-templates","/sale-batches","/orders","/finance/revenue","/finance/settlements","/finance/payout-accounts")) {
            val r=call("/api/v1/stores/$store$path",token=stranger)
            assertTrue(r.statusCode() in listOf(403,404),"$path ${r.statusCode()} ${r.body()}")
        }
        val oldVersion=version(store,owner)
        val r=patch(store,stranger,mapOf("version" to oldVersion,"description" to "intrusion"));assertEquals(403,r.statusCode(),r.body())
        assertEquals(oldVersion,version(store,owner));assertNotEquals("intrusion",json(profile(store,owner))["description"].asString())
        assertEquals(200,profile(second,stranger).statusCode())
        val item=call("/api/v1/stores/$store/menu-items","POST",mapOf("name" to "Secret item","categoryCode" to "BAKERY","listedPrice" to 25000,"ingredients" to "Flour","safetyWarnings" to "Gluten"),owner)
        assertEquals(201,item.statusCode(),item.body());val itemId=json(item)["item"]["id"].asString()
        assertEquals(404,call("/api/v1/stores/$second/menu-items/$itemId",token=stranger).statusCode())
        openAllWeek(store,owner);val batch=openOffer(store,owner)
        assertEquals(404,call("/api/v1/stores/$second/sale-batches/$batch",token=stranger).statusCode())
        val buyer=user("buyer@example.test");val order=json(placeOrder(buyer,batch))["id"].asString()
        assertEquals(404,call("/api/v1/stores/$second/orders/$order",token=stranger).statusCode())
        for(suffix in listOf("","/payment","/pickup-code","/refunds"))assertEquals(404,call("/api/v1/orders/$order$suffix",token=stranger).statusCode())
    }

    @Test fun `AC-02 mass assignment cannot grant roles and browser response exposes diagnostic headers`() {
        val customer=user("customer@example.test")
        for(field in listOf("roles","status","passwordHash","ownerId")) {
            val r=call("/api/v1/accounts/me","PATCH",mapOf("version" to 0,"displayName" to "Changed",field to "ADMIN"),customer)
            assertEquals(400,r.statusCode(),r.body())
        }
        assertEquals(0,count("select count(*) from account_role where role='ADMIN'"))
        val r=http.send(HttpRequest.newBuilder(URI("http://localhost:$port$contextPath/api/v1/accounts/me"))
            .header("Origin","https://web.example.test").header("Authorization","Bearer $customer").GET().build(),HttpResponse.BodyHandlers.ofString())
        assertEquals(200,r.statusCode());val exposed=r.headers().firstValue("Access-Control-Expose-Headers").orElse("").lowercase()
        assertTrue(exposed.contains("x-request-id"));assertTrue(exposed.contains("retry-after"))
        assertEquals("nosniff",r.headers().firstValue("X-Content-Type-Options").orElse(""))
        assertEquals("DENY",r.headers().firstValue("X-Frame-Options").orElse(""))
        assertEquals("no-referrer",r.headers().firstValue("Referrer-Policy").orElse(""))
        assertTrue(r.headers().firstValue("Cache-Control").orElse("").contains("no-store"))
    }

    @Test fun `AC-02 documented protected API surface rejects anonymous access before payload validation`() {
        val publicAuth=setOf("register","login","refresh","verify-email","resend-verification","forgot-password","reset-password").map { "/api/v1/auth/$it" }.toSet()
        val spec=mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("docs/api/openapi.yaml")))
        var checked=0
        for((path,methods) in spec["paths"].properties()) {
            if(path.startsWith("/actuator/") || path in publicAuth || path=="/api/v1/payments/webhooks/payos")continue
            val actual=path.replace(Regex("\\{[^}]+}"),UUID.randomUUID().toString())
            for((method,_) in methods.properties()) {
                if(method !in listOf("get","post","put","patch","delete"))continue
                val r=call(actual,method.uppercase(),if(method=="get") null else emptyMap<String,String>())
                assertEquals(401,r.statusCode(),"$method $path ${r.body()}");checked++
            }
        }
        assertEquals(150,checked)
    }
}
