package com.foodrescue.app.dashboard.owner

import androidx.compose.foundation.layout.*
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.feature.finance.presentation.StoreEntitlementsScreen
import com.foodrescue.app.feature.finance.presentation.StoreEntitlementsViewModel

/** Owner Revenue tab: "Doanh thu" (UC-47/49) and, with the server, "Khoản được nhận" (UC-48). */
@Composable
internal fun OwnerRevenueTabs(entitlements: StoreEntitlementsViewModel?, details: com.foodrescue.app.feature.finance.presentation.OwnerFinanceDetailsViewModel? = null, revenue: @Composable () -> Unit) {
    if (entitlements == null) return revenue()
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showEntitlements by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showEntitlements) { if (showEntitlements && entitlements.state.data == null) entitlements.refresh() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showEntitlements && !showDetails, { showEntitlements = false; showDetails = false }, label = { Text("Doanh thu") })
            FilterChip(showEntitlements && !showDetails, { showEntitlements = true; showDetails = false }, label = { Text("Khoản được nhận") })
        }
        if (details != null) FilterChip(showDetails, { showDetails = true }, modifier = Modifier.padding(horizontal = 20.dp), label = { Text("Sổ cái & đối soát") })
        Box(Modifier.weight(1f)) {
            if (showDetails && details != null) { com.foodrescue.app.feature.finance.presentation.OwnerFinanceDetailsScreen(details); return@Box }
            if (showEntitlements) StoreEntitlementsScreen(entitlements.state, entitlements::status, entitlements::period, entitlements::refresh)
            else revenue()
        }
    }
}
