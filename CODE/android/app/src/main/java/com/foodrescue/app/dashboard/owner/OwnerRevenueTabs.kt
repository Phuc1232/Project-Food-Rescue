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
internal fun OwnerRevenueTabs(entitlements: StoreEntitlementsViewModel?, revenue: @Composable () -> Unit) {
    if (entitlements == null) return revenue()
    var showEntitlements by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showEntitlements) { if (showEntitlements && entitlements.state.data == null) entitlements.refresh() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showEntitlements, { showEntitlements = false }, label = { Text("Doanh thu") })
            FilterChip(showEntitlements, { showEntitlements = true }, label = { Text("Khoản được nhận") })
        }
        Box(Modifier.weight(1f)) {
            if (showEntitlements) StoreEntitlementsScreen(entitlements.state, entitlements::status, entitlements::period, entitlements::refresh)
            else revenue()
        }
    }
}
