package com.pitchhit.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pitchhit.app.vm.PitchViewModel
import com.pitchhit.app.vm.PracticeButton
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

// 颜色定义（暗夜霓虹风格）
private val ColorPerfect = Color(0xFF00E676)   // 音准绿
private val ColorClose = Color(0xFFFFC107)     // 合格黄
private val ColorOff = Color(0xFFFF5252)       // 偏高偏低红
private val ColorGold = Color(0xFFFFD740)      // 完美金
private val ColorBg = Color(0xFF0B1026)        // 深空蓝黑
private val ColorSurface = Color(0xFF141B33)   // 面板
private val ColorTextDim = Color(0xFF8A94B0)   // 次级文字

@Composable
fun PitchScreen(
    vm: PitchViewModel,
    onOpenLevel: () -> Unit = {},
    onOpenAchievement: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenDiag: () -> Unit = {},
    onLevelComplete: (levelId: Int, stars: Int, score: Int) -> Unit = { _, _, _ -> },
    permissionDenied: Boolean = false,
    onOpenSettings: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
) {
    val state by vm.pitchState.collectAsState()
    val targetSolfege by vm.targetSolfege.collectAsState()
    val keyRoot by vm.keyRoot.collectAsState()
    val targetOctave by vm.targetOctave.collectAsState()
    val summary by vm.sessionSummary.collectAsState()

    // 关卡通关 → 通知外部持久化星级（LevelViewModel.saveResult 幂等，重复调用安全）
    LaunchedEffect(state.levelCompleted, state.levelId, state.levelStars, state.score) {
        if (state.levelCompleted && state.levelId > 0 && state.levelStars > 0) {
            onLevelComplete(state.levelId, state.levelStars, state.score)
        }
    }

    // 成就横幅必须自动消失：此前它会一直占着布局高度，
    // 在小屏机上把底部「开始练习」按钮挤出可视区域。
    LaunchedEffect(state.newAchievements) {
        if (state.newAchievements.isNotEmpty()) {
            delay(3500)
            vm.dismissAchievements()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ColorBg)) {
        // 上半部分可滚动：横幅/权限卡/关卡条出现时也不会把按钮挤没
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部 HUD：标题 + 游戏化状态 + 入口按钮
            HudBar(state, onOpenLevel, onOpenAchievement, onOpenHistory, onOpenDiag)

            // 麦克风权限被拒：给出可执行动作，而不是让用户卡在「麦克风不可用」
            if (permissionDenied) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = ColorOff.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ColorOff),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "未授予麦克风权限，无法录音识别",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = ColorOff,
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("去设置开启麦克风权限", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 成就解锁横幅（可手动关闭，3.5s 后自动关闭）
            if (state.newAchievements.isNotEmpty()) {
                AchievementBanner(state.newAchievements, onDismiss = vm::dismissAchievements)
            }

            // 关卡信息条（关卡模式显示）
            state.levelName?.let { levelName ->
                LevelBar(
                    levelName = levelName,
                    progress = state.levelProgress,
                    total = state.levelTotal,
                    completed = state.levelCompleted,
                )
            }

            Spacer(Modifier.height(12.dp))

            // 音高仪表（核心，含命中动效）。
            // 高度给足：用户反馈「指针浮动、找不准自己的音在哪里」，除平滑处理外，
            // 仪表过小也会让 ±50 音分的范围挤成一小段，肉眼分辨不出自己偏多少。
            PitchGauge(
                cents = state.arrowCents,
                grade = state.grade,
                hasReading = state.hasReading,
                onHit = state.combo > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
            )

            Spacer(Modifier.height(12.dp))

            // 实时读数
            ReadingPanel(state)

            Spacer(Modifier.height(12.dp))

            // 目标音选择
            TargetSelector(
                targetSolfege = targetSolfege,
                keyRoot = keyRoot,
                targetOctave = targetOctave,
                onSolfege = vm::setTargetSolfege,
                onKeyRoot = vm::setKeyRoot,
                onOctave = vm::setTargetOctave,
                onPlayTone = vm::playTargetTone,
            )

            Spacer(Modifier.height(12.dp))

            state.error?.let {
                Text(it, color = ColorOff, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(8.dp))
            }

            // 麦克风无信号提示（连续静音时出现），与错误区分显示，避免误判为引擎故障
            state.micHint?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = ColorClose.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        "🎤 $it",
                        modifier = Modifier.padding(10.dp),
                        color = ColorClose,
                        fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        // 底部固定操作区：无论上方横幅/关卡条如何变化，开始练习按钮始终可点
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ColorBg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            PracticeButton.hint(state.isRecording, state.engineReady, permissionDenied)?.let { hint ->
                Text(hint, fontSize = 12.sp, color = ColorTextDim)
                Spacer(Modifier.height(6.dp))
            }
            Button(
                // 权限被拒时先请求权限，不再直接开始录音（否则只会静默失败）
                onClick = {
                    if (permissionDenied) onRequestPermission() else vm.toggleRecording()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (PracticeButton.isStopStyle(state.isRecording)) ColorOff else ColorPerfect,
                    contentColor = if (state.isRecording) Color.White else ColorBg,
                ),
            ) {
                Text(
                    PracticeButton.label(state.isRecording, state.engineReady, permissionDenied),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    // 本局结算覆盖层（停止练习后弹出）
    summary?.let { s ->
        SessionSummaryDialog(
            summary = s,
            onDismiss = vm::dismissSummary,
            onPracticeAgain = {
                vm.dismissSummary()
                // 权限被拒时先请求权限，不能绕开按钮的防护直接开始录音
                if (permissionDenied) onRequestPermission() else vm.startRecording()
            },
        )
    }
}

/**
 * 本局结算对话框：战绩 + 准确率 + 偏差定位 + 训练建议。
 */
@Composable
private fun SessionSummaryDialog(
    summary: com.pitchhit.app.vm.SessionSummary,
    onDismiss: () -> Unit,
    onPracticeAgain: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ColorSurface,
        titleContentColor = Color.White,
        textContentColor = ColorTextDim,
        title = {
            Text(
                if (summary.levelCompleted) "✅ 关卡通关" else "本局结算",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                if (summary.levelName != null) {
                    Text(summary.levelName, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                }

                // 关卡星级（仅通关时显示）
                if (summary.levelCompleted && summary.levelStars > 0) {
                    Text(
                        "⭐".repeat(summary.levelStars) + "☆".repeat((3 - summary.levelStars).coerceAtLeast(0)),
                        fontSize = 24.sp,
                        color = ColorGold,
                    )
                    Spacer(Modifier.height(6.dp))
                }

                // 得分
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "${summary.score}",
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = ColorGold,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("分", fontSize = 13.sp, color = ColorTextDim)
                }
                Spacer(Modifier.height(12.dp))

                // 关键指标
                StatRow("准确率", "${(summary.accurateRate * 100).roundToInt()}%（${summary.hitCount}/${summary.totalJudged}）")
                StatRow("最高连击", "x${summary.maxCombo}")
                StatRow("平均偏差", "${com.pitchhit.app.vm.SessionSummary.fmt1(summary.avgAbsCents)} 音分")
                StatRow("整体倾向", summary.tendencyText)

                Spacer(Modifier.height(12.dp))

                // 偏差定位
                summary.bestSolfege?.let {
                    StatRow(
                        "最准的音",
                        "$it（${com.pitchhit.app.vm.SessionSummary.fmt1(summary.bestAvgCents)} 音分）",
                        accent = ColorPerfect,
                    )
                }
                summary.worstSolfege?.let {
                    StatRow(
                        "最需练的音",
                        "$it（${com.pitchhit.app.vm.SessionSummary.fmt1(summary.worstAvgCents)} 音分）",
                        accent = ColorOff,
                    )
                }

                // 问题定位：把「唱错音」和「没咬准」分开——两类错误的练法完全不同
                if (summary.wrongNoteCount > 0 || summary.outOfTuneCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    StatRow(
                        "唱成别的音",
                        "${summary.wrongNoteCount} 次",
                        accent = if (summary.wrongNoteCount > 0) ColorOff else ColorPerfect,
                    )
                    StatRow("音高没咬准", "${summary.outOfTuneCount} 次", accent = ColorClose)
                }

                Spacer(Modifier.height(12.dp))

                // 建议：先给「本局最典型的毛病」，再给「重点练哪个音」
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = ColorBg,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            "💡 ${summary.patternText}",
                            fontSize = 13.sp,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            summary.adviceText,
                            fontSize = 12.sp,
                            color = ColorTextDim,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onPracticeAgain) {
                Text("再练一局", color = ColorPerfect, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = ColorTextDim)
            }
        },
    )
}

/** 结算页单行指标：左标签右数值。 */
@Composable
private fun StatRow(label: String, value: String, accent: Color = Color.White) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = ColorTextDim, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accent)
    }
}

