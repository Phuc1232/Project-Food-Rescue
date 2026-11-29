package com.foodrescue.app.core.network

/** Where and how the app reaches the FoodRescue API (base URL ends with "/"; paths start with "api/v1/"). */
data class ApiConfig(
    val baseUrl: String,
    val connectTimeoutSeconds: Long = 15,
    val readTimeoutSeconds: Long = 30,
    val logRequests: Boolean = false,
) {
    init { require(baseUrl.endsWith("/")) { "Base URL must end with /" } }
}
