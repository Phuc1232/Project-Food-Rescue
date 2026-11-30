package com.foodrescue.app.feature.staff.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.menu.domain.*
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import com.foodrescue.app.feature.staff.domain.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.math.BigDecimal

/** Store the signed-in staff member works for, with server permissions mapped to the app's staff permissions. */
internal class RemoteStoreContext(private val api: StoreOpsApi, private val ownerOperations: Boolean = false, private val session: () -> AccountSession?) {
    data class Context(val storeId: String, val storeKey: Int, val access: StaffAccess, val canConfirmNoShow: Boolean)

    suspend fun current(): Context {
        val account = checkNotNull(session()) { "Not signed in" }
        if (ownerOperations) account.ownedStore?.let { owned ->
            val store = apiCall { api.storeProfile(owned.storeId) }
            val key = stableIntId(owned.storeId)
            val employee = StoreEmployee(account.accountId, key, account.profile.name, account.profile.email, "",
                EmployeePermission.entries.toSet(), EmployeeStatus.ACTIVE, 0, 0, 0, emptyList())
            return Context(owned.storeId, key, StaffAccess(employee, store.name, store.status == "ACTIVE"), true)
        }
        val assignment = apiCall { api.assignments() }.firstOrNull { it.status == "ACTIVE" }
            ?: throw ApiException(ApiError.Forbidden("NO_ACTIVE_ASSIGNMENT", "Không có phân công đang hoạt động", null))
        val key = stableIntId(assignment.store.id)
        val employee = StoreEmployee(account.accountId, key, account.profile.name, account.profile.email, "",
            permissionsOf(assignment.permissions), EmployeeStatus.ACTIVE, 0, 0, 0, emptyList())
        return Context(assignment.store.id, key, StaffAccess(employee, assignment.store.name, assignment.store.status == "ACTIVE"),
            "NO_SHOW_CONFIRM" in assignment.permissions)
    }

    companion object {
        fun permissionsOf(codes: Collection<String>): Set<EmployeePermission> = buildSet {
            if ("BOX_PACK" in codes) add(EmployeePermission.PREPARE_BOXES)
            if ("PICKUP_HANDLE" in codes) { add(EmployeePermission.HAND_OVER); add(EmployeePermission.VIEW_ORDERS) }
            if ("ORDER_VIEW" in codes) add(EmployeePermission.VIEW_ORDERS)
            if ("BOX_MANAGE" in codes || "NO_SHOW_CONFIRM" in codes) add(EmployeePermission.OPERATE_SALES)
        }
    }
}

/** DTO → app model mapping shared by the staff (and owner) adapters. */
internal object StoreOpsMapping {
    fun menuCategory(code: String) = when (code) {
        "BAKERY", "DESSERT" -> MenuCategory.BAKERY
        "COOKED_MEAL", "NOODLE_SOUP", "RICE_DISH" -> MenuCategory.MEAL
        "BEVERAGE", "DAIRY" -> MenuCategory.DRINK
        "FRESH_PRODUCE" -> MenuCategory.GROCERY
        else -> MenuCategory.OTHER
    }

    fun MenuItemDto.toMenuItem() = MenuItem(id, name, menuCategory(categoryCode), MenuUnit.PORTION, listedPrice, ingredients,
        if (status == "ACTIVE") MenuStatus.ACTIVE else MenuStatus.INACTIVE, null, version, version)

    fun control(status: String) = when (status) {
        "OPEN" -> BatchControl.PUBLISHED
        "PAUSED" -> BatchControl.PAUSED
        // The server packs boxes before publishing (publish needs eligible boxes), so a draft batch is packable.
        "DRAFT" -> BatchControl.PAUSED
        else -> BatchControl.ENDED
    }

    /** The server has no fixed batch size: a batch sells its eligible packed boxes. Allow packing headroom. */
    fun SaleBatchDto.toSaleBatch(counts: BoxCountsDto, category: BoxCategory = BoxCategory.MIXED, forPacking: Boolean = true): SaleBatch {
        val sold = counts.allocated + counts.delivered
        val ended = control(status) == BatchControl.ENDED
        val control = if (!forPacking && status == "DRAFT") BatchControl.DRAFT else control(status)
        val quantity = maxOf(1, counts.held + sold, if (ended) 0 else counts.packed + PACKING_HEADROOM)
        return SaleBatch(id, BoxTemplate(templateId, templateName, category, "", safetyWarnings, minimumValue, sellingPrice),
            quantity, 0, parseInstantMillis(orderDeadline), parseInstantMillis(pickupStartsAt), parseInstantMillis(pickupEndsAt),
            control, held = counts.held, sold = sold, packed = counts.packed, eligible = counts.eligible,
            handedOver = counts.delivered, rejected = counts.blocked, recheck = counts.awaitingInspection)
    }

