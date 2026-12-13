package com.pitchhit.app.achievement

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 暗夜霓虹风格配色（与主界面 PitchScreen 保持一致）
private val ColorBg = Color(0xFF0B1026)          // 深空蓝黑
private val ColorCardUnlocked = Color(0xFF1A2340) // 已解锁卡片
private val ColorCardLocked = Color(0xFF111731)   // 未解锁卡片
private val ColorTextDim = Color(0xFF8A94B0)      // 次级文字
private val ColorBorderLocked = Color(0xFF2A3352) // 未解锁边框
private val ColorPerfect = Color(0xFF00E676)      // 音准绿
private val ColorGold = Color(0xFFFFD740)         // 完美金

/** 稀有度 → 边框颜色映射。 */
private fun rarityColor(rarity: Rarity): Color = when (rarity) {
    Rarity.COMMON -> ColorTextDim
    Rarity.RARE -> ColorPerfect
    Rarity.EPIC -> Color(0xFFB388FF)   // 史诗紫
    Rarity.LEGENDARY -> ColorGold
}

/**
 * 成就墙（P3）。
 *
 * @param onBack 返回回调
 */
@Composable
fun AchievementScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { AchievementManager.get(context) }
    val unlocked by manager.unlocked.collectAsState()
    val unlockedCount = unlocked.size
    val total = AllAchievements.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .statusBarsPadding(),
    ) {
        // 顶栏：返回 + 标题 + 进度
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
                    "成就墙",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    "已解锁 $unlockedCount / $total",
                    fontSize = 12.sp,
                    color = ColorTextDim,
                )
            }
        }

        // 解锁进度条
        LinearProgressIndicator(
            progress = { unlockedCount.toFloat() / total.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(6.dp),
            color = ColorGold,
            trackColor = ColorCardUnlocked,
        )

        Spacer(Modifier.height(12.dp))

        // 成就网格
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(AllAchievements, key = { it.id }) { achievement ->
                AchievementCard(
                    achievement = achievement,
                    unlocked = achievement.id in unlocked,
                )
            }
        }
    }
}

/**
 * 单个成就卡片。
 *
 * 已解锁：稀有度彩色边框 + 高亮背景 + 彩色 emoji；
 * 未解锁：暗灰边框 + 深色背景 + emoji 剪影（低透明度）+ 解锁条件文字。
 */
@Composable
private fun AchievementCard(achievement: Achievement, unlocked: Boolean) {
    val rarity = rarityColor(achievement.rarity)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (unlocked) ColorCardUnlocked else ColorCardLocked,
        ),
        border = BorderStroke(
            width = 2.dp,
            color = if (unlocked) rarity else ColorBorderLocked,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // emoji：未解锁时降透明度，形成剪影效果
            Text(
                text = achievement.emoji,
                fontSize = 40.sp,
                modifier = Modifier.alpha(if (unlocked) 1f else 0.22f),
            )

            Spacer(Modifier.height(8.dp))

            // 名称
            Text(
                text = achievement.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (unlocked) Color.White else ColorTextDim,
            )

            // 稀有度标签（解锁后显示对应颜色）
            Text(
                text = achievement.rarity.label,
                fontSize = 10.sp,
                color = if (unlocked) rarity else ColorTextDim,
            )

            Spacer(Modifier.height(6.dp))

            // 解锁条件文字
            Text(
                text = achievement.description,
                fontSize = 11.sp,
                color = ColorTextDim,
                textAlign = TextAlign.Center,
            )

            // 未解锁提示
            if (!unlocked) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "🔒 未解锁",
                    fontSize = 10.sp,
                    color = ColorTextDim,
                )
            }
        }
    }
}
