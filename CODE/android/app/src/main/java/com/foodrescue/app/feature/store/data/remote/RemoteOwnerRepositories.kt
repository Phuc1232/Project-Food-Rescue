package com.foodrescue.app.feature.store.data.remote

import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.geography.HcmWards
import com.foodrescue.geography.WardPinResult
import com.foodrescue.geography.WardPinStatus
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.discovery.data.remote.OpeningHourDto
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.menu.domain.*
import com.foodrescue.app.feature.order.data.remote.OrderSummaryDto
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toMenuItem
import com.foodrescue.app.feature.staff.data.remote.storeBatches
import com.foodrescue.app.feature.staff.domain.*
import com.foodrescue.app.feature.store.data.LocalPayoutBanks
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import kotlin.math.roundToInt

/** The owner's store: from /accounts/me when ACTIVE, otherwise the store created by the partner application. */
internal class OwnerContext(private val api: OwnerApi, private val session: () -> AccountSession?) {
    suspend fun storeId(): String? = session()?.ownedStore?.storeId
        ?: optional { api.myApplication() }?.store?.id
    suspend fun requireStore(): String = storeId() ?: throw ApiException(ApiError.NotFound("NO_STORE", "Chưa có cửa hàng", null))
}

internal suspend fun <T> optional(block: suspend () -> T): T? = try { apiCall { block() } }
    catch (failure: ApiException) { if (failure.error is ApiError.NotFound) null else throw failure }

internal object OwnerMapping {
    fun boxCategory(code: String) = when (code) {
        "BAKERY", "DESSERT" -> BoxCategory.BAKERY
        "COOKED_MEAL", "NOODLE_SOUP", "RICE_DISH" -> BoxCategory.MEALS
        "FRESH_PRODUCE" -> BoxCategory.PRODUCE
        "BEVERAGE", "DAIRY" -> BoxCategory.DRINKS
        else -> BoxCategory.MIXED
    }
    fun boxCategoryCode(category: BoxCategory) = when (category) {
        BoxCategory.BAKERY -> "BAKERY"; BoxCategory.MEALS -> "COOKED_MEAL"; BoxCategory.PRODUCE -> "FRESH_PRODUCE"
        BoxCategory.DRINKS -> "BEVERAGE"; BoxCategory.MIXED -> "MIXED"
    }
    fun menuCategoryCode(category: MenuCategory) = when (category) {
        MenuCategory.BAKERY -> "BAKERY"; MenuCategory.MEAL -> "COOKED_MEAL"; MenuCategory.DRINK -> "BEVERAGE"
        MenuCategory.SNACK -> "DESSERT"; MenuCategory.GROCERY -> "FRESH_PRODUCE"; MenuCategory.OTHER -> "MIXED"
    }
    fun hours(opensAt: String, closesAt: String) = (1..7).map { OpeningHourWriteDto(it, opensAt.trim(), closesAt.trim()) }
    fun firstHours(list: List<OpeningHourDto>) = list.firstOrNull()?.let { it.opensAt to it.closesAt }
    fun amount(text: String): Long? = text.filter(Char::isDigit).takeIf { it.isNotBlank() && it.length <= 12 }?.toLong()

    fun permissionCodes(permissions: Set<EmployeePermission>): List<String> = buildList {
        if (EmployeePermission.PREPARE_BOXES in permissions) { add("BOX_PACK"); add("MENU_VIEW") }
        if (EmployeePermission.HAND_OVER in permissions) add("PICKUP_HANDLE")
        if (EmployeePermission.VIEW_ORDERS in permissions) add("ORDER_VIEW")
        if (EmployeePermission.OPERATE_SALES in permissions) { add("BOX_MANAGE"); add("NO_SHOW_CONFIRM") }
    }.distinct()

    /** Field errors of a 400 → names of the offending request fields. */
    fun fieldsOf(failure: ApiException): Set<String> = (failure.error as? ApiError.Validation)?.fields?.map { it.field.substringBefore('[').substringBefore('.') }?.toSet().orEmpty()
}

