package com.foodrescue.app.feature.menu

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.menu.domain.*
import com.foodrescue.app.feature.menu.presentation.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class MenuUiTest {
    @get:Rule val compose = createComposeRule()
    private val dish = MenuItem("bread", "Bánh mì bơ tỏi", MenuCategory.BAKERY, MenuUnit.PIECE, 25_000L,
        "Bánh nướng giòn, phủ bơ tỏi và lá thơm.", MenuStatus.ACTIVE, null, 1234, 5678)
    private class MemoryMenu(var value: StoreMenu = StoreMenu()) : MenuRepository {
        var fail = false
        var loadGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        override suspend fun load(): StoreMenu { loadGate?.await(); return value }
        override suspend fun save(draft: MenuDraft): StoreMenu {
            check(!fail)
            val errors = draft.validationErrors(value.items)
            if (errors.isNotEmpty()) throw MenuValidationException(errors)
            val item = MenuItem(draft.id ?: "new", draft.name, draft.category, draft.unit, draft.price.toLong(), draft.description, draft.status, draft.photo, 1234, 5678)
            value = value.copy(items = value.items.filterNot { it.id == item.id } + item); return value
        }
        override suspend fun setStatus(id: String, status: MenuStatus): StoreMenu {
            check(!fail); value = value.copy(items = value.items.map { if (it.id == id) it.copy(status = status) else it }); return value
        }
        override suspend fun addDocument(asset: MenuAsset): StoreMenu { check(!fail); value = value.copy(documents = value.documents + asset); return value }
        override suspend fun removeDocument(id: String): StoreMenu { check(!fail); value = value.copy(documents = value.documents.filterNot { it.id == id }); return value }
    }
    private class Assets : MenuAssetStore {
        val removed = mutableSetOf<String>()
        override suspend fun import(sourceUri: String, allowPdf: Boolean) = MenuAsset("picked", "Ảnh món.png", "image/png", 100, "", "")
        override suspend fun remove(asset: MenuAsset) { removed += asset.id }
        override suspend fun prune(retainedIds: Set<String>) = Unit
    }
    private fun open(vm: MenuViewModel) {
        compose.setContent { FoodRescueTheme { MenuRoute("Tiệm Bánh An Nhiên", vm, {}) } }
        compose.waitUntil(5_000) { !vm.state.loading && !vm.state.busy }
    }
    private fun fill(label: String, text: String) = compose.onNodeWithContentDescription(label).performScrollTo().performTextReplacement(text)
    private fun shot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "menu-$name.png").outputStream().use {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun createValidatesThenSavesAndEditKeepsIdentity() {
        val repo = MemoryMenu(); val vm = MenuViewModel(SavedStateHandle(), repo, Assets()); open(vm)
        compose.onNodeWithText("Thêm món").performClick()
        compose.onNodeWithText("Lưu món").performClick()
        compose.onNodeWithText("Nhập tên món từ 2 đến 100 ký tự.").performScrollTo().assertIsDisplayed()
        fill("Tên món", "Bánh mì bơ tỏi"); fill("Giá niêm yết (đ)", "25000")
        compose.onNodeWithText("Lưu món").performClick()
        compose.waitUntil(5_000) { vm.state.page == MenuPage.DETAIL }
        assertEquals(25_000L, repo.value.items.single().price)
        compose.onNodeWithText("Chỉnh sửa món").performClick()
        fill("Giá niêm yết (đ)", "29000")
        compose.onNodeWithText("Lưu món").performClick()
        compose.waitUntil(5_000) { vm.state.page == MenuPage.DETAIL }
        assertEquals("new", repo.value.items.single().id)
        assertEquals(29_000L, repo.value.items.single().price)
        shot("detail")
    }

    @Test fun unsavedDraftRequiresConfirmationAndDiscardsOnlyNewPhoto() {
        val assets = Assets(); val repo = MemoryMenu(StoreMenu(listOf(dish)))
        val vm = MenuViewModel(SavedStateHandle(), repo, assets); open(vm)
        compose.runOnIdle { vm.openItem(dish.id); vm.beginEdit(dish); vm.editName("Tên chưa lưu"); vm.importPhoto("content://test") }
        compose.waitUntil(5_000) { !vm.state.busy }
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithText("Tiếp tục chỉnh sửa").performClick()
        assertEquals("Tên chưa lưu", vm.state.draft.name)
        compose.onNodeWithContentDescription("Quay lại").performClick()
        compose.onNodeWithText("Bỏ thay đổi").performClick()
        compose.waitUntil(5_000) { "picked" in assets.removed }
        assertEquals(dish, repo.value.items.single())
        assertEquals(MenuPage.DETAIL, vm.state.page)
    }

    @Test fun failedSaveRetainsDraftAndRetryDoesNotDuplicate() {
        val repo = MemoryMenu().apply { fail = true }; val vm = MenuViewModel(SavedStateHandle(), repo, Assets()); open(vm)
        compose.runOnIdle { vm.beginEdit(); vm.editName("Bánh mì"); vm.editPrice("25000") }
        compose.onNodeWithText("Lưu món").performClick()
        compose.waitUntil(5_000) { vm.state.error != null }
        assertEquals("Bánh mì", vm.state.draft.name); assertTrue(repo.value.items.isEmpty())
        compose.runOnIdle { repo.fail = false }
        compose.onNodeWithText("Lưu món").performClick()
        compose.waitUntil(5_000) { vm.state.page == MenuPage.DETAIL }
        assertEquals(1, repo.value.items.size)
    }

    @Test fun stoppingAndRestartingRequiresConfirmationAndPreservesPrice() {
        val repo = MemoryMenu(StoreMenu(listOf(dish))); val vm = MenuViewModel(SavedStateHandle(), repo, Assets()); open(vm)
        compose.runOnIdle { vm.openItem(dish.id) }
        compose.onNodeWithText("Ngừng kinh doanh món").performScrollTo().performClick()
        compose.onNodeWithText("Để sau").performClick()
        assertEquals(MenuStatus.ACTIVE, repo.value.items.single().status)
        compose.onNodeWithText("Ngừng kinh doanh món").performScrollTo().performClick()
        compose.onNodeWithText("Ngừng kinh doanh", substring = false).performClick()
        compose.waitUntil(5_000) { vm.state.statusTarget == null }
        assertEquals(MenuStatus.INACTIVE, repo.value.items.single().status)
        // The transient snackbar temporarily covers this secondary action.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Đã ngừng kinh doanh món").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Kinh doanh lại món").performScrollTo().performClick()
        assertEquals("Restart should open confirmation", dish.id, vm.state.statusTarget)
        compose.onNodeWithText("Mở lại").performClick()
        compose.waitUntil(5_000) { vm.state.statusTarget == null }
        assertEquals(dish.price, repo.value.items.single().price)
        assertEquals(MenuStatus.ACTIVE, repo.value.items.single().status)
    }

    @Test fun pickerResultDuringRestorationIsAppliedAfterLoad() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repo = MemoryMenu().apply { loadGate = gate }
        val saved = SavedStateHandle(mapOf("menu.page" to MenuPage.EDIT.name,
            "menu.draft" to arrayListOf("", "Bánh mì", "BAKERY", "PIECE", "25000", "", "ACTIVE")))
        val vm = MenuViewModel(saved, repo, Assets())
        compose.setContent { FoodRescueTheme { MenuRoute("Cửa hàng", vm, {}) } }
        compose.runOnIdle { vm.importPhoto("content://returned-picker"); gate.complete(Unit) }
        compose.waitUntil(5_000) { !vm.state.loading && !vm.state.busy }
        assertEquals("picked", vm.state.draft.photo?.id)
        assertEquals("Bánh mì", vm.state.draft.name)
        assertTrue(repo.value.items.isEmpty())
    }

    @Test fun filtersCombineAndSavedStateRestoresDraftWithoutWriting() {
        val repo = MemoryMenu(StoreMenu(listOf(dish, dish.copy(id = "tea", name = "Trà đào", category = MenuCategory.DRINK, price = 30_000))))
        val saved = SavedStateHandle(); val vm = MenuViewModel(saved, repo, Assets()); open(vm)
        shot("catalog")
        compose.runOnIdle { vm.search("banh mi"); vm.filterCategory(MenuCategory.BAKERY); vm.filterStatus(MenuStatus.ACTIVE) }
        assertEquals(listOf(dish), vm.state.visibleItems)
        compose.runOnIdle { vm.openItem(dish.id); vm.beginEdit(dish); vm.editPrice("31000"); vm.editDescription("Bản nháp còn giữ") }
        lateinit var restored: MenuViewModel
        compose.runOnIdle { restored = MenuViewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }), repo, Assets()); restored.load() }
        compose.waitUntil(5_000) { !restored.state.loading && !restored.state.busy }
        assertEquals(MenuPage.EDIT, restored.state.page)
        assertEquals("31000", restored.state.draft.price)
        assertEquals("Bản nháp còn giữ", restored.state.draft.description)
        assertEquals(MenuCategory.BAKERY, restored.state.category)
        assertEquals(25_000L, repo.value.items.first().price)
    }

    @Test fun duplicateValidationAndDocumentRemovalLeaveMenuUnchanged() {
        val document = MenuAsset("doc", "Bảng giá.pdf", "application/pdf", 500, "", "", 2)
        val repo = MemoryMenu(StoreMenu(listOf(dish), listOf(document)))
        val vm = MenuViewModel(SavedStateHandle(), repo, Assets()); open(vm)
        compose.runOnIdle { vm.beginEdit(); vm.editName(dish.name); vm.editPrice("25000"); vm.editCategory(dish.category); vm.editUnit(dish.unit); vm.save() }
        assertTrue(MenuField.DUPLICATE in vm.state.errors)
        compose.runOnIdle { vm.discardEdit(); vm.documents() }
        compose.onNodeWithText("Bảng giá.pdf").performScrollTo().assertIsDisplayed()
        shot("documents")
        compose.onNodeWithText("Gỡ tài liệu").performScrollTo().performClick()
        compose.onNodeWithText("Giữ lại").performClick()
        assertEquals(1, repo.value.documents.size)
        compose.runOnIdle { vm.requestRemoveDocument("doc"); vm.removeDocument() }
        compose.waitUntil(5_000) { repo.value.documents.isEmpty() }
        assertEquals(listOf(dish), repo.value.items)
    }
}