/**
 * 顶部 HUD：标题 + 连击 + 得分 + 生命 + 入口按钮。
 */
@Composable
private fun HudBar(
    state: PitchViewModel.PitchState,
    onOpenLevel: () -> Unit,
    onOpenAchievement: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDiag: () -> Unit,
) {
    // Combo 弹跳动画
    val comboScale = remember { Animatable(1f) }
    LaunchedEffect(state.combo) {
        if (state.combo > 0) {
            comboScale.snapTo(1.4f)
            comboScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("准心 PitchHit", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("唱出标准音，命中靶心", fontSize = 11.sp, color = ColorTextDim)
            }

            // 连击
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("连击", fontSize = 10.sp, color = ColorTextDim)
                Text(
                    "x${state.combo}",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.combo >= 10) ColorGold else if (state.combo >= 5) ColorClose else ColorPerfect,
                    modifier = Modifier.graphicsLayer {
                        scaleX = comboScale.value
                        scaleY = comboScale.value
                    },
                )
            }

            Spacer(Modifier.width(16.dp))

            // 得分
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("得分", fontSize = 10.sp, color = ColorTextDim)
                Text("${state.score}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }

            Spacer(Modifier.width(16.dp))

            // 生命
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("生命", fontSize = 10.sp, color = ColorTextDim)
                Text(
                    "♥".repeat(state.lives.coerceAtLeast(0)),
                    fontSize = 18.sp,
                    color = ColorOff,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 入口按钮行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onOpenLevel,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                Text("🗺️ 关卡", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onOpenAchievement,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                Text("🏆 成就", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onOpenHistory,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                Text("📊 记录", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onOpenDiag,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                Text("🔧 自检", fontSize = 13.sp)
            }
        }
    }
}

/**
 * 成就解锁横幅：新解锁成就时在顶部弹出。
 */
@Composable
private fun AchievementBanner(names: List<String>, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ColorGold.copy(alpha = 0.15f),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, ColorGold),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🎉 解锁新成就", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ColorGold)
                Text(
                    names.joinToString("、"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Text("知道了", fontSize = 12.sp, color = ColorGold)
            }
        }
    }
}

