package com.pitchhit.app.diag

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val ColorBg = Color(0xFF0B1026)
private val ColorCard = Color(0xFF141B33)
private val ColorDim = Color(0xFF8A94B0)
private val ColorOk = Color(0xFF00E676)
private val ColorBad = Color(0xFFFF5252)
private val ColorWait = Color(0xFFFFC107)

/**
 * 自助体检页：不依赖电脑，直接在手机上定位「没声音 / 没读数 / 判不准」是哪一环。
 */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val vm: DiagnosticsViewModel = viewModel()
    val engine by vm.engine.collectAsState()
    val speaker by vm.speaker.collectAsState()
    val micResult by vm.micResult.collectAsState()
    val micActive by vm.micActive.collectAsState()
    val micRms by vm.micRms.collectAsState()
    val micPeak by vm.micPeak.collectAsState()
    val running by vm.running.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Text("‹", fontSize = 28.sp, color = Color.White) }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text("🔧 自助体检", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("定位没声音 / 没读数 / 判不准的原因", fontSize = 12.sp, color = ColorDim)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        ) {
            item {
                Button(
                    onClick = vm::runAutomatic,
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ColorOk,
                        contentColor = ColorBg,
                    ),
                ) {
                    Text(if (running) "检测中…" else "▶ 自动检测（引擎 + 扬声器）", fontWeight = FontWeight.Bold)
                }
            }

            item {
                CheckCard(
                    title = "① 原生引擎",
                    description = "合成 440Hz 正弦帧走真实 JNI，验证 .so 与算法",
                    result = engine,
                )
            }
            item {
                CheckCard(
                    title = "② 扬声器",
                    description = "播放 600ms 的 440Hz 纯音，请确认能听到声音",
                    result = speaker,
                )
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ColorCard),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("③ 麦克风", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("点开始后对着麦克风说话，电平条应明显跳动", fontSize = 12.sp, color = ColorDim)
                        Spacer(Modifier.height(8.dp))

                        val level = micRms.coerceIn(0f, 0.5f) / 0.5f
                        LinearProgressIndicator(
                            progress = { level },
                            modifier = Modifier.fillMaxWidth().height(10.dp),
                            color = if (level > 0.02f) ColorOk else ColorWait,
                            trackColor = Color(0xFF1B2447),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "当前 ${"%.3f".format(micRms)} · 峰值 ${"%.3f".format(micPeak)}",
                            fontSize = 12.sp,
                            color = ColorDim,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row {
                            Button(
                                onClick = if (micActive) vm::stopMicCheck else vm::startMicCheck,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (micActive) ColorBad else ColorOk,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(if (micActive) "停止并判定" else "开始检测")
                            }
                            Spacer(Modifier.width(8.dp))
                            micResult?.let { r ->
                                Text(
                                    if (r.ok) "✓ 正常" else "✗ 异常",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (r.ok) ColorOk else ColorBad,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                        micResult?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it.detail, fontSize = 12.sp, color = if (it.ok) ColorOk else ColorBad)
                        }
                    }
                }
            }
            item {
                Text(
                    "提示：若「引擎」异常，说明原生库未加载；若「扬声器」异常请检查媒体音量与蓝牙输出；" +
                        "若「麦克风」异常请检查权限、遮挡与距离。三项都正常即为 App 逻辑问题。",
                    fontSize = 12.sp,
                    color = ColorDim,
                )
            }
        }
    }
}

@Composable
private fun CheckCard(title: String, description: String, result: DiagnosticsViewModel.CheckResult?) {
    val color = when {
        result == null -> ColorWait
        result.ok -> ColorOk
        else -> ColorBad
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ColorCard),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        result == null -> "未检测"
                        result.ok -> "✓ 正常"
                        else -> "✗ 异常"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(description, fontSize = 12.sp, color = ColorDim)
            result?.let {
                Spacer(Modifier.height(6.dp))
                Text(it.detail, fontSize = 12.sp, color = color)
            }
        }
    }
}
