package com.foodrescue.app.feature.surprisebox

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.surprisebox.domain.*
import com.foodrescue.app.feature.surprisebox.presentation.*
import com.foodrescue.app.feature.menu.domain.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class OwnerBoxesUiTest {
    @get:Rule val compose = createComposeRule()
    private val now = System.currentTimeMillis()
    private class MemoryMenu : MenuRepository {
        var fail = false
        var pending: CompletableDeferred<StoreMenu>? = null
        var value = StoreMenu(listOf(
            MenuItem("bread", "Bánh bơ", MenuCategory.BAKERY, MenuUnit.PIECE, 35000, "", MenuStatus.ACTIVE, null, 0, 0),
            MenuItem("tea", "Trà đào", MenuCategory.DRINK, MenuUnit.CUP, 25000, "", MenuStatus.ACTIVE, null, 0, 0),
            MenuItem("old", "Món ngừng bán", MenuCategory.BAKERY, MenuUnit.PIECE, 10000, "", MenuStatus.INACTIVE, null, 0, 0)))
        override suspend fun load(): StoreMenu { check(!fail); return pending?.await() ?: value }
        override suspend fun save(draft: MenuDraft): StoreMenu = error("Calculator must not write menu")
        override suspend fun setStatus(id: String, status: MenuStatus): StoreMenu = error("Calculator must not write menu")
        override suspend fun addDocument(asset: MenuAsset): StoreMenu = error("Calculator must not write menu")
        override suspend fun removeDocument(id: String): StoreMenu = error("Calculator must not write menu")
    }
    private val menu = MemoryMenu()
    private val template = BoxTemplate("bread", "Hộp bánh cuối ngày", BoxCategory.BAKERY, "Bánh tươi tuyển chọn trong ngày", "Sữa, trứng và lúa mì", 120000, 49000)
    private val batch get() = SaleBatch("sale", template, 12, now - 60_000, now + 3_600_000, now + 3_600_000, now + 7_200_000, BatchControl.PUBLISHED, 2, 3)
    private inner class MemoryBoxes(var value: OwnerBoxCatalog = OwnerBoxCatalog(listOf(template))) : OwnerBoxRepository {
        var fail = false
        override suspend fun load() = value
        override suspend fun saveTemplate(draft: BoxTemplateDraft): OwnerBoxCatalog {
            check(!fail); value = value.saveTemplate(draft, "new-template"); return value
        }
        override suspend fun saveBatch(draft: SaleBatchDraft): OwnerBoxCatalog {
            check(!fail); value = value.saveBatch(draft, now, "new-batch"); return value
        }
        override suspend fun operate(id: String, action: BatchAction): OwnerBoxCatalog {
            check(!fail); value = value.operate(id, action, now); return value
        }
        override suspend fun setTemplateActive(id: String, active: Boolean): OwnerBoxCatalog {
            check(!fail); value = value.copy(templates = value.templates.map { if (it.id == id) it.copy(active = active) else it }); return value
        }
    }
    private fun open(vm: OwnerBoxesViewModel) {
        compose.setContent { FoodRescueTheme { OwnerBoxesRoute("Tiệm Bánh An Nhiên", vm, {}, {}) } }
        compose.waitUntil(5_000) { !vm.state.loading && !vm.state.busy }
    }
    private fun shot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "boxes-$name.png").outputStream().use {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun menuValueEntryIsAvailableInTemplateForm() {
        val vm = OwnerBoxesViewModel(SavedStateHandle(), MemoryBoxes(), menu) { now }; open(vm)
        compose.runOnIdle { vm.beginTemplate() }
        compose.onNodeWithText("Tính từ menu").performScrollTo().assertIsDisplayed()
    }

    @Test fun draftWithNoAvailableStockOpensPackingAndExpiredDraftOpensEditor() {
        val draft = batch.copy(control = BatchControl.DRAFT, held = 0, sold = 0, availableBoxes = 0)
        val repo = MemoryBoxes(OwnerBoxCatalog(listOf(template), listOf(draft)))
        var clock = now
        var packedBatch: String? = null
        val vm = OwnerBoxesViewModel(SavedStateHandle(), repo, menu) { clock }
        compose.setContent { FoodRescueTheme { OwnerBoxesRoute("Tiệm", vm, {}, {}, onPack = { packedBatch = it }) } }
        compose.waitUntil { !vm.state.loading }
        compose.runOnIdle { vm.openBatch(draft.id) }
        compose.onNodeWithText("Đóng gói hộp đầu tiên").performClick()
        assertEquals(draft.id, packedBatch)
        compose.runOnIdle {
            repo.value = repo.value.copy(batches = listOf(draft.copy(packed = 1, eligible = 1, availableBoxes = 1)))
            vm.load()
        }
        compose.waitUntil { !vm.state.busy }
        compose.onNodeWithText("Mở bán").performClick()
        compose.onNodeWithText("Xác nhận").assertIsDisplayed()
        compose.onNodeWithText("Để sau").performClick()
        compose.runOnIdle { clock = draft.salesEnd; vm.refreshTime() }
        compose.onNodeWithText("Chỉnh sửa lịch").performClick()
        compose.onNodeWithText("Lưu đợt bán").assertIsDisplayed()
    }

    @Test fun createBatchValidateSavePublishPauseAndEnd() {
        val repo = MemoryBoxes(); val vm = OwnerBoxesViewModel(SavedStateHandle(), repo, menu) { now }; open(vm)
        compose.onNodeWithText("Tạo đợt bán").performScrollTo().performClick()
        compose.onNodeWithText("Lưu đợt bán").performClick()
        assertTrue(BoxField.QUANTITY in vm.state.fields)
        compose.onNodeWithContentDescription("Số hộp dự kiến").performScrollTo().performTextReplacement("12")
        compose.onNodeWithText("Lưu đợt bán").performClick()
        compose.waitUntil(5_000) { vm.state.page == OwnerBoxPage.BATCH_DETAIL }
        compose.onNodeWithText("Lên lịch mở bán").performClick()
        compose.onNodeWithText("Xác nhận").performClick()
        compose.waitUntil(5_000) { vm.state.selected?.control == BatchControl.PUBLISHED && !vm.state.busy }
        compose.onNodeWithText("Tạm dừng").performClick()
        compose.onNodeWithText("Xác nhận").performClick()
        compose.waitUntil(5_000) { vm.state.selected?.control == BatchControl.PAUSED && !vm.state.busy }
        compose.onNodeWithText("Tiếp tục bán").performClick()
        compose.onNodeWithText("Xác nhận").performClick()
        compose.waitUntil(5_000) { vm.state.selected?.control == BatchControl.PUBLISHED && !vm.state.busy }
        compose.onNodeWithText("Kết thúc đợt bán").performScrollTo().assertIsEnabled()
        shot("before-end")
        compose.onNodeWithText("Kết thúc đợt bán").performClick()
        compose.runOnIdle { assertEquals("End button should request confirmation", BatchAction.END, vm.state.pendingAction) }
        compose.onNodeWithText("Xác nhận").performClick()
        compose.waitUntil(5_000) { vm.state.selected?.control == BatchControl.ENDED }
        assertEquals(12, repo.value.batches.single().quantity)
        compose.onNodeWithText("Chỉnh sửa đợt bán").assertDoesNotExist()
    }
    @Test fun templateSaveFailureKeepsDraftAndRetryDoesNotDuplicate() {
        val repo = MemoryBoxes().apply { fail = true }
        val vm = OwnerBoxesViewModel(SavedStateHandle(), repo, menu) { now }; open(vm)
        compose.runOnIdle { vm.beginTemplate(); vm.editTemplate(BoxTemplateDraft(name = "Hộp bánh ngọt", description = "Bánh tươi trong ngày",
            allergens = "Sữa và trứng", minimumValue = "100000", price = "39000")) }
        compose.onNodeWithText("Lưu mẫu hộp").performClick()
        compose.waitUntil(5_000) { vm.state.error != null }
        assertEquals("Hộp bánh ngọt", vm.state.templateDraft.name)
        assertEquals(1, repo.value.templates.size)
        compose.runOnIdle { repo.fail = false }
        compose.onNodeWithText("Lưu mẫu hộp").performClick()
        compose.waitUntil(5_000) { vm.state.page == OwnerBoxPage.LIST }
        assertEquals(2, repo.value.templates.size)
    }
    @Test fun unsavedBatchRequiresConfirmationAndSavedHandleRestoresIt() {
        val repo = MemoryBoxes(); val handle = SavedStateHandle()
        val vm = OwnerBoxesViewModel(handle, repo, menu) { now }; open(vm)
        compose.runOnIdle { vm.beginBatch(); vm.editBatch(vm.state.batchDraft.copy(quantity = "17")) }
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithText("Tiếp tục chỉnh sửa").performClick()
        compose.runOnIdle {
            val copied = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
            val restored = OwnerBoxesViewModel(copied, repo, menu) { now }
            assertEquals(OwnerBoxPage.BATCH_EDIT, restored.state.page)
            assertEquals("17", restored.state.batchDraft.quantity)
            assertTrue(restored.state.dirty)
        }
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithText("Bỏ thay đổi").performClick()
        assertEquals(OwnerBoxPage.LIST, vm.state.page)
        assertTrue(repo.value.batches.isEmpty())
    }
    @Test fun elapsedTimeEndsSaleWithoutInventingOrdersAndShowsStockBreakdown() {
        val repo = MemoryBoxes(OwnerBoxCatalog(listOf(template), listOf(batch)))
        var clock = now
        val vm = OwnerBoxesViewModel(SavedStateHandle(), repo, menu) { clock }; open(vm)
        compose.runOnIdle { vm.openBatch("sale") }
        compose.onNodeWithText("Còn lại").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Đang giữ").assertIsDisplayed()
        assertEquals(7, vm.state.selected?.remaining)
        shot("detail")
        compose.runOnIdle { clock = now + 3_600_000; vm.refreshTime() }
        compose.onNodeWithText("Tạm dừng").assertDoesNotExist()
        assertEquals(3, vm.state.selected?.sold)
    }
    @Test fun filterAndMenuNavigationUseVisibleCallbacks() {
        val state = OwnerBoxesUiState(catalog = OwnerBoxCatalog(listOf(template), listOf(batch)), loading = false, now = now)
        var menuOpened = false
        compose.setContent { FoodRescueTheme { OwnerBoxesScreen("Tiệm Bánh An Nhiên", state, {}, {}, {}, {}, {}, {}, {}, {}, { menuOpened = true }) } }
        shot("catalog")
        compose.onNodeWithText("Menu nội bộ").performScrollTo().performClick()
        assertTrue(menuOpened)
    }

    private fun calculator(vm: OwnerBoxesViewModel) {
        compose.runOnIdle { vm.beginTemplate(template) }
        compose.onNodeWithText("Tính từ menu").performScrollTo().performClick()
        compose.waitUntil(5_000) { !vm.state.calculator.loading }
    }
    private fun selectMenuItem(name: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Chọn $name"))
        compose.onNodeWithContentDescription("Chọn $name").performClick()
    }

    @Test fun calculatorAppliesMenuTotalOnlyAfterConfirmationAndKeepsSellingPrice() {
        val repo = MemoryBoxes(); val vm = OwnerBoxesViewModel(SavedStateHandle(), repo, menu) { now }; open(vm); calculator(vm)
        compose.onNodeWithText("Áp dụng giá trị").assertIsNotEnabled()
        compose.onNodeWithText("Món ngừng bán").assertDoesNotExist()
        selectMenuItem("Bánh bơ")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Số lượng · Bánh bơ"))
        compose.onNodeWithContentDescription("Số lượng · Bánh bơ").performTextReplacement("2")
        selectMenuItem("Trà đào")
        compose.runOnIdle {
            assertEquals(95000L, vm.state.calculator.estimate.total)
            assertEquals("120000", vm.state.templateDraft.minimumValue)
        }
        shot("calculator")
        compose.onNodeWithText("Áp dụng giá trị").performClick()
        compose.waitUntil(5_000) { vm.state.page == OwnerBoxPage.TEMPLATE_EDIT }
        assertEquals("95000", vm.state.templateDraft.minimumValue)
        assertEquals("49000", vm.state.templateDraft.price)
        assertEquals(120000L, repo.value.templates.single().minimumValue)
    }

    @Test fun calculatorBackKeepsOriginalValueAndSelectionRestoresWithoutLeakingToNextTemplate() {
        val handle = SavedStateHandle(); val repo = MemoryBoxes()
        val vm = OwnerBoxesViewModel(handle, repo, menu) { now }; open(vm); calculator(vm)
        selectMenuItem("Bánh bơ")
        compose.runOnIdle {
            val copy = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
            val restored = OwnerBoxesViewModel(copy, repo, menu) { now }
            assertEquals(OwnerBoxPage.VALUE_CALCULATOR, restored.state.page)
            assertEquals("1", restored.state.calculator.quantities["bread"])
            assertEquals("120000", restored.state.templateDraft.minimumValue)
        }
        compose.onNodeWithContentDescription("Quay lại").performClick()
        assertEquals(OwnerBoxPage.TEMPLATE_EDIT, vm.state.page)
        assertEquals("120000", vm.state.templateDraft.minimumValue)
        compose.runOnIdle { vm.beginTemplate() }
        assertTrue(vm.state.calculator.quantities.isEmpty())
    }

    @Test fun changedMenuPriceRequiresReviewBeforeApplyAndInactiveSelectionCannotApply() {
        val vm = OwnerBoxesViewModel(SavedStateHandle(), MemoryBoxes(), menu) { now }; open(vm); calculator(vm)
        selectMenuItem("Bánh bơ")
        compose.runOnIdle { menu.value = menu.value.copy(items = menu.value.items.map { if (it.id == "bread") it.copy(price = 40000) else it }) }
        compose.onNodeWithText("Áp dụng giá trị").performClick()
        compose.waitUntil(5_000) { !vm.state.calculator.loading }
        assertEquals(OwnerBoxPage.VALUE_CALCULATOR, vm.state.page)
        assertEquals(40000L, vm.state.calculator.estimate.total)
        assertEquals("120000", vm.state.templateDraft.minimumValue)
        assertNotNull(vm.state.calculator.notice)
        compose.runOnIdle { menu.value = menu.value.copy(items = menu.value.items.map { if (it.id == "bread") it.copy(status = MenuStatus.INACTIVE) else it }) }
        compose.onNodeWithText("Áp dụng giá trị").performClick()
        compose.waitUntil(5_000) { !vm.state.calculator.loading }
        compose.onNodeWithText("Áp dụng giá trị").assertIsNotEnabled()
        assertEquals("120000", vm.state.templateDraft.minimumValue)
    }

    @Test fun calculatorLoadFailureRetriesAndEmptyMenuCannotApply() {
        menu.fail = true
        val vm = OwnerBoxesViewModel(SavedStateHandle(), MemoryBoxes(), menu) { now }; open(vm); calculator(vm)
        compose.onNodeWithText("Áp dụng giá trị").assertIsNotEnabled()
        compose.runOnIdle { menu.fail = false; menu.value = StoreMenu() }
        compose.onNodeWithText("Thử lại").performClick()
        compose.waitUntil(5_000) { !vm.state.calculator.loading && vm.state.calculator.error == null }
        compose.onNodeWithText("Chưa có món đang kinh doanh").assertIsDisplayed()
        compose.onNodeWithText("Áp dụng giá trị").assertIsNotEnabled()
    }

    @Test fun leavingDuringMenuLoadCannotApplyOrReopenCalculator() {
        val vm = OwnerBoxesViewModel(SavedStateHandle(), MemoryBoxes(), menu) { now }; open(vm)
        val pending = CompletableDeferred<StoreMenu>()
        compose.runOnIdle { menu.pending = pending; vm.beginTemplate(template); vm.openValueCalculator() }
        compose.onNodeWithText("Đang tải menu…").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.runOnIdle { pending.complete(menu.value) }
        compose.waitForIdle()
        assertEquals(OwnerBoxPage.TEMPLATE_EDIT, vm.state.page)
        assertEquals("120000", vm.state.templateDraft.minimumValue)
    }
}
