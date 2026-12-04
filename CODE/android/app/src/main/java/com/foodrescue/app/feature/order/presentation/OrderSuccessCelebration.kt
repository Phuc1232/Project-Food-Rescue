package com.foodrescue.app.feature.order.presentation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun OrderSuccessCelebration(quantity: Int, store: String, onDetails: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(1300)) }
    Dialog(onDismissRequest = onDetails) {
        Surface(shape = RoundedCornerShape(28.dp), color = Color(0xff075849)) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Canvas(Modifier.fillMaxWidth().height(126.dp)) {
                    val t = progress.value
                    val shades = listOf(Color(0xffffd568), Color(0xffadf19e), Color.White)
                    repeat(28) { i ->
                        val angle = (i * 137.5) * PI / 180
                        val radius = (0.14f + t * (0.6f + i % 4 * .11f))
                        val x = center.x + cos(angle).toFloat() * size.width * .48f * radius
                        val y = center.y + sin(angle).toFloat() * size.height * .47f * radius
                        rotate(i * 21f + t * 50, Offset(x, y)) {
                            drawOval(shades[i % 3], Offset(x, y), androidx.compose.ui.geometry.Size(3.dp.toPx(), 7.dp.toPx()))
                        }
                    }
                    val unit = 12.dp.toPx()
                    fun polygon(color: Color, vararg coords: Pair<Float, Float>) {
                        val path = Path()
                        coords.forEachIndexed { index, (x, y) ->
                            val px = center.x + unit * x; val py = center.y + unit * y
                            if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        path.close(); drawPath(path, color)
                    }
                    polygon(Color(0xffefbb69), -2f to 0f, 0f to .8f, 0f to 3f, -2f to 2.1f)
                    polygon(Color(0xffffd68a), 0f to .8f, 2f to 0f, 2f to 2.1f, 0f to 3f)
                    polygon(Color(0xffffe7b3), -2f to 0f, 0f to .8f, (-.1f-t) to (.7f-t), (-2f-t) to -t)
                    polygon(Color(0xffa3e898), 0f to (-.1f-t), .3f to (-1.3f-t), 1.5f to (-2.2f-t), 1.2f to (-.8f-t))
                }
                Text("You're a hero!", Modifier.graphicsLayer { val s = .9f + .1f * progress.value; scaleX = s; scaleY = s },
                    color = Color.White, style = MaterialTheme.typography.headlineLarge)
                Text("Bạn đã đặt thành công $quantity hộp" + store.takeIf { it.isNotBlank() }?.let { " từ $it" }.orEmpty() + ".",
                    color = Color.White, textAlign = TextAlign.Center)
                FilledTonalButton(onDetails, Modifier.fillMaxWidth()) { Text("Xem chi tiết đơn") }
            }
        }
    }
}