    fun storageOf(text: String) = BoxStorage.entries.firstOrNull { it.name == text.trim() } ?: when {
        text.contains("đông", true) -> BoxStorage.FROZEN
        text.contains("mát", true) || text.contains("lạnh", true) -> BoxStorage.CHILLED
        else -> BoxStorage.AMBIENT
    }

    fun BoxDetailDto.toPackedBox(storeKey: Int, batch: SaleBatch?, noShow: PackedBoxNoShow? = null): PackedBox {
        val delivered = box.status == "DELIVERED"
        val inspected = inspections.map {
            BoxInspection("server-${it.inspectedAt}", if (it.result == "PASSED") InspectionResult.PASSED else InspectionResult.REJECTED,
                if (it.result == "PASSED") null else InspectionReason.OTHER, it.notes.take(500), it.inspectorId.ifBlank { "store" }, "Cửa hàng",
                parseInstantMillis(it.inspectedAt), noShow?.requestId?.takeIf { _ -> it.result == "PASSED" })
        } + if (box.status == "BLOCKED" && inspections.none { it.result != "PASSED" })
            listOf(BoxInspection("server-blocked-${box.id}", InspectionResult.REJECTED, InspectionReason.OTHER, "Hộp đã bị chặn",
                "store", "Cửa hàng", parseInstantMillis(box.packedAt))) else emptyList()
        return PackedBox(box.id, storeKey, box.batchId ?: batch?.id.orEmpty(), batch?.template?.name ?: box.boxCode,
            batch?.template?.minimumValue ?: 0, safetyWarnings,
            items.map { PackedItem(it.menuItemId, it.name, MenuUnit.PORTION, it.unitPrice, it.quantity.toString(), it.unitPrice * it.quantity) },
            parseInstantMillis(box.safeUntil), storageOf(storageInstructions), box.packedById.ifBlank { "store" }, "",
            parseInstantMillis(box.packedAt),
            handover = if (delivered) PackedBoxHandover(allocatedOrderId.orEmpty(), "", parseInstantMillis(box.packedAt)) else null,
            inspections = inspected, noShow = noShow)
    }

    /** Store-side view of a paid order (pickup / overdue lists); the server decides status. */
    fun storeOrder(id: String, code: String, status: String, quantity: Int, startsAt: String, endsAt: String, money: MoneyDto,
                   storeKey: Int, batch: SaleBatch?, failures: List<HandoverFailure> = emptyList()): BoxReservation {
        val start = parseInstantMillis(startsAt); val end = maxOf(parseInstantMillis(endsAt), start + 1)
        val unit = if (quantity > 0) Math.toIntExact(money.totalAmount / quantity) else 0
        val total = unit.toLong() * quantity
        val paid = money.verifiedPaid >= money.totalAmount && money.totalAmount > 0
        val snapshot = CatalogBox(stableIntId(batch?.id ?: id), "", batch?.template?.category ?: BoxCategory.MIXED,
            batch?.template?.name ?: "Surprise Box", unit, Math.toIntExact(batch?.template?.minimumValue ?: 0), 0, "", "", "", "", -1,
            0, "", storeId = storeKey, batchId = batch?.id, salesStartMillis = 0, salesEndMillis = start, pickupStartMillis = start, pickupEndMillis = end)
        return BoxReservation(id, snapshot.id, quantity, PickupWindow(start, end), start - 3_600_000, start - 1, unit,
            if (paid) QrPayment(code, total, PaymentStatus.SUCCEEDED, start - 1) else null,
            handoverFailures = failures, boxSnapshot = snapshot, serverStatus = status, orderCode = code)
    }

    fun wholeQuantity(text: String): Int? = runCatching { BigDecimal(text.trim()).intValueExact() }.getOrNull()?.takeIf { it > 0 }

    const val PACKING_HEADROOM = 20
}

/** Loads batches (+ counts) and box details of a store. */
internal suspend fun StoreOpsApi.storeBatches(store: String, forPacking: Boolean = true,
    categories: Map<String, BoxCategory> = emptyMap()): List<SaleBatch> = coroutineScope {
    with(StoreOpsMapping) {
        apiCall { batches(store) }.map { batch -> async {
            batch.toSaleBatch(apiCall { counts(store, batch.id) }, categories[batch.templateId] ?: BoxCategory.MIXED, forPacking)
        } }.awaitAll()
    }
}

internal suspend fun StoreOpsApi.boxDetails(store: String, ids: Collection<String>): Map<String, BoxDetailDto> = coroutineScope {
    ids.distinct().map { id -> async { id to apiCall { box(store, id) } } }.awaitAll().toMap()
}
