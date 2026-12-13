package com.pitchhit.app.history

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pitchhit.app.audio.StandardTonePlayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 暗夜霓虹风格配色（与主界面一致）
private val ColorBg = Color(0xFF0B1026)
private val ColorCard = Color(0xFF141B33)
private val ColorTextDim = Color(0xFF8A94B0)
private val ColorPerfect = Color(0xFF00E676)   // 音准绿
private val ColorClose = Color(0xFFFFC107)     // 合格黄
private val ColorOff = Color(0xFFFF5252)       // 偏高偏低红
private val ColorGold = Color(0xFFFFD740)      // 完美金

/**
 * 历史记录页：逐音练习记录（倒序）。
 *
 * 点击任意一条进入「重听对比」：
 *   - 分别播放当时的标准音与按记录频率合成的「你唱的音」；
 *   - A/B 连听，直接找出差异；
 *   - 给出偏差刻度、八度定位与宋大叔式唱法建议。
 *
 * 说明：记录不保存原始录音（体积/权限成本高），但频率足以复现音高用于对比。
 *
 * @param onBack 返回回调
 */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenProgress: () -> Unit = {},
) {
    val context = LocalContext.current
    val manager = remember { HistoryManager.get(context) }
    val records by manager.records.collectAsState()

    var selected by remember { mutableStateOf<PracticeRecord?>(null) }
    var playError by remember { mutableStateOf<String?>(null) }
    val player = remember { StandardTonePlayer(onError = { msg -> playError = msg }) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    // 播放前检查媒体音量：静音时明确提示，而不是让用户以为「对比功能坏了」
    val playFrequency: (Double) -> Unit = { freq ->
        playError = null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            playError = "媒体音量为 0，请先用音量键调高再试听"
        } else {
            // frequency 显式指定时 solfege/keyRoot/octave 仅作占位，不影响音高
            player.playSolfege("do", 0, 4, frequency = freq)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .statusBarsPadding(),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Text("‹", fontSize = 28.sp, color = Color.White)
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "练习记录",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    "共 ${records.size} 条 · 点一条重听对比",
                    fontSize = 12.sp,
                    color = ColorTextDim,
                )
            }
            Button(
                onClick = onOpenProgress,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("📈 趋势", fontSize = 12.sp)
            }
            Spacer(Modifier.width(6.dp))
            if (records.isNotEmpty()) {
                Button(
                    onClick = { manager.clear() },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ColorOff,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("清空", fontSize = 12.sp)
                }
            }
        }

        if (records.isEmpty()) {
            // 空态
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("🎵", fontSize = 48.sp)
                Spacer(Modifier.height(12.dp))
                Text("还没有练习记录", fontSize = 16.sp, color = Color.White)
                Text("去练习页唱几首吧", fontSize = 13.sp, color = ColorTextDim)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(records, key = { it.id }) { record ->
                    RecordRow(record, onClick = { selected = record })
                }
            }
        }
    }

    selected?.let { record ->
        RecordCompareDialog(
            record = record,
            onPlayStandard = {
                playFrequency(SongDashuCoach.analyze(record).targetFreq)
            },
            onPlayUser = { playFrequency(record.freq) },
            onPlayComparison = {
                playError = null
                val a = SongDashuCoach.analyze(record)
                player.playComparison(a.targetFreq, record.freq)
            },
            error = playError,
            onDismiss = {
                player.stop()
                selected = null
                playError = null
            },
        )
    }
}

/**
 * 单条记录行：时间 + 目标音 + 判定 + 频率 + 偏差。点击可进入重听对比。
 */
@Composable
private fun RecordRow(record: PracticeRecord, onClick: () -> Unit) {
    val verdictColor = when (record.verdict) {
        "完美" -> ColorGold
        "音准" -> ColorPerfect
        "合格" -> ColorClose
        else -> ColorOff
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ColorCard),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 判定色块
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(record.solfege, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(record.targetNote, fontSize = 11.sp, color = ColorTextDim)
            }

            Spacer(Modifier.width(16.dp))

            // 判定 + 偏差
            Column(Modifier.weight(1f)) {
                Text(
                    record.verdict,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = verdictColor,
                )
                val sign = if (record.cents > 0) "+" else ""
                Text(
                    "${"%.1f".format(record.freq)} Hz · 偏差 $sign${"%.1f".format(record.cents)} 音分",
                    fontSize = 11.sp,
                    color = ColorTextDim,
                )
            }

            // 时间
            Text(
                formatTime(record.timestamp),
                fontSize = 10.sp,
                color = ColorTextDim,
            )
            Text("›", fontSize = 18.sp, color = ColorTextDim)
        }
    }
}

