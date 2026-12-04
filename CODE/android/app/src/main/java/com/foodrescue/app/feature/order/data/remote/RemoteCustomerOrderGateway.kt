package com.foodrescue.app.feature.order.data.remote

import com.foodrescue.app.core.common.PickupLocation
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.allPages
import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.parseInstantMillis
import com.foodrescue.app.core.network.parseInstantMillisOrNull
import com.foodrescue.app.core.network.stableIntId
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.finance.domain.FinancialTerms
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.LinkCheck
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
    private val files: com.foodrescue.app.core.network.FileUploading? = null,
) : CustomerOrderGateway {
    /** Finished orders whose money is settled never change again: the 15 s history sync reuses them instead of re-reading. */
    private val settled = java.util.concurrent.ConcurrentHashMap<String, BoxReservation>()

    override suspend fun orders(): List<BoxReservation> = coroutineScope {
        allPages(key = OrderSummaryDto::id) { page -> api.list(page = page) }.map { summary -> async {
            settled[summary.id]?.takeIf { it.serverStatus == summary.status } ?: refresh(summary.id).also { order ->
                // A paid cancelled order stays live until its refund is complete (the refund obligation may still change).
                val refundOpen = order.serverStatus in setOf("CANCELLED", "NO_SHOW") && order.payment?.status == PaymentStatus.SUCCEEDED &&
                    order.refund?.status != RefundStatus.COMPLETED
                if (order.serverStatus in FINISHED && !refundOpen) settled[order.id] = order
            }
        } }.awaitAll()
    }

    override suspend fun preview(box: CatalogBox, quantity: Int): BookingPreview {
        val batch = box.batchId ?: checkNotNull(catalog.batchIdOf(box.id))
        val p = apiCall { api.preview(OrderPreviewRequestDto(batch, quantity)) }
        return BookingPreview(box.id, p.quantity, p.available.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), Math.toIntExact(p.unitPrice), p.totalAmount,
            Math.toIntExact(p.minimumValuePerBox), PickupWindow(parseInstantMillis(p.pickupStartsAt), parseInstantMillis(p.pickupEndsAt)),
            p.pickupAddress, p.safetyWarnings.joinToString("\n"), p.holdMinutes,
            FinancialTerms(version = p.policy.version, noShowRefundBps = (10000 - (p.policy.noShowRetentionRate * 10000).roundToInt()).coerceIn(0, 10000),
                cancellationTerms = p.policy.cancellationTerms, refundTerms = p.policy.refundTerms, serverManaged = true))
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
        val refunds = async { if (view.status in setOf("CANCELLED", "NO_SHOW", "COMPLETED")) apiCall { api.refunds(orderId) } else emptyList() }
        map(view, payment.await(), money.await(), pickup.await()).copy(refundHistory = refunds.await().map {
            "${it.createdAt} · ${it.status} · ${it.approvedAmount ?: it.requestedAmount} đ · ${it.reason}"
        })
    }

    override suspend fun cancel(orderId: String, reason: String, key: String): BoxReservation {
        apiCall { api.cancel(orderId, key, CancelDto(reason.trim().ifBlank { "Khách hủy đơn" }.take(1000))) }
        return refresh(orderId)
    }

    override suspend fun cancellationOutlook(orderId: String): CancellationOutlook = coroutineScope {
        val preview = async { apiCall { api.cancellationPreview(orderId) } }
        val requests = async { apiCall { api.cancellation(orderId) }.requests.map { it.toCancellationRequest() } }
        val p = preview.await()
        CancellationOutlook(orderId, p.orderStatus, p.cancellableImmediately, p.requiresReview, p.blockedReason,
            requests.await().sortedByDescending { it.requestedAtMillis })
    }

    private val uploadedEvidence = java.util.concurrent.ConcurrentHashMap<String, String>()
    private suspend fun evidence(uris: List<String>): List<String> {
        require(uris.size <= 5)
        return uris.distinct().map { uri -> uploadedEvidence[uri] ?: checkNotNull(files).upload(uri, "bang-chung-huy-don").id.also { uploadedEvidence[uri] = it } }
    }
    override suspend fun requestCancellationWithEvidence(orderId: String, reason: String, key: String, uris: List<String>): CancellationOutlook {
        val ids = evidence(uris)
        apiCall { api.requestCancellation(orderId, key, CancellationReasonDto(reason.trim().take(1000), ids)) }
        return cancellationOutlook(orderId)
    }
    override suspend fun supplementCancellationWithEvidence(orderId: String, requestId: String, reason: String, uris: List<String>): CancellationOutlook {
        val ids = evidence(uris)
        apiCall { api.supplementCancellation(orderId, requestId, CancellationReasonDto(reason.trim().take(1000), ids)) }
        return cancellationOutlook(orderId)
    }
    override suspend fun requestCancellation(orderId: String, reason: String, key: String): CancellationOutlook {
        apiCall { api.requestCancellation(orderId, key, CancellationReasonDto(reason.trim().take(1000))) }
        return cancellationOutlook(orderId)
    }

    override suspend fun supplementCancellation(orderId: String, requestId: String, reason: String): CancellationOutlook {
        apiCall { api.supplementCancellation(orderId, requestId, CancellationReasonDto(reason.trim().take(1000))) }
        return cancellationOutlook(orderId)
    }

    override suspend fun withdrawCancellation(orderId: String, requestId: String): CancellationOutlook {
        apiCall { api.withdrawCancellation(orderId, requestId) }
        return cancellationOutlook(orderId)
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
            view.status == "EXPIRED" || view.status == "CANCELLED" -> QrPayment(view.orderCode, total, PaymentStatus.EXPIRED, changed)
            payment != null -> QrPayment(view.orderCode, total, when (payment.status) {
                "READY" -> PaymentStatus.READY
                "PENDING", "UNDER_REVIEW", "VERIFYING_PAYMENT" -> PaymentStatus.PROCESSING
                "FAILED" -> PaymentStatus.FAILED
                "EXPIRED" -> PaymentStatus.EXPIRED
                else -> PaymentStatus.PROCESSING
            }, created, payment.qrCode.takeIf { payment.status == "READY" }, payment.checkoutUrl.takeIf { payment.status == "READY" }, payment.transferDescription,
                when (payment.status) {
                    "VERIFYING_PAYMENT" -> LinkCheck.VERIFYING_PAYMENT
                    "PENDING" -> LinkCheck.PENDING
                    "READY", "FAILED", "EXPIRED" -> null
                    else -> LinkCheck.UNDER_REVIEW
                })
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
            refund = if (view.status in setOf("CANCELLED", "NO_SHOW") && paid && refunding > 0) OrderRefund(refunding.coerceAtMost(total),
                if ((money?.refundInProgress ?: 0) > 0) RefundStatus.PROCESSING else RefundStatus.COMPLETED, changed, changed) else null,
            boxSnapshot = CatalogBox(stableIntId(view.batchId), view.storeName, known?.category ?: RemoteCatalogRepository.categoryOf(""),
                known?.name ?: "Surprise Box", unit, Math.toIntExact(view.minimumValuePerBox), 0,
                RemoteCatalogRepository.hours(start) + "–" + RemoteCatalogRepository.hours(end), known?.description.orEmpty(),
                view.safetyWarnings, RemoteCatalogRepository.CITY, -1, RemoteCatalogRepository.hourOf(start),
                RemoteCatalogRepository.initials(view.storeName),
                pickupLocationOrNull(view.pickupLatitude, view.pickupLongitude, view.pickupAddress.ifBlank { view.storeName }),
                stableIntId(view.storeId), RemoteCatalogRepository.hourOf(end), view.batchId, 0, start, start, end, known?.coverPath),
            noShow = if (view.status == "NO_SHOW") NoShowReceipt("server-${view.id}", emptyList(), view.statusReason.orEmpty().take(500),
                "store", "Cửa hàng", maxOf(changed, end)) else null,
            financialTerms = FinancialTerms(version = view.policy.version,
                noShowRefundBps = (10_000 - (view.policy.noShowRetentionRate * 10_000).roundToInt()).coerceIn(0, 10_000),
                cancellationTerms = view.policy.cancellationTerms, refundTerms = view.policy.refundTerms, serverManaged = true),
            serverPickupCode = pickup?.code?.takeIf { pickup.usable },
            serverStatus = view.status, orderCode = view.orderCode,
            pickupAddress = view.pickupAddress.trim().ifEmpty { null },
        )
    }

    private companion object {
        val PICKUP_STATUSES = setOf("CONFIRMED", "HANDOVER_IN_PROGRESS", "PENDING_NO_SHOW")
        val FINISHED = setOf("COMPLETED", "CANCELLED", "EXPIRED", "NO_SHOW")
    }
}

private fun pickupLocationOrNull(lat: Double?, lng: Double?, address: String): PickupLocation? {
    if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
    return PickupLocation(lat, lng, address.ifBlank { "Điểm nhận hộp" })
}