/** T3.2/T3.3/T8.4: partner application (+documents), profile/change requests and payout account. */
internal class RemoteOwnerStoreRepository(
    private val api: OwnerApi, private val context: OwnerContext, private val uploader: FileUploading,
    /** Keeps fields the server does not store (category, contact name, area, e-mail) and unsent drafts on the device. */
    private val drafts: OwnerStoreDrafts,
    override val documentDraft: ApplicationDocumentDraft = ApplicationDocumentDraft(),
) : OwnerStoreRepository {
    override suspend fun load(): OwnerStore = coroutineScope {
        val local = drafts.load()
        val application = optional { api.myApplication() } ?: return@coroutineScope local.copy(status = StoreReviewStatus.DRAFT)
        if (application.current.status in setOf("SUBMITTED", "APPROVED") && documentDraft.entries.isNotEmpty()) documentDraft.clear()
        fromApplication(local, application)
    }

    private suspend fun fromApplication(local: OwnerStore, application: MyApplicationDto): OwnerStore {
        val sub = application.current.submission
        val status = when (application.current.status) {
            "APPROVED" -> StoreReviewStatus.APPROVED
            "SUBMITTED" -> StoreReviewStatus.PENDING
            else -> StoreReviewStatus.CHANGES_REQUIRED
        }
        val active = application.store.status in setOf("ACTIVE", "SUSPENDED")
        val profile = if (active) optional { api.profile(application.store.id) } else null
        val payout = if (active) optional { api.payoutAccounts(application.store.id) }?.activeAccount else null
        val changes = if (active) apiCall { api.changeRequests(application.store.id) } else emptyList()
        val name = profile?.name ?: sub.storeName
        val address = profile?.address ?: sub.address
        val (opens, closes) = OwnerMapping.firstHours(profile?.openingHours ?: sub.openingHours) ?: (local.profile.opensAt to local.profile.closesAt)
        val fields = StoreAddressFields.from(address)
        val merged = local.profile.copy(name = name, phone = sub.contactPhone.ifBlank { local.profile.phone },
            address = fields.street, area = fields.ward, district = fields.district,
            description = profile?.description ?: sub.businessDescription.orEmpty(), opensAt = opens, closesAt = closes,
            location = GeoPoint(profile?.latitude ?: sub.latitude, profile?.longitude ?: sub.longitude, 0f),
            contactName = local.profile.contactName.ifBlank { name })
        return OwnerStore(merged, status, parseInstantMillisOrNull(application.current.submittedAt),
            application.current.reviewReason.orEmpty(),
            payout?.let { StorePayoutAccount(it.bankCode, it.accountHolderName, it.accountNumberMasked) },
            profile?.version ?: application.current.revision.toLong(),
            profileChanges = changes.map { change ->
                fun StoreChangeValuesDto.values() = StoreChangeValues(this.name, this.address, this.latitude, this.longitude)
                StoreProfileChange(change.id, StoreChangeStatus.entries.find { it.name == change.status } ?: StoreChangeStatus.UNKNOWN,
                    change.current.values(), change.proposed.values(), parseInstantMillis(change.requestedAt),
                    parseInstantMillisOrNull(change.resolvedAt), change.resolutionReason)
            }, applicationStatus = application.current.status, serverId = application.store.id,
            avatarFileId = profile?.avatarFileId, avatarSupported = profile?.avatarSupported == true)
    }

    override suspend fun saveDraft(profile: OwnerStoreProfile): OwnerStore = drafts.saveDraft(profile)

    override suspend fun checkPin(wardCode: String, point: GeoPoint): WardPinResult {
        val pin = WardPinDto(wardCode, coordinate(point.latitude), coordinate(point.longitude))
        val response = apiCall { api.checkPin(pin) }
        val status = WardPinStatus.entries.find { it.name == response.status } ?: WardPinStatus.UNKNOWN
        return WardPinResult(status, response.actualWard)
    }

    override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>): OwnerStore {
        val location = checkNotNull(profile.location) { "Location required" }
        val ward = requireNotNull(HcmWards.find(profile.area, profile.district)) { "Ward required" }
        val local = drafts.saveDraft(profile)
        val files = documents.map { (type, uri) ->
            val cached = documentDraft.entries[type]?.takeIf { it.uri == uri }?.fileId
            val id = cached ?: try {
                uploader.upload(uri, type.lowercase()).id.also { documentDraft.uploaded(type, uri, it) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (error: Exception) { throw ApplicationUploadFailure(type, error) }
            DocumentRefDto(type, id)
        }
        val request = PartnerApplicationDto(profile.name.trim(), profile.fullAddress,
            coordinate(location.latitude), coordinate(location.longitude), contactPhone = profile.phone.trim(),
            businessDescription = profile.description.trim().ifBlank { null },
            openingHours = OwnerMapping.hours(profile.opensAt, profile.closesAt), documents = files, wardCode = ward.code)
        val application = try {
            apiCall { api.apply(request) }
        } catch (failure: ApiException) {
            val fields = (failure.error as? ApiError.Validation)?.fields.orEmpty()
            for (field in fields) {
                val index = Regex("""documents\[(\d+)]\.fileId""").matchEntire(field.field)
                    ?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val type = files.getOrNull(index)?.type ?: continue
                documentDraft.select(type, documents.getValue(type))
            }
            throw failure
        }
        documentDraft.clear()
        return fromApplication(local, application)
    }

    private fun coordinate(value: Double) = BigDecimal.valueOf(value).setScale(7, RoundingMode.HALF_UP).toDouble()

    override suspend fun updateProfile(profile: OwnerStoreProfile): OwnerStore {
        val store = context.requireStore()
        val current = apiCall { api.profile(store) }
        val location = profile.location
        val changes = ChangeRequestDto(
            name = profile.name.trim().takeIf { it != current.name },
            address = profile.fullAddress.takeIf { StoreAddressFields.from(it) != StoreAddressFields.from(current.address) },
            latitude = location?.latitude?.takeIf { it != current.latitude }, longitude = location?.longitude?.takeIf { it != current.longitude },
            note = "Cập nhật từ ứng dụng")
        // Name, address and map position need admin approval (T3.3): sent as one change request.
        if (changes.name != null || changes.address != null || changes.latitude != null || changes.longitude != null) {
            if (apiCall { api.changeRequests(store) }.any { it.status == "PENDING" }) throw PendingStoreProfileChange()
            apiCallNoContent { api.changeRequest(store, if (changes.latitude != null || changes.longitude != null)
                changes.copy(latitude = location?.latitude, longitude = location?.longitude) else changes) }
        }
        apiCall { api.updateProfile(store, StoreProfileUpdateDto(current.version, profile.description.trim().ifBlank { null },
            OwnerMapping.hours(profile.opensAt, profile.closesAt))) }
        drafts.saveDraft(profile)
        return load()
    }

    override suspend fun updatePayout(payout: StorePayoutAccount): OwnerStore {
        val p = payout.normalized()
        val bank = requireNotNull(LocalPayoutBanks.all.findBank(p.bank))
        apiCall { api.putPayout(context.requireStore(), PayoutUpsertDto(bank.code, p.number, p.holder)) }
        return load()
    }

    override suspend fun cancelProfileChange(id: String): OwnerStore {
        apiCall { api.cancelChangeRequest(context.requireStore(), id) }
        return load()
    }
}

/** T4.1 menu + price documents. Server items have no photo/unit; versions are kept for optimistic locking. */
internal class RemoteMenuRepository(private val api: OwnerApi, private val ops: StoreOpsApi, private val context: OwnerContext,
    private val uploader: FileUploading, private val clock: () -> Long = System::currentTimeMillis) : MenuRepository {
    override val supportsItemMediaAndUnit: Boolean get() = false
    private val versions = mutableMapOf<String, Long>()
    private val warnings = mutableMapOf<String, String>()

    override suspend fun load(): StoreMenu = coroutineScope {
        val store = context.requireStore()
        val items = async { apiCall { ops.menu(store) } }
        val docs = async { apiCall { api.priceDocuments(store) } }
        val list = items.await()
        synchronized(versions) { list.forEach { versions[it.id] = it.version; warnings[it.id] = it.safetyWarnings } }
        StoreMenu(list.map { it.toMenuItem() }, docs.await().filter { it.replacedById == null }.map {
            MenuAsset(it.id, it.originalName.ifBlank { it.description.ifBlank { "Tài liệu giá" } },
                if (it.originalName.endsWith(".pdf", true)) "application/pdf" else "image/jpeg", 0, if (it.originalName.endsWith(".pdf", true)) "" else "server:${it.fileId}", "server:${it.fileId}")
        })
    }

    override suspend fun save(draft: MenuDraft): StoreMenu {
        val store = context.requireStore()
        val price = OwnerMapping.amount(draft.price) ?: throw MenuValidationException(setOf(MenuField.PRICE))
        val id = draft.id
        val body = MenuItemWriteDto(id?.let { versions[it] }, draft.name.trim(), OwnerMapping.menuCategoryCode(draft.category), price,
            draft.description.trim().ifBlank { draft.name.trim() }, id?.let { warnings[it] }?.ifBlank { null } ?: "Không có cảnh báo đặc biệt")
        try {
            if (id == null) apiCall { api.createItem(store, body.copy(version = null)) }
            else apiCall { api.updateItem(store, id, body.copy(priceChangeReason = "Cập nhật giá niêm yết từ ứng dụng")) }
        } catch (failure: ApiException) {
            val fields = OwnerMapping.fieldsOf(failure)
            throw when {
                failure.error is ApiError.Conflict && failure.error.code.contains("DUPLICATE") -> MenuValidationException(setOf(MenuField.DUPLICATE))
                fields.isNotEmpty() -> MenuValidationException(buildSet {
                    if ("name" in fields) add(MenuField.NAME); if ("listedPrice" in fields) add(MenuField.PRICE)
                    if ("ingredients" in fields || "safetyWarnings" in fields) add(MenuField.DESCRIPTION)
                }.ifEmpty { setOf(MenuField.NAME) })
                else -> failure
            }
        }
        return load()
    }

    override suspend fun setStatus(id: String, status: MenuStatus): StoreMenu {
        apiCall { api.itemStatus(context.requireStore(), id, StatusDto(versions[id] ?: 0,
            if (status == MenuStatus.ACTIVE) "ACTIVE" else "DISCONTINUED", "Cập nhật trạng thái từ ứng dụng")) }
        return load()
    }

    override suspend fun replaceDocument(id: String, asset: MenuAsset): StoreMenu {
        val file = uploader.upload(asset.sourceUri, asset.name)
        apiCall { api.addPriceDocument(context.requireStore(), PriceDocumentWriteDto(file.id, asset.name.take(255),
            java.time.Instant.ofEpochMilli(clock()).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().toString(), id)) }
        return load()
    }
    override suspend fun addDocument(asset: MenuAsset): StoreMenu {
        val file = uploader.upload(asset.sourceUri, asset.name)
        apiCall { api.addPriceDocument(context.requireStore(), PriceDocumentWriteDto(file.id, asset.name.take(255), java.time.Instant.ofEpochMilli(clock()).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().toString())) }
        return load()
    }

    /** Price documents are historical records on the server (no delete); a newer document replaces an older one. */
    override suspend fun removeDocument(id: String): StoreMenu =
        throw ApiException(ApiError.Conflict("DOCUMENT_IMMUTABLE", "Tài liệu giá đã gửi không thể xóa; hãy tải lên tài liệu mới.", null))
}

/** T4.2/T4.3 templates and sale batches. The server has no batch size: boxes are packed into a batch (T4.4). */
internal class RemoteOwnerBoxRepository(private val api: OwnerApi, private val ops: StoreOpsApi, private val context: OwnerContext,
    private val files: FileUploading? = null) : OwnerBoxRepository {
    override val supportsCover: Boolean get() = files != null
    private val templateVersions = mutableMapOf<String, Long>()
    private val batchVersions = mutableMapOf<String, com.foodrescue.app.feature.staff.data.remote.SaleBatchDto>()

    override suspend fun load(): OwnerBoxCatalog = coroutineScope {
        val store = context.requireStore()
        val templates = apiCall { api.templates(store) }
        val raw = async { apiCall { ops.batches(store) } }
        synchronized(templateVersions) { templates.forEach { templateVersions[it.id] = it.version } }
        val categories = templates.associate { it.id to OwnerMapping.boxCategory(it.categoryCode) }
        val rawBatches = raw.await()
        synchronized(batchVersions) { rawBatches.forEach { batchVersions[it.id] = it } }
        OwnerBoxCatalog(templates.map { BoxTemplate(it.id, it.name, OwnerMapping.boxCategory(it.categoryCode), it.description, it.safetyWarnings,
            it.defaultMinimumValue, it.defaultSellingPrice, it.active, it.coverFileId) },
            ops.storeBatches(store, forPacking = false, categories = categories, rows = rawBatches))
    }

    override suspend fun saveTemplate(draft: BoxTemplateDraft): OwnerBoxCatalog {
        val store = context.requireStore()
        val price = OwnerMapping.amount(draft.price) ?: throw BoxValidationException(setOf(BoxField.PRICE))
        val value = OwnerMapping.amount(draft.minimumValue) ?: throw BoxValidationException(setOf(BoxField.VALUE))
        val cover = draft.coverUri?.let { uri ->
            val uploader = checkNotNull(files) { "Cover uploader is not configured" }
            try { uploader.upload(uri, "box-cover").id }
            catch (failure: ApiException) {
                if (failure.error is ApiError.Validation) throw BoxValidationException(setOf(BoxField.COVER))
                throw failure
            }
        } ?: draft.coverFileId
        val body = BoxTemplateWriteDto(null, draft.name.trim(), OwnerMapping.boxCategoryCode(draft.category), draft.description.trim(),
            draft.allergens.trim().ifBlank { "Không có cảnh báo đặc biệt" }, price, value, cover)
        try {
            val id = draft.id
            if (id == null) apiCall { api.createTemplate(store, body) } else apiCall { api.updateTemplate(store, id, body.copy(version = templateVersions[id] ?: 0)) }
        } catch (failure: ApiException) { throw boxError(failure) }
        return load()
    }

    override suspend fun setTemplateActive(id: String, active: Boolean): OwnerBoxCatalog {
        apiCall { api.templateStatus(context.requireStore(), id, TemplateStatusDto(templateVersions[id] ?: 0, active,
            if (active) "Mở lại mẫu hộp" else "Ngừng sử dụng mẫu hộp")) }
        return load()
    }

    override suspend fun saveBatch(draft: SaleBatchDraft): OwnerBoxCatalog {
        val store = context.requireStore()
        val body = SaleBatchWriteDto(templateId = draft.templateId, orderDeadline = formatInstant(draft.salesEnd),
            pickupStartsAt = formatInstant(draft.pickupStart), pickupEndsAt = formatInstant(draft.pickupEnd),
            salesStart = draft.salesStart.takeIf { it > 0 }?.let(::formatInstant), plannedQuantity = draft.quantity.toIntOrNull())
        try {
            val id = draft.id
            if (id == null) apiCallNoContent { api.createBatch(store, body) }
            else {
                val old = synchronized(batchVersions) { batchVersions[id] } ?: error("Missing batch version")
                apiCallNoContent { api.updateBatch(store, id, body.copy(templateId = null, version = old.version,
                    pickupStartsAt = body.pickupStartsAt.takeIf { draft.pickupStart != parseInstantMillis(old.pickupStartsAt) },
                    pickupEndsAt = body.pickupEndsAt.takeIf { draft.pickupEnd != parseInstantMillis(old.pickupEndsAt) })) }
            }
        } catch (failure: ApiException) { throw boxError(failure) }
        return load()
    }

    override suspend fun operate(id: String, action: BatchAction): OwnerBoxCatalog {
        val confirmed = try {
            apiCallNoContent { api.batchAction(context.requireStore(), id, BatchActionDto(action.name)) }
            true
        } catch (failure: ApiException) {
            if (failure.error !is ApiError.Network && failure.error !is ApiError.Server) throw failure
            false
        }
        val catalog = try {
            load()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw BatchStatusNeedsRefresh(confirmed)
        }
        val expected = when (action) {
            BatchAction.PUBLISH, BatchAction.RESUME -> BatchControl.PUBLISHED
            BatchAction.PAUSE -> BatchControl.PAUSED
            BatchAction.END -> BatchControl.ENDED
        }
        if (!confirmed && catalog.batches.none { it.id == id && it.control == expected }) throw BatchStatusNeedsRefresh(false)
        return catalog
    }

    private fun boxError(failure: ApiException): Exception {
        val fields = OwnerMapping.fieldsOf(failure)
        if (fields.isEmpty()) return failure
        return BoxValidationException(buildSet {
            if ("name" in fields) add(BoxField.NAME); if ("description" in fields) add(BoxField.DESCRIPTION)
            if ("coverFileId" in fields) add(BoxField.COVER)
            if ("safetyWarnings" in fields) add(BoxField.ALLERGENS); if (fields.any { it.contains("SellingPrice", true) }) add(BoxField.PRICE)
            if (fields.any { it.contains("MinimumValue", true) }) add(BoxField.VALUE); if ("templateId" in fields) add(BoxField.TEMPLATE)
            if ("plannedQuantity" in fields) add(BoxField.QUANTITY)
            if ("orderDeadline" in fields || "salesStart" in fields) add(BoxField.SALES); if (fields.any { it.startsWith("pickup") }) add(BoxField.PICKUP)
        }.ifEmpty { setOf(BoxField.NAME) })
    }
}

/** T5.3/T7.3 store orders; a store cancellation immediately cancels the order and creates a refund obligation. */
internal class RemoteOwnerOrderRepository(private val api: OwnerApi, private val context: OwnerContext,
    private val mapper: RemoteCustomerOrderGateway, private val clock: () -> Long = System::currentTimeMillis) : OwnerOrderRepository {

    override suspend fun load(): List<BoxReservation> = coroutineScope {
        val store = context.storeId() ?: return@coroutineScope emptyList()
        allPages(key = OrderSummaryDto::id) { api.orders(store, page = it) }.map { summary -> async {
            val detail = apiCall { api.order(store, summary.id) }
            val order = mapper.map(detail.order, null, detail.money, null)
            order
        } }.awaitAll()
    }

    override suspend fun requestCancellation(draft: OwnerCancellationDraft): List<BoxReservation> {
        val reason = draft.reason ?: throw OwnerOrderException(OwnerCancellationIssue.REASON_REQUIRED)
        apiCallNoContent { api.cancelOrder(context.requireStore(), draft.orderId, UUID.randomUUID().toString(),
            StoreCancelDto(listOf(reason.name, draft.note.trim()).filter(String::isNotBlank).joinToString(": "),
                boxesUnsafe = reason == OwnerCancellationReason.FOOD_QUALITY)) }
        return load()
    }
}

/** T3.4 staff: invitations by e-mail with permission codes; revoking and re-inviting. */
internal class RemoteEmployeeRepository(private val api: OwnerApi, private val context: OwnerContext) : EmployeeRepository {
    override val supportsPhone: Boolean get() = false
    override suspend fun load(): List<StoreEmployee> {
        val store = context.requireStore()
        val key = stableIntId(store)
        return apiCall { api.staff(store) }.filter { it.status != "DECLINED" }.map { m ->
            val at = parseInstantMillis(m.assignedAt)
            StoreEmployee(m.assignmentId, key, m.account.displayName.ifBlank { m.account.email.orEmpty() }, m.account.email.orEmpty(), "",
                com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext.permissionsOf(m.permissions),
                when (m.status) { "ACTIVE" -> EmployeeStatus.ACTIVE; "INVITED" -> EmployeeStatus.INVITED; else -> EmployeeStatus.REVOKED }, 0, at,
                parseInstantMillisOrNull(m.revokedAt) ?: at, emptyList())
        }
    }

    override suspend fun save(draft: EmployeeDraft): StoreEmployee {
        val store = context.requireStore()
        val codes = OwnerMapping.permissionCodes(draft.permissions).ifEmpty { throw EmployeeException(EmployeeIssue.PERMISSIONS) }
        val saved = try {
            val id = draft.id
            if (id == null) apiCall { api.invite(store, StaffInviteDto(draft.email.trim(), draft.name.trim().ifBlank { null }, codes)) }
            else apiCall { api.permissions(store, id, PermissionsDto(codes)) }
        } catch (failure: ApiException) {
            throw when {
                failure.error is ApiError.Conflict -> EmployeeException(EmployeeIssue.DUPLICATE)
                "email" in OwnerMapping.fieldsOf(failure) -> EmployeeException(EmployeeIssue.EMAIL)
                "displayName" in OwnerMapping.fieldsOf(failure) -> EmployeeException(EmployeeIssue.NAME)
                else -> failure
            }
        }
        return load().first { it.id == saved.assignmentId }
    }

    override suspend fun changeAccess(id: String, revision: Int, status: EmployeeStatus, reason: String): StoreEmployee {
        val store = context.requireStore()
        val current = load().firstOrNull { it.id == id } ?: throw EmployeeException(EmployeeIssue.NOT_FOUND)
        return if (status == EmployeeStatus.REVOKED) {
            apiCall { api.revoke(store, id, ReasonDto(reason.trim())) }
            load().first { it.id == id }
        } else save(EmployeeDraft(null, 0, current.name, current.email, "", current.permissions))
    }
}

/** T8.3/T8.4 revenue and settlements, read-only from the server ledger. */
internal class RemoteRevenueRepository(private val api: OwnerApi, private val context: OwnerContext,
    private val clock: () -> Long = System::currentTimeMillis) : RevenueRepository {
    override suspend fun load(): RevenueSnapshot = coroutineScope {
        val store = context.requireStore()
        val key = stableIntId(store)
        val revenue = async { apiCall { api.revenue(store, size = 50) } }
        val settlements = async { allPages(key = SettlementSummaryDto::id) { api.settlements(store, page = it) } }
        val payout = async { optional { api.payoutAccounts(store) }?.activeAccount }
        val report = revenue.await()
        val entries = report.orders.content.map { item ->
            val done = parseInstantMillis(item.completedAt)
            val unit = Math.toIntExact(item.actualSellingPrice)
            val snapshot = CatalogBox(stableIntId(item.orderId), "", BoxCategory.MIXED, "Surprise Box", unit, 0, 0, "", "", "", "", -1, 0, "",
                storeId = key, batchId = item.orderId, pickupStartMillis = done - 3_600_000, pickupEndMillis = done)
            val order = BoxReservation(item.orderId, snapshot.id, 1, PickupWindow(done - 3_600_000, done), done - 7_200_000, done - 3_600_001, unit,
                QrPayment(item.orderCode, unit.toLong(), PaymentStatus.SUCCEEDED, done - 7_000_000), collectedAtMillis = done,
                boxSnapshot = snapshot, serverStatus = "COMPLETED", orderCode = item.orderCode)
            RevenueEntry(order, RevenueEntryStatus.ELIGIBLE, (item.commissionRateSnapshot * 10_000).roundToInt().coerceIn(0, 10_000),
                item.netCommissionAmount.coerceAtMost(unit.toLong()), 0, 0)
        }
        RevenueSnapshot(entries, settlements.await().map { s ->
            val start = parseInstantMillis(s.periodStartsAt); val end = maxOf(parseInstantMillis(s.periodEndsAt), start + 1)
            RevenueSettlement(s.id, key, RevenueWindow(start, end),
                listOf(SettlementLine(s.id, s.settlementCode.ifBlank { s.id.take(8) }, "Kỳ đối soát", 1, s.payableAmount, 0, 0)),
                when (s.status) { "DRAFT" -> SettlementStatus.PENDING; "CONFIRMED" -> SettlementStatus.READY; "PARTIALLY_PAID", "PAYING" -> SettlementStatus.PROCESSING
                    "PAID" -> SettlementStatus.PAID; "CANCELLED", "VOID" -> SettlementStatus.VOIDED; else -> SettlementStatus.PROCESSING },
                updatedAt = parseInstantMillisOrNull(s.confirmedAt))
        }, payout.await()?.let { StorePayoutAccount(it.bankCode, it.accountHolderName, it.accountNumberMasked) },
            entries.firstOrNull()?.commissionBps ?: 1000, clock())
    }
}