/**
 * 重听对比弹窗：标准音 / 你唱的音 / A/B 连听 + 差异刻度 + 宋大叔建议。
 */
@Composable
private fun RecordCompareDialog(
    record: PracticeRecord,
    onPlayStandard: () -> Unit,
    onPlayUser: () -> Unit,
    onPlayComparison: () -> Unit,
    error: String?,
    onDismiss: () -> Unit,
) {
    val analysis = remember(record.id) { SongDashuCoach.analyze(record) }
    val accent = when {
        analysis.cents > 0 -> ColorOff
        analysis.cents < 0 -> ColorClose
        else -> ColorPerfect
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ColorCard,
        titleContentColor = Color.White,
        textContentColor = ColorTextDim,
        title = {
            Text(
                "🔍 重听对比 · ${record.solfege}（${record.targetNote}）",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                // 频率对照：把「标准」与「当时唱的」摆在一起
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "标准 ${"%.1f".format(analysis.targetFreq)} Hz",
                        fontSize = 12.sp,
                        color = ColorPerfect,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "你唱 ${"%.1f".format(analysis.userFreq)} Hz",
                        fontSize = 12.sp,
                        color = accent,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.End,
                    )
                }
                Spacer(Modifier.height(6.dp))

                // 差异刻度：一眼看出偏了多远、往哪边偏
                DeviationScale(analysis.cents)
                Spacer(Modifier.height(6.dp))

                val sign = if (analysis.cents > 0) "+" else ""
                Text(
                    "${analysis.direction} · ${analysis.severity} · $sign${"%.1f".format(analysis.cents)} 音分",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                com.pitchhit.app.vm.PitchMath.octaveHint(analysis.octaveOffset)?.let { hint ->
                    Spacer(Modifier.height(2.dp))
                    Text("音级正确，但$hint", fontSize = 11.sp, color = ColorClose)
                }

                Spacer(Modifier.height(10.dp))

                // 回放控制：单听 A、单听 B、A/B 连听
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onPlayStandard,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        Text("▶ 标准音", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onPlayUser,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        Text("▶ 你唱的", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onPlayComparison,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        Text("▶ A/B 对比", fontSize = 11.sp)
                    }
                }

                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 11.sp, color = ColorOff)
                }

                Spacer(Modifier.height(12.dp))

                // 宋大叔式建议：先听后唱、按部就班，不掺宗教内容
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = ColorBg,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            analysis.headline,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = ColorGold,
                        )
                        Spacer(Modifier.height(6.dp))
                        analysis.tips.forEach { tip ->
                            Text("· $tip", fontSize = 11.sp, color = Color.White)
                            Spacer(Modifier.height(2.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = ColorTextDim)
            }
        },
    )
}

/** 偏差刻度：正中为目标音，圆点位置对应偏高/偏低，最多显示 ±100 音分。 */
@Composable
private fun DeviationScale(cents: Double) {
    val fraction = ((cents.coerceIn(-100.0, 100.0) + 100.0) / 200.0).toFloat()
    val color = when {
        cents > 0 -> ColorOff
        cents < 0 -> ColorClose
        else -> ColorPerfect
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .background(ColorBg, RoundedCornerShape(7.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.weight(fraction))
        Box(
            Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.weight((1f - fraction).coerceAtLeast(0f)))
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        Text("偏低", fontSize = 9.sp, color = ColorTextDim)
        Text("目标", fontSize = 9.sp, color = ColorTextDim, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text("偏高", fontSize = 9.sp, color = ColorTextDim)
    }
}

private fun formatTime(ts: Long): String {
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
}
