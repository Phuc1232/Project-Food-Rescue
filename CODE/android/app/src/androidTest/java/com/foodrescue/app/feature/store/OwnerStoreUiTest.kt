package com.foodrescue.app.feature.store

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.dashboard.owner.OwnerRoute
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.common.LocationSource
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import com.foodrescue.app.feature.store.data.LocalPayoutBanks
import java.io.File

class OwnerStoreUiTest {
    @get:Rule val compose = createComposeRule()
    private val profile = OwnerStoreProfile("Tiệm Bánh An Nhiên", "Tiệm bánh", "Nguyễn An", "0901234567",
        "12 Lê Lợi", "Phường Bến Thành", "Bánh tươi mỗi ngày.", location = GeoPoint(10.7721, 106.6956), district = "Quận 1")
    private val locationSource = object : LocationSource {
        override fun isEnabled() = false
        override suspend fun currentPoint(): GeoPoint? = null
    }
    private val bank = StorePayoutAccount("Vietcombank", "NGUYEN AN", "0123456789")
    private class MemoryStore(var value: OwnerStore, var failWrites: Boolean = false) : OwnerStoreRepository {
        override suspend fun load() = value
        private fun save(updated: OwnerStore): OwnerStore { check(!failWrites); value = updated; return value }
        override suspend fun saveDraft(profile: OwnerStoreProfile) = save(value.copy(profile = profile))
        override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = save(value.submit(profile, 123L))
        override suspend fun updateProfile(profile: OwnerStoreProfile) = save(value.updateProfile(profile))
        override suspend fun updatePayout(payout: StorePayoutAccount) = save(value.updatePayout(payout, LocalPayoutBanks.all))
    }
    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "owner-" + name + ".png").outputStream().use {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    private fun fill(label: String, value: String) {
        compose.onNodeWithContentDescription(label).performScrollTo().performTextReplacement(value)
    }

    @Test fun registrationValidatesStepsRequiresConsentAndRemainsPending() {
        val repository = MemoryStore(OwnerStore())
        val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            StoreProfileFormScreen(vm.state, "partner@example.com", true, vm::edit, vm::accept, vm::nextStep, {}, vm::submit, vm::saveDraft,
                onChooseLocation = { vm.selectLocation(profile.location!!) })
        } }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.onNodeWithText(StoreField.NAME.errorText).performScrollTo().assertIsDisplayed()
        fill("Tên cửa hàng", profile.name)
        compose.runOnIdle { assertEquals(profile.name, vm.state.draft.name) }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.waitUntil(5_000) { vm.state.step == 1 }
        fill("Người đại diện", profile.contactName)
        fill("Số điện thoại", profile.phone)
        fill("Số nhà, tên đường", profile.address)
        compose.onNodeWithText("Chọn quận / huyện").performScrollTo().performClick()
        compose.onNodeWithText("Quận 1").performScrollTo().performClick()
        compose.waitUntil(5_000) { vm.state.draft.district == "Quận 1" }
        compose.onNodeWithText("Chọn phường / xã").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Phường Bến Thành").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Phường Bến Thành").performScrollTo().performClick()
        compose.waitUntil(5_000) { vm.state.draft.area == "Phường Bến Thành" }
        compose.onNodeWithText("Chọn vị trí trên bản đồ").performScrollTo().performClick()
        compose.waitUntil(5_000) { vm.state.pinCheck?.result?.status == com.foodrescue.geography.WardPinStatus.MATCH }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.onNodeWithText("Gửi hồ sơ").performClick()
        compose.onNodeWithText("Vui lòng xác nhận thông tin trước khi gửi.").assertIsDisplayed()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Gửi hồ sơ").performClick()
        compose.waitUntil(5_000) { vm.state.saved == StoreSaved.APPLICATION }
        assertEquals(StoreReviewStatus.PENDING, repository.value.status)
        assertEquals(profile.name, repository.value.profile.name)
        assertEquals("Quận 1", repository.value.profile.district)
    }

    @Test fun pendingAccountCannotOpenOwnerNavigation() {
        val vm = StoreManagementViewModel(SavedStateHandle(), MemoryStore(OwnerStore(profile, StoreReviewStatus.PENDING, 123L)))
        compose.setContent { FoodRescueTheme { OwnerRoute("partner@example.com", vm, {}, {}, locationSource) } }
        compose.onNodeWithText("Hồ sơ đang được xét duyệt").assertIsDisplayed()
        compose.onNodeWithText("Hộp bán").assertDoesNotExist()
        compose.onNodeWithText("Chỉnh sửa thông tin").assertDoesNotExist()
        capture("pending")
    }

    @Test fun addressStepKeepsDraftWithoutPinAndRequiresLocationBeforeReview() {
        val repository = MemoryStore(OwnerStore(profile.copy(location = null)))
        val vm = StoreManagementViewModel(SavedStateHandle(), repository)
        compose.setContent { FoodRescueTheme { OwnerRoute("partner@example.com", vm, {}, {}, locationSource) } }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.onNodeWithText("Gửi hồ sơ").assertDoesNotExist()
        compose.onNodeWithText(StoreField.LOCATION.errorText).performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, vm.state.step)
            assertEquals(profile.address, vm.state.draft.address)
            assertEquals(StoreReviewStatus.DRAFT, repository.value.status)
        }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.onNodeWithText("Lưu nháp và quay lại").performClick()
        compose.runOnIdle { assertEquals(profile.copy(location = null), repository.value.profile) }
    }

    @Test fun reviewLetsOwnerInspectAndEditPinWhileKeepingAttachmentsAndForm() {
        val vm = StoreManagementViewModel(SavedStateHandle(), MemoryStore(OwnerStore(profile)))
        compose.setContent { FoodRescueTheme { OwnerRoute("partner@example.com", vm, {}, {}, locationSource) } }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.runOnIdle { vm.attachDocument("FOOD_SAFETY", "content://example/certificate") }
        compose.waitUntil(5_000) { vm.state.pinCheck?.result?.status == com.foodrescue.geography.WardPinStatus.MATCH }
        compose.onNodeWithText("Tiếp tục").performClick()
        compose.waitUntil(5_000) { vm.state.step == 2 }
        compose.onNodeWithContentDescription("Bản đồ vị trí cửa hàng đã ghim").assertExists()
        compose.onNodeWithText("Sửa vị trí").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Quay lại hồ sơ").performClick()
        compose.onNodeWithText("Kiểm tra hồ sơ").assertExists()
        compose.runOnIdle {
            assertEquals(profile, vm.state.draft)
            assertEquals("content://example/certificate", vm.state.documents["FOOD_SAFETY"])
        }
    }

    @Test fun temporarilyApprovedRegistrationOpensOverviewAndSurvivesRepositoryRecreation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "approval_qa_${java.util.UUID.randomUUID()}_"
        val preferences = mutableSetOf<String>()
        val context = object : android.content.ContextWrapper(base) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
                preferences += prefix + name
                return base.getSharedPreferences(prefix + name, mode)
            }
        }
        val email = "new-partner@example.com"
        val repository = com.foodrescue.app.feature.store.data.LocalOwnerStoreRepository(context, email,
            autoApproveSubmittedApplications = true)
        try {
            kotlinx.coroutines.runBlocking { repository.saveDraft(profile) }
            val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
            compose.setContent { FoodRescueTheme { OwnerRoute(email, vm, {}, {}, locationSource) } }
            compose.waitUntil(5_000) { !vm.state.loading }
            compose.waitUntil(5_000) { vm.state.pinCheck?.result?.status == com.foodrescue.geography.WardPinStatus.MATCH }
            compose.onNodeWithText("Tiếp tục").performClick()
            compose.onNodeWithText("Tiếp tục").performClick()
            compose.onNodeWithText("Gửi hồ sơ").performClick()
            compose.onNodeWithText("Vui lòng xác nhận thông tin trước khi gửi.").assertIsDisplayed()
            compose.onNode(isToggleable()).performScrollTo().performClick()
            compose.onNodeWithText("Gửi hồ sơ").performClick()
            compose.waitUntil(5_000) { vm.state.store?.status == StoreReviewStatus.APPROVED }
            compose.onNode(hasText("Tổng quan") and isSelectable()).assertIsSelected()
            compose.onNodeWithText("Hồ sơ đang được xét duyệt").assertDoesNotExist()
            capture("auto-approved-overview")
            val restored = kotlinx.coroutines.runBlocking {
                com.foodrescue.app.feature.store.data.LocalOwnerStoreRepository(context, email).load()
            }
            assertEquals(StoreReviewStatus.APPROVED, restored.status)
            assertEquals(profile, restored.profile)
        } finally { preferences.forEach { base.deleteSharedPreferences(it) } }
    }

    @Test fun approvedShellShowsFiveTabsAndProfileEdit() {
        val vm = StoreManagementViewModel(SavedStateHandle(), MemoryStore(OwnerStore(profile, StoreReviewStatus.APPROVED, payout = bank)))
        compose.setContent { FoodRescueTheme { OwnerRoute("owner@example.com", vm, {}, {}, locationSource) } }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onNode(hasText("Tổng quan") and isSelectable()).assertIsSelected()
        capture("overview")
        listOf("Hộp bán", "Đơn hàng", "Doanh thu", "Cửa hàng").forEach {
            compose.onNode(hasText(it) and isSelectable()).performClick().assertIsSelected()
        }
        capture("store")
        compose.onNodeWithText("Thông tin cửa hàng").performScrollTo().performClick()
        compose.onNodeWithText("Chỉnh sửa thông tin").performClick()
        fill("Tên cửa hàng", "Tiệm Bánh An Nhiên Mới")
        compose.onNodeWithText("Lưu thay đổi").performClick()
        compose.onNodeWithText("Tiệm Bánh An Nhiên Mới").assertIsDisplayed()
        capture("profile")
    }

    @Test fun payoutSavesWithOneTapAndPreservesLeadingZero() {
        val repository = MemoryStore(OwnerStore(profile, StoreReviewStatus.APPROVED))
        val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            StorePayoutScreen(vm.state, vm::editPayout, {}, vm::savePayout)
        } }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onNodeWithText("Lưu tài khoản").performClick()
        compose.onNodeWithText("Chọn ngân hàng nhận tiền.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Chọn ngân hàng").performClick()
        compose.onNodeWithText("Vietcombank").performClick()
        fill("Tên chủ tài khoản", "nguyen an")
        fill("Số tài khoản", "0123456789")
        compose.onNodeWithText("Lưu tài khoản").performClick()
        compose.waitUntil(5_000) { repository.value.payout != null }
        assertEquals("0123456789", repository.value.payout?.number)
        assertEquals("NGUYEN AN", repository.value.payout?.holder)
    }

    @Test fun savedNumberIsVisibleAndOnlyTypedDigitsCanReplaceIt() {
        val repository = MemoryStore(OwnerStore(profile, StoreReviewStatus.APPROVED, payout = bank.copy(number = "******6789")))
        val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            StorePayoutScreen(vm.state, vm::editPayout, {}, vm::savePayout)
        } }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onNodeWithText("Đã lưu · •••• 6789", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Đã lưu tài khoản").assertIsNotEnabled()
        fill("Tên chủ tài khoản", "CHU MOI")
        compose.onNodeWithText("Lưu tài khoản").performClick()
        compose.runOnIdle {
            assertTrue(PayoutField.NUMBER in vm.state.payoutErrors)
            assertEquals("******6789", repository.value.payout?.number)
        }
        fill("Số tài khoản", "0011223344")
        compose.onNodeWithText("Lưu tài khoản").performClick()
        compose.waitUntil(5_000) { repository.value.payout?.number == "0011223344" }
        compose.onNodeWithText("Đã lưu · •••• 3344", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Đã lưu tài khoản").assertIsNotEnabled()
    }

    @Test fun bankSearchSupportsNewBankSelectionAndDismissWithoutChangingAccount() {
        val repository = MemoryStore(OwnerStore(profile, StoreReviewStatus.APPROVED, payout = bank))
        val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            StorePayoutScreen(vm.state, vm::editPayout, {}, vm::savePayout)
        } }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onAllNodesWithText("Vietcombank").onLast().performScrollTo().performClick()
        compose.onNodeWithText("Tìm ngân hàng").performTextInput("vcbneo")
        compose.onNodeWithText("VCBNeo").performClick()
        assertEquals("VCBNeo", vm.state.payoutDraft.bank)
        assertEquals(bank, repository.value.payout)
        compose.onNodeWithText("VCBNeo").performClick()
        compose.onNodeWithText("Tìm ngân hàng").performTextInput("khongtontai123")
        compose.onNodeWithText("Tìm ngân hàng").performImeAction()
        compose.onNodeWithText("Không tìm thấy ngân hàng").assertIsDisplayed()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Đóng danh sách ngân hàng").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Đóng danh sách ngân hàng").performClick()
        assertEquals("VCBNeo", vm.state.payoutDraft.bank)
        assertEquals(bank, repository.value.payout)
    }

    @Test fun failedProfileSaveKeepsDraftAndExistingStore() {
        val repository = MemoryStore(OwnerStore(profile, StoreReviewStatus.APPROVED), true)
        val vm = StoreManagementViewModel(SavedStateHandle(), repository, LocalPayoutBanks.all)
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            StoreProfileFormScreen(vm.state, "owner@example.com", false, vm::edit, vm::accept, vm::nextStep, {}, vm::saveProfile, vm::saveDraft)
        } }
        compose.waitUntil(5_000) { !vm.state.loading }
        fill("Tên cửa hàng", "Tên chưa được lưu")
        compose.onNodeWithText("Lưu thay đổi").performClick()
        compose.waitUntil(5_000) { vm.state.error != null }
        compose.onNodeWithText("Chưa lưu được thông tin. Nội dung của bạn vẫn được giữ lại, vui lòng thử lại.").performScrollTo().assertIsDisplayed()
        assertEquals("Tên chưa được lưu", vm.state.draft.name)
        assertEquals(profile, repository.value.profile)
        capture("save-failure")
    }

    @Test fun savedFormSurvivesViewModelRecreationAndDiscardClearsIt() {
        val repository = MemoryStore(OwnerStore())
        val saved = SavedStateHandle()
        val first = StoreManagementViewModel(saved, repository)
        compose.setContent { FoodRescueTheme { LaunchedEffect(Unit) { first.load() } } }
        compose.waitUntil(5_000) { !first.state.loading }
        compose.runOnIdle { first.edit(StoreField.NAME, "Bản nháp đang nhập"); first.nextStep() }
        val restored = StoreManagementViewModel(saved, repository)
        compose.runOnIdle { restored.load() }
        compose.waitUntil(5_000) { !restored.state.loading }
        assertEquals("Bản nháp đang nhập", restored.state.draft.name)
        assertEquals(1, restored.state.step)
        compose.runOnIdle { restored.clearTransient() }
        assertEquals("", restored.state.draft.name)
        assertEquals(0, restored.state.step)
        assertTrue(saved.keys().isEmpty())
    }
}
