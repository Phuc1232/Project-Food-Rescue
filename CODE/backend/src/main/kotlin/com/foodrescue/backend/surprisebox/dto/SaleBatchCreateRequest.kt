// AC-01,02 (T4.3): SaleBatchCreateRequest responsibility.
package com.foodrescue.backend.surprisebox.dto

import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Max
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

/** Prices default to the template's suggestions. Times are ISO-8601 instants; saleDate is derived in the store timezone. */
data class SaleBatchCreateRequest(
    @field:NotNull val templateId: UUID?,
    val sellingPrice: BigDecimal? = null,
    val minimumValue: BigDecimal? = null,
    @field:NotNull val orderDeadline: Instant?,
    @field:NotNull val pickupStartsAt: Instant?,
    @field:NotNull val pickupEndsAt: Instant?,
    @field:Min(1) @field:Max(9999) val plannedQuantity: Int? = null,
    val salesStart: Instant? = null
)
