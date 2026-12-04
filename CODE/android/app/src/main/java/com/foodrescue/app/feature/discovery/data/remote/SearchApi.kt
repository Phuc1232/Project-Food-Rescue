package com.foodrescue.app.feature.discovery.data.remote

import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.PageDto
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/** Search endpoints accept 1..50 items per page (SearchParams.page). */
internal const val SEARCH_PAGE_SIZE = 50

/** T5.1 search + public store pages + reference data (all require a signed-in account). */
internal interface SearchApi {
    @GET("api/v1/surprise-boxes") suspend fun offers(
        @Query("q") q: String? = null, @Query("minPrice") minPrice: Int? = null, @Query("maxPrice") maxPrice: Int? = null,
        @Query("lat") lat: Double? = null, @Query("lng") lng: Double? = null, @Query("radiusKm") radiusKm: Double? = null,
        @Query("categoryCode") categoryCode: String? = null, @Query("sort") sort: String? = null,
        @Query("page") page: Int = 0, @Query("size") size: Int = SEARCH_PAGE_SIZE,
        @Query("districtCode") districtCode: String? = null,
    ): PageDto<OfferSummaryDto>
    @GET("api/v1/surprise-boxes/{batchId}") suspend fun offer(@Path("batchId") batchId: String): OfferDetailDto
    @GET("api/v1/store-search") suspend fun stores(
        @Query("q") q: String? = null, @Query("lat") lat: Double? = null, @Query("lng") lng: Double? = null,
        @Query("radiusKm") radiusKm: Double? = null, @Query("page") page: Int = 0, @Query("size") size: Int = SEARCH_PAGE_SIZE,
        @Query("districtCode") districtCode: String? = null,
    ): PageDto<StoreCardDto>
    @GET("api/v1/store-map") suspend fun map(@Query("minLat") minLat: Double, @Query("maxLat") maxLat: Double, @Query("minLng") minLng: Double, @Query("maxLng") maxLng: Double,
        @Query("districtCode") districtCode: String? = null): List<StorePinDto>
    @GET("api/v1/stores/{storeId}") suspend fun store(@Path("storeId") storeId: String): StorePublicDto
    @GET("api/v1/food-categories") suspend fun categories(): List<FoodCategoryDto>
    @GET("api/v1/financial-policies/current") suspend fun currentPolicy(): FinancialPolicyDto
}

@Serializable internal data class OfferSummaryDto(
    val batchId: String, val storeId: String, val storeName: String, val boxName: String,
    val categoryCode: String, val categoryName: String,
    @Serializable(with = MoneySerializer::class) val sellingPrice: Long,
    @Serializable(with = MoneySerializer::class) val minimumValue: Long,
    val available: Long, val orderDeadline: String, val pickupStartsAt: String, val pickupEndsAt: String,
    val distanceKm: Double? = null, val hasCover: Boolean = false, val districtCode: String? = null,
)
@Serializable internal data class OfferDetailDto(
    val batchId: String, val status: String = "", val orderable: Boolean = false, val unavailableReason: String? = null,
    val boxName: String, val description: String = "", val categoryCode: String, val categoryName: String = "",
    @Serializable(with = MoneySerializer::class) val sellingPrice: Long,
    @Serializable(with = MoneySerializer::class) val minimumValue: Long,
    val available: Long, val orderDeadline: String, val pickupStartsAt: String, val pickupEndsAt: String,
    val safetyWarnings: List<String> = emptyList(), val storeId: String, val storeName: String, val address: String,
    val latitude: Double, val longitude: Double, val directionsUrl: String = "", val hasCover: Boolean = false,
)
@Serializable internal data class StoreCardDto(
    val id: String, val name: String, val address: String, val latitude: Double, val longitude: Double,
    val distanceKm: Double? = null, val openOffers: Int = 0, val directionsUrl: String = "", val districtCode: String? = null, val avatarFileId: String? = null,
)
@Serializable internal data class OpeningHourDto(val dayOfWeek: Int = 1, val shiftNumber: Int = 1, val opensAt: String = "", val closesAt: String = "", val closesNextDay: Boolean = false)
@Serializable internal data class StorePublicDto(
    val id: String, val name: String, val description: String? = null, val address: String,
    val latitude: Double, val longitude: Double, val timezone: String = "Asia/Ho_Chi_Minh",
    val openingHours: List<OpeningHourDto> = emptyList(), val avatarFileId: String? = null,
)
@Serializable internal data class FoodCategoryDto(val code: String, val name: String)
@Serializable internal data class FinancialPolicyDto(
    val id: String = "", val version: Long, val effectiveFrom: String = "",
    val commissionRate: Double = 0.0, val noShowRetentionRate: Double = 0.0, val disputeWindowHours: Int = 48,
    val cancellationTerms: String = "", val refundTerms: String = "",
)

@Serializable internal data class StorePinDto(val id: String, val name: String, val latitude: Double, val longitude: Double, val hasOpenOffers: Boolean, val districtCode: String? = null, val avatarFileId: String? = null)
