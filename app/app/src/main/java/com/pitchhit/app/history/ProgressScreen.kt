package com.pitchhit.app.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val ColorBg = Color(0xFF0B1026)
private val ColorCard = Color(0xFF141B33)
private val ColorDim = Color(0xFF8A94B0)
private val ColorOk = Color(0xFF00E676)
private val ColorWarn = Color(0xFFFFC107)
private val ColorBad = Color(0xFFFF5252)
private val ColorGold = Color(0xFFFFD740)

/** 长期进步趋势页：从逐音记录看「练得怎么样、哪个音最该练」。 */
@Composable
fun ProgressScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { HistoryManager.get(context) }
    val records by manager.records.collectAsState()
    val stats = remember(records) { ProgressAnalytics.analyze(records) }

    Column(
        modifier = Modifier.fillMaxSize().background(ColorBg).statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) { Text("‹", fontSize = 28.sp, color = Color.White) }
            Spacer(Modifier.width(4.dp))
            Column {
                Text("📈 进步趋势", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("共 ${stats.total} 条记录", fontSize = 12.sp, color = ColorDim)
            }
        }

        if (stats.total == 0) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("📊", fontSize = 48.sp)
                Spacer(Modifier.height(12.dp))
                Text("还没有数据，先去练习页唱几个音", fontSize = 14.sp, color = ColorDim)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard("总次数", "${stats.total}", Modifier.weight(1f))
                    KpiCard("命中率", "${(stats.accurateRate * 100).toInt()}%", Modifier.weight(1f))
                    KpiCard("平均偏差", "%.1f".format(stats.avgAbsCents), Modifier.weight(1f))
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ColorCard)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("偏差趋势（最近 ${stats.trend.size} 次）", fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, color = Color.White)
                        Text("中间绿带为 ±25 音分命中区", fontSize = 11.sp, color = ColorDim)
                        Spacer(Modifier.height(8.dp))
                        TrendChart(stats.trend.map { it.cents })
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ColorCard)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("七声短板（平均绝对偏差）", fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        stats.perSolfege.take(7).forEach { s ->
                            val color = when {
                                s.avgAbsCents <= 25 -> ColorOk
                                s.avgAbsCents <= 50 -> ColorWarn
                                else -> ColorBad
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.solfege, fontSize = 12.sp, color = Color.White,
                                    modifier = Modifier.width(38.dp))
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { (s.avgAbsCents / 100.0).coerceIn(0.0, 1.0).toFloat() },
                                    modifier = Modifier.weight(1f).height(8.dp),
                                    color = color,
                                    trackColor = Color(0xFF1B2447),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("%.0f".format(s.avgAbsCents), fontSize = 12.sp, color = color,
                                    modifier = Modifier.width(30.dp), textAlign = TextAlign.End)
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ColorGold.copy(alpha = 0.12f))) {
                    Text("💡 ${stats.advice}", modifier = Modifier.padding(14.dp),
                        fontSize = 13.sp, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ColorCard)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ColorGold)
            Text(label, fontSize = 11.sp, color = ColorDim)
        }
    }
}

/** 偏差折线：纵轴 ±100 音分，中间 ±25 为命中带。 */
@Composable
private fun TrendChart(values: List<Double>) {
    if (values.isEmpty()) return
    Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
        val w = size.width
        val h = size.height
        val mid = h / 2
        val scale = h / 200f // ±100 音分映射到全高

        // 命中带 ±25 音分
        drawRect(
            color = ColorOk.copy(alpha = 0.15f),
            topLeft = Offset(0f, mid - 25f * scale),
            size = androidx.compose.ui.geometry.Size(w, 50f * scale),
        )
        drawLine(ColorDim.copy(alpha = 0.5f), Offset(0f, mid), Offset(w, mid), 2f)

        val step = if (values.size > 1) w / (values.size - 1) else 0f
        var prev: Offset? = null
        values.forEachIndexed { index, cents ->
            val x = step * index
            val y = mid - cents.coerceIn(-100.0, 100.0).toFloat() * scale
            val current = Offset(x, y)
            prev?.let { drawLine(ColorGold, it, current, 3f) }
            drawCircle(
                color = if (abs(cents) <= 25) ColorOk else ColorBad,
                radius = 5f,
                center = current,
            )
            prev = current
        }
    }
}
