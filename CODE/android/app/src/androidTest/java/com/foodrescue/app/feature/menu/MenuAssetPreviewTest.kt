package com.foodrescue.app.feature.menu

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.menu.domain.MenuAsset
import com.foodrescue.app.feature.menu.presentation.component.MenuAssetPreview
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class MenuAssetPreviewTest {
    @get:Rule val compose = createComposeRule()
    @Test fun pdfViewerRendersPagesAndBoundsNavigation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("menu-preview-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            repeat(2) { index ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 600, index + 1).create())
                page.canvas.drawColor(if (index == 0) Color.WHITE else Color.rgb(238, 243, 231))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(19, 62, 50); textSize = 26f }
                page.canvas.drawText("BANG GIA / ${index + 1}", 30f, 60f, paint)
                paint.textSize = 18f
                page.canvas.drawText(if (index == 0) "Banh mi bo toi    25.000 d" else "Tra dao              30.000 d", 30f, 110f, paint)
                pdf.finishPage(page)
            }
            source.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
        var visible by mutableStateOf(true)
        try {
            val asset = MenuAsset("pdf", "Bảng giá.pdf", "application/pdf", source.length(), "", Uri.fromFile(source).toString(), 2)
            compose.setContent { FoodRescueTheme { if (visible) MenuAssetPreview(asset) { visible = false } } }
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Bảng giá.pdf, trang 1").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Trang trước").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Trang sau").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Bảng giá.pdf, trang 2").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("2 / 2").assertIsDisplayed()
            compose.onNodeWithContentDescription("Trang sau").assertIsNotEnabled()
            File(context.getExternalFilesDir(null), "menu-pdf-preview.png").outputStream().use {
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compose.onNodeWithContentDescription("Đóng tài liệu").performClick()
            compose.runOnIdle { assertTrue(!visible) }
        } finally { source.delete() }
    }
}
