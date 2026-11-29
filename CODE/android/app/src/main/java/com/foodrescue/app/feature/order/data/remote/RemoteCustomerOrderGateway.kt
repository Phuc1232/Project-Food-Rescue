package com.foodrescue.app.feature.order.data.remote

import com.foodrescue.app.core.common.PickupLocation
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.parseInstantMillis
import com.foodrescue.app.core.network.parseInstantMillisOrNull
import com.foodrescue.app.core.network.stableIntId
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.finance.domain.FinancialTerms
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import com.foodrescue.app.feature.refund.domain.OrderRefund
import com.foodrescue.app.feature.refund.domain.RefundStatus
import com.foodrescue.app.feature.surprisebox.domain.CatalogBox
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.roundToInt

internal class RemoteCustomerOrderGateway(
    private val api: OrderApi,
    private val catalog: RemoteCatalogRepository,
) : CustomerOrderGateway {
    override suspend fun orders(): List<BoxReservation> = coroutineScope {
        apiCall { api.list(size = 20) }.content.map { async { refresh(it.id) } }.awaitAll()
    }

    override suspend fun place(box: CatalogBox, quantity: Int, acceptedPolicyVersion: Long, key: String): BoxReservation {
        val batchId = box.batchId ?: catalog.batchIdOf(box.id) ?: error("Box is not a server offer")
        val view = apiCall { api.place(key, OrderCreateDto(batchId, quantity, acceptedPolicyVersion)) }
        return map(view, null, null, null)
    }

    override suspend fun requestPayment(orderId: String): BoxReservation {
        val payment = apiCall { api.requestPayment(orderId) }
        return map(apiCall { api.get(orderId) }, payment, null, null)
    }

    override suspend fun refresh(orderId: String): BoxReservation = coroutineScope {
        val view = apiCall { api.get(orderId) }
        val payment = async { if (view.status == "PENDING_PAYMENT") optional { api.payment(orderId) } else null }
        val money = async { if (view.status != "PENDING_PAYMENT") optional { api.money(orderId) } else null }
        val pickup = async { if (view.status in PICKUP_STATUSES) optional { api.pickupCode(orderId) } else null }
        map(view, payment.await(), money.await(), pickup.await())
    }

    override suspend fun cancel(orderId: String, reason: String, key: String): BoxReservation {
        apiCall { api.cancel(orderId, key, CancelDto(reason.trim().ifBlank { "Khách hủy đơn" }.take(1000))) }
        return refresh(orderId)
    }

    /** 404 = not created yet (e.g. no payment request), everything else propagates. */
    private suspend fun <T> optional(block: suspend () -> T): T? = try { apiCall { block() } }
        catch (failure: Exception) { if (failure.apiErrorOrNull() is ApiError.NotFound) null else throw failure }

    internal fun map(view: OrderViewDto, payment: PaymentRequestDto?, money: OrderMoneyDto?, pickup: PickupCodeDto?): BoxReservation {
        val start = parseInstantMillis(view.pickupStartsAt)
        val end = maxOf(parseInstantMillis(view.pickupEndsAt), start + 1)
        var created = parseInstantMillis(view.acceptedAt).coerceAtMost(start - 2)
        val expires = parseInstantMillis(view.holdExpiresAt).coerceIn(created + 1, start)
        if (expires <= created) created = expires - 1
        val changed = (parseInstantMillisOrNull(view.statusChangedAt) ?: created).coerceAtLeast(created)
        val unit = Math.toIntExact(view.unitPrice)
        val total = unit.toLong() * view.quantity
        val paidStatuses = setOf("CONFIRMED", "HANDOVER_IN_PROGRESS", "COMPLETED", "PENDING_NO_SHOW", "NO_SHOW")
        val paid = view.status in paidStatuses || (view.status == "CANCELLED" && (money?.verifiedPaid ?: 0) > 0)
        val qr = when {
            paid -> QrPayment(view.orderCode, total, PaymentStatus.SUCCEEDED, changed)
            payment != null -> QrPayment(view.orderCode, total, when (payment.status) {
                "FAILED" -> PaymentStatus.FAILED
                "EXPIRED" -> PaymentStatus.EXPIRED
                else -> if (view.status == "EXPIRED") PaymentStatus.EXPIRED else PaymentStatus.READY
            }, created, payment.qrCode, payment.checkoutUrl, payment.transferDescription)
            else -> null
        }
        val cancelled = changed.takeIf { view.status == "CANCELLED" }
        val refunding = (money?.refunded ?: 0) + (money?.refundInProgress ?: 0)
        val known = catalog.getBoxes().firstOrNull { it.batchId == view.batchId }
        return BoxReservation(
            id = view.id, boxId = stableIntId(view.batchId), quantity = view.quantity, pickup = PickupWindow(start, end),
            createdAtMillis = created, expiresAtMillis = expires, unitPrice = unit, payment = qr,
            cancelledAtMillis = cancelled,
            collectedAtMillis = changed.takeIf { view.status == "COMPLETED" },
            cancellationReason = if (cancelled != null) CancellationReason.OTHER else null,
            cancellationNote = view.statusReason.orEmpty().take(500).takeIf { cancelled != null }.orEmpty(),
            refund = if (cancelled != null && paid && refunding > 0) OrderRefund(refunding.coerceAtMost(total),
                if ((money?.refundInProgress ?: 0) > 0) RefundStatus.PROCESSING else RefundStatus.COMPLETED, cancelled, cancelled) else null,
            boxSnapshot = CatalogBox(stableIntId(view.batchId), view.storeName, known?.category ?: RemoteCatalogRepository.categoryOf(""),
                known?.name ?: "Surprise Box", unit, Math.toIntExact(view.minimumValuePerBox), 0,
                RemoteCatalogRepository.hours(start) + "–" + RemoteCatalogRepository.hours(end), known?.description.orEmpty(),
                view.safetyWarnings, RemoteCatalogRepository.CITY, -1, RemoteCatalogRepository.hourOf(start),
                RemoteCatalogRepository.initials(view.storeName),
                known?.location,
                stableIntId(view.storeId), RemoteCatalogRepository.hourOf(end), view.batchId, 0, start, start, end, known?.coverPath),
            noShow = if (view.status == "NO_SHOW") NoShowReceipt("server-${view.id}", emptyList(), view.statusReason.orEmpty().take(500),
                "store", "Cửa hàng", maxOf(changed, end)) else null,
            financialTerms = FinancialTerms(version = view.policy.version,
                noShowRefundBps = (10_000 - (view.policy.noShowRetentionRate * 10_000).roundToInt()).coerceIn(0, 10_000)),
            serverPickupCode = pickup?.code?.takeIf { pickup.usable },
            serverStatus = view.status, orderCode = view.orderCode,
        ).also { pickupAddresses[view.id] = view.pickupAddress }
    }

    /** Address text of each order (OrderView has no coordinates). */
    val pickupAddresses = java.util.concurrent.ConcurrentHashMap<String, String>()

    private companion object { val PICKUP_STATUSES = setOf("CONFIRMED", "HANDOVER_IN_PROGRESS", "PENDING_NO_SHOW") }
}

internal fun pickupLocationOrNull(lat: Double?, lng: Double?, address: String) =
    if (lat != null && lng != null && address.isNotBlank()) PickupLocation(lat, lng, address) else null
