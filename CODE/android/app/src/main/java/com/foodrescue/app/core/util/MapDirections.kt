package com.foodrescue.app.core.util

import com.foodrescue.app.core.common.PickupLocation
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

internal fun openMapWithFallback(url: String, launch: (String, String?) -> Boolean): Boolean =
    launch(url, GOOGLE_MAPS_PACKAGE) || launch(url, null)

internal fun addressSearchUrl(address: String): String =
    "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(address, StandardCharsets.UTF_8.name())

/** Maps chooses the origin and transport mode; opening this URL does not start navigation. */
internal fun directionsUrl(location: PickupLocation): String {
    val destination = "${location.latitude},${location.longitude}"
    return "https://www.google.com/maps/dir/?api=1&destination=" +
        URLEncoder.encode(destination, StandardCharsets.UTF_8.name())
}