/**
 * 关卡信息条：显示关卡名、进度、通关状态。
 */
@Composable
private fun LevelBar(
    levelName: String,
    progress: Int,
    total: Int,
    completed: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ColorSurface,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (completed) "✅ $levelName 已通关" else "🎯 $levelName",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (completed) ColorGold else Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "$progress/$total",
                    fontSize = 13.sp,
                    color = ColorTextDim,
                )
            }
            if (total > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress.toFloat() / total.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = if (completed) ColorGold else ColorPerfect,
                    trackColor = ColorSurfaceLight(),
                )
            }
        }
    }
}

// 进度条轨道颜色
private fun ColorSurfaceLight(): Color = Color(0xFF1B2447)

/**
 * 音高仪表：竖直音轨 + 靶心 + 光箭 + 命中动效（音波扩散 + 粒子迸发）。
 *
 * 可读性设计（直接对应「找不准自己的音在哪里」这个反馈）：
 *   - 右侧标出 +50 / +25 / 0 / -25 / -50 音分刻度，用户能读出「我偏了多少」，
 *     而不是只看到一个上下来回动的小圆点；
 *   - ±25 音分的命中带整块高亮，让「命中区」变成一个明确的空间目标；
 *   - [hasReading] 为 false（没在唱）时只画一条暗色参考线，光箭不假装停在 0 音分——
 *     过去静音帧把 cents 强制为 0，光箭每帧都被甩回中心，看起来就是「乱浮动」。
 *
 * @param cents 已平滑的显示音分（见 CentsSmoother），非原始读数。
 * @param hasReading 当前是否有可信读数。
 */
