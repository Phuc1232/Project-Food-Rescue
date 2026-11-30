// Payment link cleanup: UnpaidOrderEnded responsibility.
package com.foodrescue.backend.order.service

import java.util.UUID

/** Published by [OrderReleaser] inside the releasing transaction; listeners that call the network act only after it commits. */
data class UnpaidOrderEnded(val orderId: UUID)
