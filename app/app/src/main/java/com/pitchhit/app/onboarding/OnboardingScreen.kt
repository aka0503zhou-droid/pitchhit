package com.pitchhit.app.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ColorBg = Color(0xFF0B1026)
private val ColorOk = Color(0xFF00E676)
private val ColorGold = Color(0xFFFFD740)
private val ColorDim = Color(0xFF8A94B0)

/** 首次使用引导：三步讲清「听 → 唱 → 看结果」，看完不再打扰。 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pages = OnboardingPages.pages
    var index by remember { mutableStateOf(0) }
    val page = pages[index.coerceIn(0, pages.lastIndex)]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .statusBarsPadding()
            .padding(24.dp),
    ) {
        // 右上角跳过
        TextButton(
            onClick = onDone,
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Text("跳过", fontSize = 13.sp, color = ColorDim)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = index,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboarding-page",
            ) { i ->
                val p = pages[i]
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(p.emoji, fontSize = 72.sp)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        p.title,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        p.body,
                        fontSize = 15.sp,
                        color = ColorDim,
                        textAlign = TextAlign.Center,
                        lineHeight = 24.sp,
                    )
                    Spacer(Modifier.height(20.dp))
                    androidx.compose.material3.Surface(
                        color = ColorGold.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            "💡 ${p.tip}",
                            modifier = Modifier.padding(14.dp),
                            fontSize = 13.sp,
                            color = ColorGold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Spacer(Modifier.height(36.dp))

            // 页码圆点
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pages.indices.forEach { i ->
                    androidx.compose.material3.Surface(
                        modifier = Modifier
                            .width(if (i == index) 24.dp else 8.dp)
                            .height(8.dp),
                        color = if (i == index) ColorOk else ColorDim.copy(alpha = 0.4f),
                        shape = CircleShape,
                    ) {}
                }
            }
        }

        // 底部操作区
        Column(modifier = Modifier.align(Alignment.BottomCenter)) {
            Button(
                onClick = {
                    if (index < pages.lastIndex) index++ else onDone()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ColorOk,
                    contentColor = ColorBg,
                ),
            ) {
                Text(
                    if (index < pages.lastIndex) "下一步" else "开始使用",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (index > 0) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { index-- },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                ) {
                    Text("上一步", fontSize = 14.sp, color = ColorDim)
                }
            }
        }
    }
}
