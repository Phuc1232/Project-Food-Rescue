package com.foodrescue.app.feature.store

import com.foodrescue.app.core.common.AddressMatch
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.store.data.remote.*
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.matchesHouse
import com.foodrescue.app.feature.store.presentation.findStoreAddresses
import com.foodrescue.geography.HcmWards
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PartnerRegistrationTest {
    private val point = GeoPoint(10.774123456789, 106.696123456789)
    private val profile = OwnerStoreProfile(name = "Tiệm A", address = "12 Lê Lợi", area = "Phường Bến Thành",
        district = "Quận 1", location = point, phone = "0901234567")
    private val documents = linkedMapOf("BUSINESS_REGISTRATION" to "content://first", "FOOD_SAFETY" to "content://second")

    @Test fun filteredWardsAndHousePrecision() {
        assertEquals(168, HcmWards.entries.map { it.code }.distinct().size)
        assertNotNull(HcmWards.find(profile.area, profile.district))
        assertNull(HcmWards.find(profile.area, "Quận 3"))
        val exact = AddressMatch(point, profile.fullAddress, "12", "Lê Lợi")
        assertTrue(matchesHouse(profile.address, profile.area, exact))
        assertFalse(matchesHouse(profile.address, profile.area, exact.copy(houseNumber = null)))
        assertFalse(matchesHouse(profile.address, "Phường Bàn Cờ", exact))
    }

    @Test fun missingStreetFallsBackToWardAndKeepsApproximateResult() = runBlocking {
        val queries = mutableListOf<String>()
        val center = AddressMatch(point, profile.area, null, null)
        val source = object : com.foodrescue.app.core.common.LocationSource {
            override fun isEnabled() = false
            override suspend fun currentPoint(): GeoPoint? = null
            override suspend fun findAddress(query: String): List<AddressMatch> {
                queries += query
                return if (query.startsWith(profile.area)) listOf(center) else emptyList()
            }
        }
        val result = findStoreAddresses(source, profile.address, profile.area, profile.district)
        assertTrue(queries.first().startsWith("12 Lê Lợi, Phường Bến Thành, Quận 1,"))
        assertTrue(queries.last().startsWith("Phường Bến Thành,"))
        assertTrue(result.areaOnly)
        assertEquals(listOf(center), result.matches)
        assertFalse(matchesHouse(profile.address, profile.area, result.matches.single()))
    }

    @Test fun legacyStreetSurvivesAndDistrictBreaksTiesBetweenSameStreetNames() = runBlocking {
        val other = AddressMatch(GeoPoint(10.8, 106.7), "12 Lê Lợi, P. Bến Thành, Quận 10", "12", "Lê Lợi")
        val legacy = AddressMatch(point, "12 Lê Lợi, P. 01, Q. 1", "12", "Đường Lê Lợi")
        val exact = legacy.copy(label = "12 Lê Lợi, P. Bến Thành, Q. 1")
        var current = false
        val source = object : com.foodrescue.app.core.common.LocationSource {
            override fun isEnabled() = false
            override suspend fun currentPoint(): GeoPoint? = null
            override suspend fun findAddress(query: String) = when {
                query.startsWith("12 Lê Lợi, Quận 1") -> listOf(if (current) exact else legacy)
                query.startsWith("12 Lê Lợi") -> listOf(other)
                else -> error("Ward centre must not replace a street result")
            }
        }
        suspend fun search() = findStoreAddresses(source, profile.address, profile.area, profile.district)
        assertEquals(legacy, search().matches.first())
        assertFalse(matchesHouse(profile.address, profile.area, legacy, profile.district))
        current = true
        assertEquals(exact, search().matches.first())
        assertFalse(matchesHouse(profile.address, profile.area, other, profile.district))
    }

    @Test fun retryKeepsBothIdsAcrossRepositoryRecreationAndSendsSevenDecimals() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val api = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents()).create<OwnerApi>()
            var uploads = 0
            val uploader = object : FileUploading {
                override suspend fun upload(uri: String, fallbackName: String) = StoredFileDto("file-${++uploads}")
            }
            val drafts = object : OwnerStoreRepository {
                override suspend fun load() = OwnerStore()
                override suspend fun saveDraft(profile: OwnerStoreProfile) = OwnerStore(profile)
                override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = error("unexpected")
                override suspend fun updateProfile(profile: OwnerStoreProfile) = error("unexpected")
                override suspend fun updatePayout(payout: StorePayoutAccount) = error("unexpected")
            }
            var saved = emptyMap<String, SelectedDocument>()
            fun repository() = RemoteOwnerStoreRepository(api, OwnerContext(api) { null }, uploader, drafts,
                ApplicationDocumentDraft(saved) { saved = it })
            val pendingPin = profile.copy(location = null)
            assertEquals(pendingPin, repository().saveDraft(pendingPin).profile)
            assertEquals(0, server.requestCount)
            server.enqueue(MockResponse.Builder().code(200).body("""{"status":"MISMATCH","actualWard":"Phường Sài Gòn"}""").build())
            assertEquals("Phường Sài Gòn", repository().checkPin("26743", point).actualWard)
            val preview = server.takeRequest()
            assertEquals("/api/v1/partner-applications/check-location", preview.url.encodedPath)
            val pin = Json.parseToJsonElement(preview.body!!.utf8()).jsonObject
            fun reject() = server.enqueue(MockResponse.Builder().code(400)
                .body("""{"code":"VALIDATION_FAILED","fieldErrors":[{"field":"contactPhone","message":"Invalid value"}]}""").build())
            suspend fun rejected(repo: RemoteOwnerStoreRepository) {
                reject()
                val failure = runCatching { repo.submit(profile, documents) }.exceptionOrNull() as ApiException
                assertEquals("contactPhone", (failure.error as ApiError.Validation).fields.single().field)
            }
            rejected(repository())
            val first = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertEquals("10.7741235", first["latitude"].toString())
            assertEquals("106.6961235", first["longitude"].toString())
            assertEquals("26743", first["wardCode"]!!.jsonPrimitive.content)
            for (key in listOf("latitude", "longitude", "wardCode")) assertEquals(pin[key], first[key])
            assertEquals(2, uploads)
            rejected(repository())
            val next = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertEquals(first["documents"], next["documents"])
            assertEquals(2, uploads)
            val repo = repository()
            repo.documentDraft.select("FOOD_SAFETY", "content://new")
            val success = """{"store":{"id":"s","name":"Tiệm A","status":"PENDING_APPROVAL"},"current":{"id":"a","status":"SUBMITTED","submittedAt":"2026-11-30T00:00:00Z","submission":{"storeName":"Tiệm A","address":"12 Lê Lợi, Phường Bến Thành, Quận 1, TP. Hồ Chí Minh","latitude":10.77,"longitude":106.69}}}"""
            server.enqueue(MockResponse.Builder().code(201).body(success).build())
            assertEquals(StoreReviewStatus.PENDING, repo.submit(profile, documents + ("FOOD_SAFETY" to "content://new")).status)
            assertEquals(3, uploads)
            assertTrue(saved.isEmpty())
        }
    }
}