@Composable
private fun PitchGauge(
    cents: Double,
    grade: PitchViewModel.Grade,
    hasReading: Boolean,
    onHit: Boolean,
    modifier: Modifier = Modifier,
) {
    // 颜色按「命中/合格/脱靶」粗粒度取，而不是按细分等级：
    // 完美与音准只差 5 音分，颤音会让等级逐帧互跳，颜色跟着金绿闪烁反而更难盯。
    val arrowColor = when (grade) {
        PitchViewModel.Grade.PERFECT, PitchViewModel.Grade.ON_PITCH -> ColorPerfect
        PitchViewModel.Grade.CLOSE -> ColorClose
        PitchViewModel.Grade.OFF -> ColorOff
        PitchViewModel.Grade.SILENT -> ColorTextDim
    }

    // 命中动效：音波扩散（半径动画）
    val waveProgress = remember { Animatable(0f) }
    LaunchedEffect(onHit) {
        if (onHit) {
            waveProgress.snapTo(0f)
            waveProgress.animateTo(1f, tween(400, easing = FastOutSlowInEasing))
        }
    }

    // 屏震（命中时轻微震动）
    val shake = remember { Animatable(0f) }
    LaunchedEffect(onHit) {
        if (onHit) {
            shake.snapTo(1f)
            shake.animateTo(0f, tween(120))
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val tickStyle = remember {
        androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = ColorTextDim)
    }

    Canvas(
        modifier = modifier.graphicsLayer {
            val s = shake.value * 3f
            translationX = s * 0.5f
            translationY = s
        },
    ) {
        val w = size.width
        val h = size.height
        val centerY = h / 2
        val targetX = w / 2

        // ±50 音分对应的像素跨度。刻意给足：跨度越大，每 1 音分对应的位移越多，
        // 人越容易「一点点把自己的声音推到靶心」——这是手感的核心，不是美术问题。
        val spanPx = h * 0.40f
        val maxCents = 50.0
        fun yFor(c: Double): Float =
            centerY - (c.coerceIn(-maxCents, maxCents) / maxCents).toFloat() * spanPx

        // 背景音轨（占满仪表高度，像一条可读的音准尺）
        val trackWidth = w * 0.5f
        val trackLeft = (w - trackWidth) / 2
        val trackTop = centerY - h * 0.44f
        val trackHeight = h * 0.88f
        // 刻度文字落点：音轨右缘再往右 10px（画布内留白足够，不会溢出）
        val trackRightLabelX = trackLeft + trackWidth + 10f
        drawRoundRect(
            color = ColorSurface,
            topLeft = Offset(trackLeft, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = CornerRadius(24f, 24f),
        )

        // 命中带（±25 音分）：把「准的位置」画成一个明确的空间范围
        drawRoundRect(
            color = ColorPerfect.copy(alpha = 0.12f),
            topLeft = Offset(trackLeft, yFor(25.0)),
            size = Size(trackWidth, yFor(-25.0) - yFor(25.0)),
            cornerRadius = CornerRadius(8f, 8f),
        )

        val isAccurate = grade == PitchViewModel.Grade.PERFECT || grade == PitchViewModel.Grade.ON_PITCH
        val isClose = grade == PitchViewModel.Grade.CLOSE

        // 音波扩散（命中动效）
        if (waveProgress.value > 0f && waveProgress.value < 1f) {
            val waveRadius = w * 0.05f + waveProgress.value * w * 0.35f
            val alpha = (1f - waveProgress.value) * 0.6f
            drawCircle(
                color = arrowColor.copy(alpha = alpha),
                radius = waveRadius,
                center = Offset(targetX, centerY),
                style = Stroke(width = 4f),
            )
        }

        // 靶心同心环
        drawCircle(
            color = if (isAccurate) ColorPerfect else if (isClose) ColorClose else ColorTextDim,
            radius = w * 0.22f,
            center = Offset(targetX, centerY),
            style = Stroke(width = 6f),
        )
        drawCircle(
            color = if (isAccurate) ColorPerfect else if (isClose) ColorClose else ColorTextDim,
            radius = w * 0.13f,
            center = Offset(targetX, centerY),
            style = Stroke(width = 4f),
        )
        drawCircle(
            color = if (isAccurate) ColorGold else ColorTextDim,
            radius = w * 0.05f,
            center = Offset(targetX, centerY),
        )

        // 中心基准线（0 音分）
        drawLine(
            color = Color.White.copy(alpha = 0.8f),
            start = Offset(trackLeft + 8f, centerY),
            end = Offset(trackLeft + trackWidth - 8f, centerY),
            strokeWidth = 2f,
        )

        // 刻度：右缘短横线 + 音分数值，用来回答「准的位置到底在哪一格」
        val tickRight = trackLeft + trackWidth
        for (c in listOf(50, 25, 0, -25, -50)) {
            val y = yFor(c.toDouble())
            drawLine(
                color = ColorTextDim.copy(alpha = 0.55f),
                start = Offset(tickRight - 12f, y),
                end = Offset(tickRight, y),
                strokeWidth = 2f,
            )
            val label = textMeasurer.measure(
                text = if (c > 0) "+$c" else "$c",
                style = tickStyle,
            )
            drawText(
                textLayoutResult = label,
                topLeft = Offset(
                    trackRightLabelX,
                    y - label.size.height / 2f,
                ),
            )
        }

        // 光箭：始终画出来（没在唱时落在中心并压暗），保持「尺子上有个我在」的连续感。
        // 拖尾朝向靶心——这是「我知道自己离准还有多远、该往哪个方向推」的关键视觉线索。
        val arrowY = yFor(cents)
        if (hasReading) {
            drawCircle(
                color = arrowColor.copy(alpha = 0.22f),
                radius = w * 0.085f,
                center = Offset(targetX, arrowY),
            )
            drawCircle(color = arrowColor, radius = w * 0.06f, center = Offset(targetX, arrowY))
            drawLine(
                color = arrowColor.copy(alpha = 0.4f),
                start = Offset(targetX, arrowY),
                end = Offset(targetX, arrowY + (centerY - arrowY) * 0.5f),
                strokeWidth = 8f,
            )
        } else {
            // 暗色占位：不假装「很准」，但也不让尺子突然空一块
            drawCircle(
                color = ColorTextDim.copy(alpha = 0.35f),
                radius = w * 0.05f,
                center = Offset(targetX, centerY),
            )
        }

        // 粒子迸发（命中时）
        if (waveProgress.value > 0f && waveProgress.value < 0.7f) {
            val particleCount = 12
            val progress = waveProgress.value
            for (i in 0 until particleCount) {
                val angle = (i * (360f / particleCount)) * (kotlin.math.PI / 180f).toFloat()
                val dist = progress * w * 0.4f
                val px = targetX + kotlin.math.cos(angle) * dist
                val py = centerY + kotlin.math.sin(angle) * dist
                drawCircle(
                    color = arrowColor.copy(alpha = 1f - progress),
                    radius = 4f,
                    center = Offset(px, py),
                )
            }
        }
    }
}

/**
 * 实时读数面板。
 */
@Composable
private fun ReadingPanel(state: PitchViewModel.PitchState) {
    val verdictColor = when (state.grade) {
        PitchViewModel.Grade.PERFECT -> ColorGold
        PitchViewModel.Grade.ON_PITCH -> ColorPerfect
        PitchViewModel.Grade.CLOSE -> ColorClose
        PitchViewModel.Grade.OFF -> ColorOff
        PitchViewModel.Grade.SILENT -> ColorTextDim
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ColorSurface,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                state.noteName,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = verdictColor,
            )
            Text(
                if (state.frequency > 0) "%.1f Hz".format(state.frequency) else "—",
                fontSize = 14.sp,
                color = ColorTextDim,
            )
            // 目标音 / 实唱音对照：用户需要知道「该唱什么、我现在唱成了什么」
            Text(
                "目标 ${state.targetNoteName} · 实唱 ${state.noteName}",
                fontSize = 12.sp,
                color = ColorTextDim,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                state.verdictText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = verdictColor,
            )
            if (state.frequency > 0) {
                // 方向反馈：明确告诉用户偏高还是偏低，以及程度。
                // 数值取平滑后的显示值（与光箭一致），否则读数每帧在 ±30 音分之间乱跳，
                // 用户既读不出趋势，也怀疑「是不是测得不准」。
                val shown = if (state.hasReading) state.arrowCents else state.cents
                val directionText = when {
                    state.grade == PitchViewModel.Grade.PERFECT || state.grade == PitchViewModel.Grade.ON_PITCH ->
                        "✓ 命中靶心"
                    shown > 0 -> "↑ 偏高了，放松一点"
                    shown < 0 -> "↓ 偏低了，再高一点"
                    else -> "偏差"
                }
                val rounded = (kotlin.math.abs(shown) * 10).roundToInt() / 10.0
                val sign = if (shown > 0) "+" else if (shown < 0) "-" else ""
                Text(
                    "$directionText  $sign$rounded 音分",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = verdictColor,
                )

                // 超出 ±50 音分：问题往往不是「没唱准」，而是**唱成别的音了**。
                // 只说「偏高/偏低」会让用户永远调不回来（历史反馈「一直都不准」），
                // 这里直接给半音级诊断和可执行动作；此时八度提示已被它取代（避免两条互相打架）。
                if (state.grade == PitchViewModel.Grade.OFF) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "🎯 " + com.pitchhit.app.vm.PitchDiagnosis.advice(
                            cents = state.cents,
                            octaveOffset = state.octaveOffset,
                            targetName = state.targetNoteName,
                            actualName = state.noteName,
                        ),
                        fontSize = 12.sp,
                        color = ColorClose,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                } else {
                    // 八度提示：音级唱对了但八度不同，需明确告知，避免误解为「不准」
                    com.pitchhit.app.vm.PitchMath.octaveHint(state.octaveOffset)?.let { hint ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "（$hint，音级已判定正确）",
                            fontSize = 12.sp,
                            color = ColorClose,
                        )
                    }
                }
            }

            // 发声时长引导：回答用户「到底要唱多久才合适」
            Spacer(Modifier.height(10.dp))
            HoldIndicator(state)
        }
    }
}

