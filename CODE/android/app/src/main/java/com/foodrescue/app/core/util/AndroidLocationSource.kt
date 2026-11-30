package com.foodrescue.app.core.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import com.foodrescue.app.core.common.AddressMatch
import android.location.Address
import android.location.Geocoder
import android.os.Build
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.foodrescue.app.core.common.StoreDistricts
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.common.LocationSource

internal class AndroidLocationSource(private val context: Context) : LocationSource {
    override fun isEnabled() = LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))

    @Suppress("DEPRECATION")
    private suspend fun reverse(point: GeoPoint): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.forLanguageTag("vi-VN"))
        val addresses = try {
            withTimeoutOrNull(6_000) {
                if (Build.VERSION.SDK_INT >= 33) {
                    suspendCancellableCoroutine { continuation ->
                        geocoder.getFromLocation(point.latitude, point.longitude, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) = continuation.resume(addresses.toList())
                            override fun onError(errorMessage: String?) = continuation.resume(emptyList<Address>())
                        })
                    }
                } else withContext(Dispatchers.IO) {
                    geocoder.getFromLocation(point.latitude, point.longitude, 1).orEmpty()
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: IOException) { null }
        catch (_: RuntimeException) { null }
        return addresses?.firstOrNull()
    }

    override suspend fun addressAt(point: GeoPoint) = reverse(point)?.asMatch(point)

    override suspend fun areaName(point: GeoPoint): String? {
        val address = reverse(point) ?: return null
        val parts = listOfNotNull(address.subAdminArea, address.locality, address.subLocality, address.getAddressLine(0))
        return parts.firstNotNullOfOrNull(StoreDistricts::fromAddress)
            ?: listOf(address.subLocality, address.subAdminArea, address.locality).firstOrNull { !it.isNullOrBlank() }
    }

    @Suppress("DEPRECATION")
    override suspend fun findAddress(query: String): List<AddressMatch> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.forLanguageTag("vi-VN"))
        val results = try {
            withTimeoutOrNull(6_000) {
                if (Build.VERSION.SDK_INT >= 33) suspendCancellableCoroutine<List<Address>> { continuation ->
                    geocoder.getFromLocationName(query, 5, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) = continuation.resume(addresses.toList())
                        override fun onError(errorMessage: String?) = continuation.resume(emptyList())
                    })
                } else withContext(Dispatchers.IO) { geocoder.getFromLocationName(query, 5).orEmpty() }
            }.orEmpty()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: IOException) { return emptyList()
        } catch (_: RuntimeException) { return emptyList() }
        return results.filter { item ->
            val region = listOfNotNull(item.adminArea, item.getAddressLine(0)).joinToString(", ").searchKey()
            item.hasLatitude() && item.hasLongitude() && item.countryCode.equals("VN", true) &&
                listOf("ho chi minh", "binh duong", "vung tau", "con dao").any(region::contains)
        }
            .mapNotNull { it.asMatch(GeoPoint(it.latitude, it.longitude)) }.distinctBy { it.point }
    }

    private fun Address.asMatch(point: GeoPoint): AddressMatch? {
        val label = getAddressLine(0)?.takeIf(String::isNotBlank)
            ?: listOfNotNull(subThoroughfare, thoroughfare, subLocality, subAdminArea, adminArea)
                .filter(String::isNotBlank).joinToString(", ").ifBlank { return null }
        return AddressMatch(point, label, subThoroughfare, thoroughfare, subLocality, subAdminArea)
    }

    @SuppressLint("MissingPermission")
    override suspend fun currentPoint(): GeoPoint? {
        val manager = context.getSystemService(LocationManager::class.java)
        val precise = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = when {
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            precise && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> return null
        }
        return withTimeoutOrNull(18_000) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { location ->
                    if (continuation.isActive) continuation.resume(location?.let { GeoPoint(it.latitude, it.longitude, it.accuracy) })
                }
            }
        }
    }
}
