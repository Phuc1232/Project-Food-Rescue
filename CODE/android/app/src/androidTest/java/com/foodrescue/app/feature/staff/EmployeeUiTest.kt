package com.foodrescue.app.feature.staff

import android.graphics.Bitmap
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.staff.domain.*
import com.foodrescue.app.feature.staff.presentation.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class EmployeeUiTest {
    @get:Rule val compose = createComposeRule()
    private var host: View? = null
    private val member = StoreEmployee("a", -1, "Nguyễn Minh Anh", "minhanh@example.com", "0901234567", pickupPermissions,
        EmployeeStatus.ACTIVE, 1, 1_800_000_000_000, 1_800_000_000_000,
        listOf(EmployeeEvent(EmployeeEventType.CREATED, 1_800_000_000_000, pickupPermissions)))
    private class MemoryEmployees(var members: List<StoreEmployee> = emptyList()) : EmployeeRepository {
        var failLoad = false; var failSave = false; var gate: CompletableDeferred<Unit>? = null; var saves = 0
        override suspend fun load(): List<StoreEmployee> { check(!failLoad); return members }
        override suspend fun save(draft: EmployeeDraft): StoreEmployee {
            saves++; gate?.await(); check(!failSave)
            if (members.any { it.email == employeeEmail(draft.email) && it.id != draft.id }) throw EmployeeException(EmployeeIssue.DUPLICATE)
            val member = StoreEmployee(draft.id ?: "new", -1, draft.name.trim(), employeeEmail(draft.email), draft.phone.trim(),
                draft.permissions, EmployeeStatus.ACTIVE, draft.revision + 1, 1_800_000_000_000, 1_800_000_000_000,
                listOf(EmployeeEvent(EmployeeEventType.CREATED, 1_800_000_000_000, draft.permissions)))
            members = members.filterNot { it.id == member.id } + member
            return member
        }
        override suspend fun changeAccess(id: String, revision: Int, status: EmployeeStatus, reason: String): StoreEmployee {
            val updated = members.first { it.id == id }.changeAccess(revision, status, reason, 1_800_000_100_000)
            members = members.map { if (it.id == id) updated else it }; return updated
        }
    }
    private fun open(repo: MemoryEmployees): EmployeeViewModel {
        val vm = EmployeeViewModel(SavedStateHandle(), repo)
        compose.runOnIdle { runBlocking { vm.refresh() } }
        compose.setContent {
            val view = LocalView.current; SideEffect { host = view }
            FoodRescueTheme { EmployeeRoute("Tiệm Bánh An Nhiên", vm, {}) }
        }
        return vm
    }
    private fun ready(vm: EmployeeViewModel, email: String = "new@example.com") = compose.runOnIdle {
        vm.beginCreate(); vm.editName("Trần Gia Bảo"); vm.editEmail(email); vm.next(); vm.preset(pickupPermissions); vm.next()
    }
    private fun shot(name: String, keyboard: Boolean = false) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = if (keyboard) instrumentation.uiAutomation.takeScreenshot() else compose.onRoot().captureToImage().asAndroidBitmap()
        File(instrumentation.targetContext.getExternalFilesDir(null), "owner-employees-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun createFlowRequiresReviewAndPersistsSelectedPermissions() {
        val repo = MemoryEmployees(); val vm = open(repo)
        compose.onNodeWithText("Thêm nhân viên").performClick()
        compose.onNodeWithContentDescription("Họ và tên").performScrollTo().performTextInput("Trần Gia Bảo")
        compose.onNodeWithContentDescription("Email đăng nhập").performScrollTo().performTextInput("bao@example.com")
        Espresso.closeSoftKeyboard()
        compose.onNodeWithText("Tiếp tục chọn quyền").performClick()
        compose.onNodeWithText("Nhận hàng", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Xem lại thông tin").performClick()
        compose.onNodeWithText("Sẵn sàng thêm vào đội ngũ").assertIsDisplayed()
        assertEquals(0, repo.saves)
        compose.onNodeWithText("Tạo tài khoản").performClick()
        compose.waitUntil(5000) { vm.state.page == EmployeePage.DETAIL && !vm.state.busy }
        assertEquals(pickupPermissions, vm.state.selected!!.permissions)
        compose.onNodeWithText("bao@example.com").performScrollTo().assertIsDisplayed()
    }
    @Test fun permissionDependenciesAndPresetsStayConsistent() {
        val vm = open(MemoryEmployees(listOf(member)))
        compose.runOnIdle { vm.open("a"); vm.beginEdit() }
        compose.onNode(hasText("Xem đơn hàng") and isToggleable()).performScrollTo().performClick()
        compose.runOnIdle { assertTrue(vm.state.draft.permissions.isEmpty()) }
        compose.onNode(hasText("Chuẩn bị hộp") and isToggleable()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(setOf(EmployeePermission.VIEW_ORDERS, EmployeePermission.PREPARE_BOXES), vm.state.draft.permissions) }
        compose.onNodeWithText("Vận hành", useUnmergedTree = true).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(operationsPermissions, vm.state.draft.permissions) }
    }
    @Test fun revokeRequiresReasonAndExplicitConfirmationAndCanRestore() {
        val repo = MemoryEmployees(listOf(member)); val vm = open(repo)
        compose.runOnIdle { vm.open("a") }
        compose.onNodeWithText("Thu hồi truy cập").performScrollTo().performClick()
        compose.onNodeWithText("Xác nhận thu hồi").performClick()
        assertEquals(EmployeeStatus.ACTIVE, repo.members.single().status)
        compose.onNodeWithContentDescription("Lý do thu hồi").performTextInput("Nhân viên nghỉ việc")
        Espresso.closeSoftKeyboard()
        compose.onNodeWithText("Xác nhận thu hồi").performClick()
        compose.waitUntil(5000) { vm.state.selected!!.status == EmployeeStatus.REVOKED && !vm.state.busy }
        assertTrue(vm.state.selected!!.effectivePermissions.isEmpty())
        compose.onNodeWithText("Khôi phục truy cập").performClick()
        assertEquals(EmployeeStatus.REVOKED, repo.members.single().status)
        compose.onNodeWithText("Xác nhận khôi phục").performClick()
        compose.waitUntil(5000) { vm.state.selected!!.status == EmployeeStatus.ACTIVE && !vm.state.busy }
        assertEquals(3, vm.state.selected!!.events.size)
    }
    @Test fun searchFilterAndClearKeepRevokedHistoryVisible() {
        val revoked = member.copy(id = "b", name = "Đặng Hoàng Nam", email = "nam@example.com", status = EmployeeStatus.REVOKED)
        val vm = open(MemoryEmployees(listOf(member, revoked)))
        compose.onNodeWithContentDescription("Tìm nhân viên").performScrollTo().performTextInput("dang hoang")
        Espresso.closeSoftKeyboard()
        compose.onNodeWithText("Đặng Hoàng Nam").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { vm.filter(EmployeeFilter.ACTIVE) }
        compose.onNodeWithText("Không có nhân viên phù hợp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Xóa bộ lọc").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, vm.state.visible.size) }
    }
    @Test fun duplicateAndFailedSavePreserveDraftAndBusyGuardBlocksSecondSubmit() {
        val repo = MemoryEmployees(listOf(member)).apply { gate = CompletableDeferred() }
        val vm = open(repo); ready(vm, member.email)
        compose.runOnIdle { vm.save(); vm.save() }
        compose.waitUntil(5000) { repo.saves == 1 }
        compose.runOnIdle { repo.gate!!.complete(Unit) }
        compose.waitUntil(5000) { !vm.state.busy }
        assertEquals(EmployeePage.FORM, vm.state.page)
        assertEquals(member.email, vm.state.draft.email)
        assertNotNull(vm.state.error)
        assertEquals(1, repo.members.size)
        compose.runOnIdle { vm.back {}; vm.back {}; vm.editEmail("another@example.com"); vm.next(); vm.next(); repo.failSave = true; vm.save() }
        compose.waitUntil(5000) { !vm.state.busy }
        assertEquals("another@example.com", vm.state.draft.email)
        assertEquals(1, repo.members.size)
    }
    @Test fun initialLoadFailureCanRetryAndCannotCreateUntilSuccessful() {
        val repo = MemoryEmployees().apply { failLoad = true }; val vm = open(repo)
        compose.onNodeWithText("Thêm nhân viên").assertIsNotEnabled()
        compose.runOnIdle { repo.failLoad = false }
        compose.onNodeWithText("Thử lại").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.loadError == null }
        compose.onNodeWithText("Thêm nhân viên").assertIsEnabled()
        compose.onNodeWithText("Xây dựng đội ngũ đầu tiên").performScrollTo().assertIsDisplayed()
    }
    @Test fun layoutAndRealKeyboardKeepPrimaryActionReachable() {
        val vm = open(MemoryEmployees(listOf(member, member.copy(id = "b", name = "Đặng Hoàng Nam", email = "nam@example.com", permissions = operationsPermissions))))
        compose.onNodeWithText("Đội ngũ cửa hàng").assertIsDisplayed(); shot("list")
        compose.runOnIdle { vm.open("a") }
        compose.onNodeWithText("Hồ sơ nhân viên").assertIsDisplayed(); shot("detail")
        compose.onNodeWithText("Chỉnh sửa hồ sơ và quyền").performClick()
        compose.onNodeWithText("Giao đúng quyền").assertIsDisplayed(); shot("permissions")
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithContentDescription("Họ và tên").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Họ và tên").performTextInput(" Anh")
        compose.waitUntil(5000) { host?.let { ViewCompat.getRootWindowInsets(it)?.isVisible(WindowInsetsCompat.Type.ime()) } == true }
        compose.onNodeWithText("Tiếp tục chọn quyền").assertIsDisplayed()
        val bottom = compose.onNodeWithText("Tiếp tục chọn quyền").fetchSemanticsNode().boundsInWindow.bottom
        val imeTop = host!!.rootView.height - ViewCompat.getRootWindowInsets(host!!)!!.getInsets(WindowInsetsCompat.Type.ime()).bottom
        assertTrue("Footer must remain above IME", bottom <= imeTop + 2)
        shot("keyboard", true)
        Espresso.closeSoftKeyboard()
    }
    @Test fun revokedStaffScreenDoesNotExposeAssignedPermissions() {
        compose.setContent { FoodRescueTheme { StaffAccessScreen(StaffAccessUiState(false, StaffAccess(member.copy(status = EmployeeStatus.REVOKED), "Tiệm Bánh An Nhiên", true)), {}, {}, {}) } }
        compose.onNodeWithText("Quyền truy cập đã thu hồi").assertIsDisplayed()
        compose.onNodeWithText("Bàn giao hộp").assertDoesNotExist()
        compose.onNodeWithText("Đăng xuất").assertIsDisplayed()
    }
}