/** 把毫秒显示为一位小数的秒，例如 558 → 0.6。 */
private fun sec1(millis: Int): String = "%.1f".format(millis / 1000.0)

/**
 * 保持进度条：实时告诉用户「还要稳定唱多久才会判定」。
 *
 * 判定需要连续 6 次读数（约 0.6 秒）稳定音高。过去只有一个静止的读数面板，
 * 用户不知道唱 0.1 秒还是 1 秒才有效；这里把内部 holdFrames 直接可视化。
 */
@Composable
private fun HoldIndicator(state: PitchViewModel.PitchState) {
    val (text, color) = when {
        !state.isRecording ->
            "开始练习后：听标准音 → 唱同一个音，稳定保持约 ${sec1(state.requiredHoldMillis)} 秒即可判定" to ColorTextDim
        state.grade == PitchViewModel.Grade.SILENT ->
            "请发声并保持约 ${sec1(state.requiredHoldMillis)} 秒（当前未检测到音高）" to ColorTextDim
        state.holdCompleted ->
            "✓ 已判定：${state.verdictText}（换下一个音会重新计时）" to ColorPerfect
        else ->
            "保持稳定发声 ${sec1(state.holdMillis)} / ${sec1(state.requiredHoldMillis)} 秒…" to ColorClose
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text, fontSize = 12.sp, color = color, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { state.holdProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
            color = if (state.holdCompleted) ColorPerfect else ColorClose,
            trackColor = ColorSurfaceLight(),
        )
    }
}

