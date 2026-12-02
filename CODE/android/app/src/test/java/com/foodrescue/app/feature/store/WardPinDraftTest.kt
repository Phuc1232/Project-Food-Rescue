package com.foodrescue.app.feature.store

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.StoreManagementViewModel
import com.foodrescue.geography.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WardPinDraftTest {
    private val main = StandardTestDispatcher()
    @Before fun start() = Dispatchers.setMain(main)
    @After fun stop() = Dispatchers.resetMain()
    private val point = GeoPoint(10.7947, 106.7218)
    private val profile = OwnerStoreProfile("Bếp A", "Tiệm bánh", "Chủ Bếp", "0901234567",
        "12 Nguyễn Hữu Cảnh", "Phường Thạnh Mỹ Tây", location = point, district = "Bình Thạnh")

    private fun repository(check: suspend (String, GeoPoint) -> WardPinResult) = object : OwnerStoreRepository {
        override suspend fun load() = OwnerStore(profile)
        override suspend fun checkPin(wardCode: String, point: GeoPoint) = check(wardCode, point)
        override suspend fun saveDraft(profile: OwnerStoreProfile) = OwnerStore(profile)
        override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = error("Unexpected submit")
        override suspend fun updateProfile(profile: OwnerStoreProfile) = error("Unexpected update")
        override suspend fun updatePayout(payout: StorePayoutAccount) = error("Unexpected update")
    }

    @Test fun lateMatchCannotEnablePinAfterChangingWard() = runTest(main) {
        val first = CompletableDeferred<Unit>()
        val repo = repository { code, pin ->
            if (code == "26956") withContext(NonCancellable) { first.await() }
            WardBoundaries.checkPin(code, pin.latitude, pin.longitude)
        }
        val vm = StoreManagementViewModel(SavedStateHandle(), repo)
        vm.load()
        advanceUntilIdle()
        vm.edit(StoreField.ADDRESS, "Lối phụ phía sau cửa hàng")
        vm.edit(StoreField.AREA, "Phường Gia Định")
        advanceUntilIdle()
        first.complete(Unit)
        advanceUntilIdle()
        assertEquals(point, vm.state.draft.location)
        assertEquals(WardPinStatus.MISMATCH, vm.state.pinCheck?.result?.status)
        assertTrue(vm.state.pinCheck!!.message.contains("Phường Gia Định"))
        vm.nextStep()
        vm.nextStep()
        assertEquals(1, vm.state.step)
    }

    @Test fun failedLookupRetainsCandidateAndRetryVerifiesBeforeReview() = runTest(main) {
        var available = false
        val repo = repository { code, pin ->
            check(available)
            WardBoundaries.checkPin(code, pin.latitude, pin.longitude)
        }
        val saved = SavedStateHandle()
        val vm = StoreManagementViewModel(saved, repo)
        val entrance = GeoPoint(10.795, 106.7221)
        vm.load()
        advanceUntilIdle()
        vm.previewLocation(entrance)
        advanceUntilIdle()
        assertEquals(WardPinStatus.UNKNOWN, vm.state.pinCheck?.result?.status)
        val restored = StoreManagementViewModel(saved, repo)
        restored.load()
        advanceUntilIdle()
        assertEquals(entrance, restored.state.draft.location)
        available = true
        restored.retryPin()
        advanceUntilIdle()
        assertEquals(WardPinStatus.MATCH, restored.state.pinCheck?.result?.status)
        restored.nextStep()
        restored.nextStep()
        assertEquals(1, restored.state.step)
        restored.selectLocation(entrance)
        restored.nextStep()
        assertEquals(2, restored.state.step)
    }
}
