package com.foodrescue.app.feature.discovery.data.remote

import com.foodrescue.app.core.common.StoreDistricts
import com.foodrescue.app.core.common.PickupLocation
import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.parseInstantMillis
import com.foodrescue.app.core.network.stableIntId
import com.foodrescue.app.feature.discovery.domain.CatalogRepository
import com.foodrescue.app.feature.finance.domain.FinancialTerms
import com.foodrescue.app.feature.finance.domain.FinancialTermsSource
import com.foodrescue.app.feature.store.domain.PublicStore
import com.foodrescue.app.feature.store.domain.PublicStoreRepository
import com.foodrescue.app.feature.surprisebox.domain.BoxCategory
import com.foodrescue.app.feature.surprisebox.domain.CatalogBox
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Server catalogue (GET /surprise-boxes + /store-search + /financial-policies/current) adapted to the existing
 * CatalogBox/PublicStore models. One instance per process so discovery and booking share the same snapshot.
 */
internal class RemoteCatalogRepository(
    private val api: SearchApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val minIntervalMillis: Long = 20_000,
) : CatalogRepository, PublicStoreRepository, FinancialTermsSource {
    @Volatile private var boxes: List<CatalogBox> = emptyList()
    @Volatile private var stores: List<PublicStore> = emptyList()
    @Volatile private var terms: FinancialTerms = FinancialTerms()
    @Volatile private var loadedAt = 0L
    private val batchIds = mutableMapOf<Int, String>()
    private val storeIds = mutableMapOf<Int, String>()
    /** Details survive the next list refresh: summaries carry neither description nor safety warnings nor hours. */
    private val offerDetails = java.util.concurrent.ConcurrentHashMap<String, OfferDetailDto>()
    private val storeDetails = java.util.concurrent.ConcurrentHashMap<String, StorePublicDto>()
    private val lock = Mutex()
    @Volatile private var criteria = com.foodrescue.app.feature.discovery.domain.CatalogSearch()
    override suspend fun search(criteria: com.foodrescue.app.feature.discovery.domain.CatalogSearch) {
        this.criteria = criteria
        refresh(force = true)
    }
    override suspend fun mapStores(bounds: com.foodrescue.app.feature.discovery.domain.StoreMapBounds): List<PublicStore> =
        apiCall { api.map(bounds.minLat, bounds.maxLat, bounds.minLng, bounds.maxLng, bounds.districtCode) }.map { pin ->
            StoreCardDto(pin.id, pin.name, "", pin.latitude, pin.longitude, openOffers = if (pin.hasOpenOffers) 1 else 0, districtCode = pin.districtCode, avatarFileId = pin.avatarFileId).toPublicStore()
        }


    override val supportsServerSearch: Boolean get() = true
    override val supportsRemoteMap: Boolean get() = true
    override val defaultDistrict: String get() = CITY
    override fun getBoxes(): List<CatalogBox> = boxes
    override suspend fun getStores(): List<PublicStore> { refresh(); return stores }
    override fun at(time: Long): FinancialTerms = terms

    /** Server UUIDs behind the Int ids used by the screens. */
    fun batchIdOf(boxId: Int): String? = synchronized(batchIds) { batchIds[boxId] }
    fun storeIdOf(storeId: Int): String? = synchronized(storeIds) { storeIds[storeId] }

    override suspend fun refresh(force: Boolean) = lock.withLock {
        if (!force && loadedAt != 0L && clock() - loadedAt < minIntervalMillis) return@withLock
        coroutineScope {
            val search = criteria
            val point = search.point
            val codes = when (search.filters.category) {
                BoxCategory.BAKERY -> listOf("BAKERY", "DESSERT")
                BoxCategory.MEALS -> listOf("COOKED_MEAL", "NOODLE_SOUP", "RICE_DISH")
                BoxCategory.PRODUCE -> listOf("FRESH_PRODUCE")
                BoxCategory.DRINKS -> listOf("BEVERAGE", "DAIRY")
                BoxCategory.MIXED -> listOf("MIXED")
                null -> listOf(null)
            }
            val offers = async { codes.flatMap { code -> allPages { page -> apiCall { api.offers(page = page, districtCode = search.districtCode,
                q = search.query.ifBlank { null }, lat = point?.latitude, lng = point?.longitude, radiusKm = point?.let { search.radiusKm },
                categoryCode = code, minPrice = search.filters.price?.min, maxPrice = search.filters.price?.max,
                sort = if (search.filters.sort == com.foodrescue.app.feature.discovery.domain.CatalogSort.PRICE) "price" else if (point != null) "distance" else "pickupStartsAt") } } }.distinctBy { it.batchId } }
            val cards = async { allPages { page -> apiCall { api.stores(page = page, districtCode = search.districtCode, q = search.query.ifBlank { null }, lat = point?.latitude, lng = point?.longitude, radiusKm = point?.let { search.radiusKm }) } } }
            val policy = async { runCatching { apiCall { api.currentPolicy() } }.getOrNull() }
            val storeCards = cards.await().associateBy { it.id }
            val offerDtos = offers.await()
            val locations = storeCards.toMutableMap()
            for (id in offerDtos.map { it.storeId }.distinct().filterNot { it in locations }) {
                val detail = storeDetails[id] ?: apiCall { api.store(id) }.also { storeDetails[id] = it }
                locations[id] = StoreCardDto(detail.id, detail.name, detail.address, detail.latitude, detail.longitude, avatarFileId = detail.avatarFileId)
            }
            boxes = offerDtos.map { it.toCatalogBox(locations[it.storeId]) }
            stores = storeCards.values.map { it.toPublicStore() }
            policy.await()?.let { terms = it.toTerms() }
        }
        loadedAt = clock()
    }

    override suspend fun detail(boxId: Int): CatalogBox? {
        val batchId = batchIdOf(boxId) ?: return boxes.firstOrNull { it.id == boxId }
        offerDetails[batchId] = apiCall { api.offer(batchId) }
        boxes = boxes.map { if (it.id == boxId) it.withDetail() else it }
        return boxes.firstOrNull { it.id == boxId }
    }

    override suspend fun store(id: Int): PublicStore? {
        if (stores.isEmpty()) refresh()
        val storeId = storeIdOf(id) ?: return stores.firstOrNull { it.id == id }
        storeDetails[storeId] = apiCall { api.store(storeId) }
        val d = checkNotNull(storeDetails[storeId])
        val result = (stores.firstOrNull { it.id == id } ?: StoreCardDto(d.id, d.name, d.address, d.latitude, d.longitude, avatarFileId = d.avatarFileId).toPublicStore()).withDetail(storeId).copy(avatarPath = d.avatarFileId?.let { "api/v1/stores/$storeId/avatar/$it" })
        stores = stores.filterNot { it.id == id } + result
        return result
    }

    private fun CatalogBox.withDetail(): CatalogBox {
        val d = batchId?.let(offerDetails::get) ?: return this
        return copy(description = d.description.trim().ifBlank { d.categoryName.ifBlank { description } },
            allergens = d.safetyWarnings.map(String::trim).filter(String::isNotBlank).joinToString("\n")
                .ifBlank { NO_SAFETY_WARNINGS },
            remaining = d.available.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            location = PickupLocation(d.latitude, d.longitude, d.address.ifBlank { d.storeName }))
    }

    private fun PublicStore.withDetail(storeId: String): PublicStore {
        val d = storeDetails[storeId] ?: return this
        val (opens, closes) = todayHours(d.openingHours, d.timezone)
        return copy(name = d.name, description = d.description.orEmpty().trim(), opensAt = opens, closesAt = closes,
            area = area.ifBlank { StoreDistricts.fromAddress(d.address).orEmpty() }, location = PickupLocation(d.latitude, d.longitude, d.address.ifBlank { d.name }))
    }

    private suspend fun <T> allPages(load: suspend (Int) -> com.foodrescue.app.core.network.PageDto<T>): List<T> {
        val items = mutableListOf<T>()
        var page = 0
        do { val next = load(page); items += next.content; page++ } while (!next.isLast && next.content.isNotEmpty())
        return items
    }

    private fun OfferSummaryDto.toCatalogBox(store: StoreCardDto?): CatalogBox {
        val id = stableIntId(batchId).also { synchronized(batchIds) { batchIds[it] = batchId } }
        val storeKey = stableIntId(storeId).also { synchronized(storeIds) { storeIds[it] = storeId } }
        val start = parseInstantMillis(pickupStartsAt); val end = parseInstantMillis(pickupEndsAt)
        return CatalogBox(
            id = id, store = storeName, category = categoryOf(categoryCode), name = boxName,
            price = sellingPrice.toIntExact(), minimumValue = minimumValue.toIntExact(),
            remaining = available.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            pickup = hours(start) + "–" + hours(end), description = categoryName,
            allergens = "", district = StoreDistricts.label(districtCode ?: store?.districtCode)
                ?: store?.address?.let(StoreDistricts::fromAddress).orEmpty(),
            distanceMeters = distanceKm?.let { (it * 1000).roundToInt() } ?: -1,
            pickupStartHour = hourOf(start), initials = initials(storeName),
            location = store?.let { PickupLocation(it.latitude, it.longitude, it.address.ifBlank { it.name }) },
            storeId = storeKey, pickupEndHour = hourOf(end), batchId = batchId,
            salesStartMillis = 0, salesEndMillis = parseInstantMillis(orderDeadline),
            pickupStartMillis = start, pickupEndMillis = end,
            storeAvatarPath = store?.avatarFileId?.let { "api/v1/stores/$storeId/avatar/$it" },
            coverPath = if (hasCover) "api/v1/surprise-boxes/$batchId/cover" else null,
        ).withDetail()
    }

    private fun StoreCardDto.toPublicStore(): PublicStore {
        val key = stableIntId(id).also { synchronized(storeIds) { storeIds[it] = id } }
        return PublicStore(key, name, if (openOffers > 0) "$openOffers hộp đang bán" else "Chưa có hộp mở bán",
            "", "", StoreDistricts.label(districtCode) ?: StoreDistricts.fromAddress(address).orEmpty(), "", "", PickupLocation(latitude, longitude, address.ifBlank { name }),
            avatarPath = avatarFileId?.let { "api/v1/stores/$id/avatar/$it" }).withDetail(id)
    }

    companion object {
        const val CITY = "TP. Hồ Chí Minh"
        const val NO_SAFETY_WARNINGS = "Cửa hàng chưa khai báo cảnh báo dị ứng. Vui lòng hỏi nhân viên khi nhận hộp."

        /** Today's opening span in the store's zone: first shift opens → last shift closes ("" when closed today). */
        fun todayHours(hours: List<OpeningHourDto>, timezone: String, now: Instant = Instant.now()): Pair<String, String> {
            val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("Asia/Ho_Chi_Minh"))
            val today = hours.filter { it.dayOfWeek == now.atZone(zone).dayOfWeek.value }.sortedBy { it.shiftNumber }
            if (today.isEmpty()) return "" to ""
            return today.first().opensAt.take(5) to today.last().closesAt.take(5)
        }
        private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        fun categoryOf(code: String): BoxCategory = when (code) {
            "BAKERY", "DESSERT" -> BoxCategory.BAKERY
            "COOKED_MEAL", "NOODLE_SOUP", "RICE_DISH" -> BoxCategory.MEALS
            "FRESH_PRODUCE" -> BoxCategory.PRODUCE
            "BEVERAGE", "DAIRY" -> BoxCategory.DRINKS
            else -> BoxCategory.MIXED
        }
        fun hourOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).hour
        fun hours(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).let { "%02d:%02d".format(it.hour, it.minute) }
        fun initials(name: String) = name.split(' ').filter(String::isNotBlank).take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "FR" }
        private fun Long.toIntExact(): Int = Math.toIntExact(this)
        /** Server rates are fractions (0.10 = 10%); the app keeps basis points. */
        fun FinancialPolicyDto.toTerms() = FinancialTerms(version = version,
            commissionBps = (commissionRate * 10_000).roundToInt().coerceIn(0, 10_000),
            noShowRefundBps = (10_000 - (noShowRetentionRate * 10_000).roundToInt()).coerceIn(0, 10_000),
                cancellationTerms = cancellationTerms, refundTerms = refundTerms, serverManaged = true)
    }
}