/**
 * 目标音选择器：七声 + 调性 + 八度。
 */
@Composable
private fun TargetSelector(
    targetSolfege: String,
    keyRoot: Int,
    targetOctave: Int,
    onSolfege: (String) -> Unit,
    onKeyRoot: (Int) -> Unit,
    onOctave: (Int) -> Unit,
    onPlayTone: () -> Unit,
) {
    val solfeges = listOf("do", "re", "mi", "fa", "so", "la", "si")
    val solfegeNames = mapOf(
        "do" to "哆", "re" to "来", "mi" to "咪", "fa" to "发",
        "so" to "嗦", "la" to "啦", "si" to "西",
    )
    val keys = listOf(
        0 to "C", 1 to "C#", 2 to "D", 3 to "D#", 4 to "E", 5 to "F",
        6 to "F#", 7 to "G", 8 to "G#", 9 to "A", 10 to "A#", 11 to "B",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ColorSurface,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            // 去掉独立「试听」按钮：点音符/调性/八度即自动播放标准音
            Text(
                "目标音 · 点击即自动播放标准音，唱同一个音并保持约 0.6 秒",
                fontSize = 12.sp,
                color = ColorTextDim,
            )
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                solfeges.forEach { s ->
                    val selected = s == targetSolfege
                    OutlinedButton(
                        // 先更新目标（同步写 StateFlow），再按新目标播放标准音
                        onClick = { onSolfege(s); onPlayTone() },
                        shape = CircleShape,
                        border = if (selected) null else ButtonDefaults.outlinedButtonBorder,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (selected) ColorPerfect else Color.Transparent,
                            contentColor = if (selected) ColorBg else Color.White,
                        ),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(s, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(solfegeNames[s] ?: "", fontSize = 9.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text("调性", fontSize = 11.sp, color = ColorTextDim)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                keys.forEach { (root, name) ->
                    FilterChip(
                        selected = root == keyRoot,
                        onClick = { onKeyRoot(root); onPlayTone() },
                        label = { Text(name, fontSize = 11.sp) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text("八度", fontSize = 11.sp, color = ColorTextDim)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (2..6).forEach { oct ->
                    FilterChip(
                        selected = oct == targetOctave,
                        onClick = { onOctave(oct); onPlayTone() },
                        label = { Text("C$oct", fontSize = 11.sp) },
                    )
                }
            }
        }
    }
}
