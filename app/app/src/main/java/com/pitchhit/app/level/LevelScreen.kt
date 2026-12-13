package com.pitchhit.app.level

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

// ---- 暗夜霓虹配色（与 PitchScreen 风格一致）----
private val ColorBg = Color(0xFF0B1026)        // 深空蓝黑
private val ColorSurface = Color(0xFF141B33)   // 面板
private val ColorSurfaceLight = Color(0xFF1B2447) // 面板高亮
private val ColorPerfect = Color(0xFF00E676)   // 霓虹绿
private val ColorClose = Color(0xFFFFC107)     // 琥珀黄
private val ColorGold = Color(0xFFFFD740)      // 金色
private val ColorTextDim = Color(0xFF8A94B0)   // 次级文字
private val ColorLocked = Color(0xFF3A4463)    // 锁定灰蓝

/**
 * 关卡选择页入口。
 *
 * @param onLevelSelected 点击已解锁关卡时回调，参数为关卡 id
 * @param onBack          点击返回按钮时回调
 */
@Composable
fun LevelScreen(
    onLevelSelected: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val vm: LevelViewModel = viewModel()
    val starsMap by vm.stars.collectAsState()
    val bestScoresMap by vm.bestScores.collectAsState()

    var selectedChapter by remember { mutableIntStateOf(1) }
    val chapters = allChapters()
    val totalStars = starsMap.values.sum()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .padding(16.dp),
    ) {
        TopBar(
            totalStars = totalStars,
            onBack = onBack,
        )

        Spacer(Modifier.height(12.dp))

        ChapterTabs(
            chapters = chapters,
            selectedChapter = selectedChapter,
            onSelect = { selectedChapter = it },
        )

        Spacer(Modifier.height(12.dp))

        LevelGrid(
            levels = levelsOfChapter(selectedChapter),
            starsMap = starsMap,
            bestScoresMap = bestScoresMap,
            isUnlocked = { vm.isUnlocked(it) },
            onLevelClick = { id ->
                if (vm.isUnlocked(id)) onLevelSelected(id)
            },
        )
    }
}

/** 顶部栏：返回按钮 + 标题 + 累计星数。 */
@Composable
private fun TopBar(totalStars: Int, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onBack,
            shape = CircleShape,
            color = ColorSurface,
        ) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text("闯关模式", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("累计星数解锁下一关", fontSize = 11.sp, color = ColorTextDim)
        }

        // 累计星数徽章
        Surface(shape = RoundedCornerShape(16.dp), color = ColorSurfaceLight) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("★", fontSize = 16.sp, color = ColorGold)
                Spacer(Modifier.width(6.dp))
                Text("$totalStars", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

/** 章节横向 tab。 */
@Composable
private fun ChapterTabs(
    chapters: List<Chapter>,
    selectedChapter: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chapters.forEach { chapter ->
            val selected = chapter.id == selectedChapter
            Surface(
                onClick = { onSelect(chapter.id) },
                shape = RoundedCornerShape(20.dp),
                color = if (selected) ColorPerfect else ColorSurface,
                contentColor = if (selected) ColorBg else ColorTextDim,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "第${chapter.id}章",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(chapter.title, fontSize = 10.sp)
                }
            }
        }
    }
}

/** 关卡网格。 */
@Composable
private fun LevelGrid(
    levels: List<Level>,
    starsMap: Map<Int, Int>,
    bestScoresMap: Map<Int, Int>,
    isUnlocked: (Int) -> Boolean,
    onLevelClick: (Int) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(levels, key = { it.id }) { level ->
            LevelCard(
                level = level,
                stars = starsMap[level.id] ?: 0,
                bestScore = bestScoresMap[level.id] ?: 0,
                unlocked = isUnlocked(level.id),
                onClick = { onLevelClick(level.id) },
            )
        }
    }
}

/** 单个关卡卡片。 */
@Composable
private fun LevelCard(
    level: Level,
    stars: Int,
    bestScore: Int,
    unlocked: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (unlocked) ColorPerfect.copy(alpha = 0.5f) else ColorLocked
    val cardColor = if (unlocked) ColorSurfaceLight else ColorSurface

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = unlocked, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(Modifier.padding(14.dp)) {
            // 顶部：关卡号 + 调性/八度标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    level.id.toString().padStart(2, '0'),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = ColorTextDim,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${keyName(level.keyRoot)}${level.octave}",
                    fontSize = 10.sp,
                    color = if (unlocked) ColorClose else ColorTextDim,
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                level.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (unlocked) Color.White else ColorTextDim,
                maxLines = 1,
            )

            Spacer(Modifier.height(4.dp))

            // 目标音序列简述
            Text(
                solfegeLabel(level),
                fontSize = 11.sp,
                color = if (unlocked) ColorTextDim else ColorLocked,
                maxLines = 1,
            )

            Spacer(Modifier.height(10.dp))

            // 底部：星级 / 锁定 / 最高分
            if (unlocked) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StarRating(stars = stars)
                    Spacer(Modifier.weight(1f))
                    if (bestScore > 0) {
                        Text("$bestScore 分", fontSize = 10.sp, color = ColorTextDim)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("🔒", fontSize = 16.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "未解锁",
                        fontSize = 11.sp,
                        color = ColorLocked,
                    )
                }
            }
        }
    }
}

/** 三星显示：已获实心、未获空心。 */
@Composable
private fun StarRating(stars: Int) {
    Row {
        repeat(3) { i ->
            Text(
                if (i < stars) "★" else "☆",
                fontSize = 16.sp,
                color = if (i < stars) ColorGold else ColorLocked,
            )
        }
    }
}

/** 目标音序列简述（过长截断）。 */
private fun solfegeLabel(level: Level): String {
    val seq = level.solfege
    return if (seq.size > 6) seq.take(6).joinToString("·") + "…" else seq.joinToString("·")
}
