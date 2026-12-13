package com.pitchhit.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pitchhit.app.achievement.AchievementScreen
import com.pitchhit.app.diag.DiagnosticsScreen
import com.pitchhit.app.history.HistoryScreen
import com.pitchhit.app.history.ProgressScreen
import com.pitchhit.app.level.LevelScreen
import com.pitchhit.app.level.LevelViewModel
import com.pitchhit.app.onboarding.OnboardingManager
import com.pitchhit.app.onboarding.OnboardingScreen
import com.pitchhit.app.ui.PitchScreen
import com.pitchhit.app.vm.PitchViewModel

/**
 * 应用主 Activity。
 *
 * 使用简单的页面枚举做导航（避免引入 navigation-compose 依赖）：
 *   PRACTICE  → 练习主界面（核心玩法）
 *   LEVEL     → 关卡选择
 *   ACHIEVEMENT → 成就墙
 *   HISTORY    → 练习记录（重听对比）
 *   DIAG       → 自助体检（引擎/扬声器/麦克风）
 *   PROGRESS   → 长期进步趋势
 */
class MainActivity : ComponentActivity() {

    /** 录音权限状态：null=尚未询问，true=已授予，false=已拒绝。 */
    private val permissionGranted = mutableStateOf<Boolean?>(null)

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionGranted.value = granted
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 不再一进 App 就弹权限框：先看引导、再由用户主动触发请求，
        // 否则用户还没看懂用法就被系统对话框打断。
        permissionGranted.value =
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        setContent {
            val vm: PitchViewModel = viewModel()
            val onboarding = remember { OnboardingManager.get(this@MainActivity) }
            var showOnboarding by remember { mutableStateOf(onboarding.shouldShow()) }

            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF00E676),
                background = Color(0xFF0B1026),
                surface = Color(0xFF141B33),
                onBackground = Color.White,
            )) {
                Box(Modifier.fillMaxSize()) {
                    AppRoot(
                        vm = vm,
                        permissionDenied = permissionGranted.value == false,
                        onOpenSettings = { openAppSettings() },
                        onRequestPermission = { requestMicrophonePermission() },
                    )
                    // 首次启动覆盖层：三步讲清听→唱→看结果，完成后不再打扰
                    if (showOnboarding) {
                        OnboardingScreen(
                            onDone = {
                                onboarding.markShown()
                                showOnboarding = false
                                // 引导看完后再请求权限，用户此时已知为什么要麦克风
                                if (permissionGranted.value != true) requestMicrophonePermission()
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 用户可能刚从系统设置返回，重新核对权限状态以更新提示。
        permissionGranted.value =
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    /** 由用户主动触发权限请求（引导结束 / 点开始练习）。 */
    private fun requestMicrophonePermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permissionGranted.value = true
            return
        }
        requestPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** 跳转到本应用的系统设置页，引导用户手动开启麦克风权限。 */
    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        startActivity(intent)
    }
}

/**
 * 页面导航根容器。
 */
private enum class Page { PRACTICE, LEVEL, ACHIEVEMENT, HISTORY, DIAG, PROGRESS }

@Composable
private fun AppRoot(
    vm: PitchViewModel,
    permissionDenied: Boolean = false,
    onOpenSettings: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
) {
    var currentPage by remember { mutableStateOf(Page.PRACTICE) }
    // 与 LevelScreen 共享同一 Activity 作用域实例，用于通关后持久化星级
    val levelVm: LevelViewModel = viewModel()

    // 离开练习页立即暂停采集：ViewModel 是 Activity 作用域的，页面切走后
    // 采集与判定并不会自己停，会在后台判分扣血、写历史，还占着麦克风
    // （自检页要独占麦克风，会直接测不过）。
    LaunchedEffect(currentPage) {
        if (currentPage != Page.PRACTICE) vm.pauseRecording()
    }

    // 切到后台（锁屏/接电话/回桌面）也停：麦克风不该在看不见的时候还开着。
    // 回来后不自动续录——用户需要明确按一次「开始练习」，这比悄悄恢复更诚实。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.pauseRecording()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when (currentPage) {
        Page.PRACTICE -> PitchScreen(
            vm = vm,
            onOpenLevel = { currentPage = Page.LEVEL },
            onOpenAchievement = { currentPage = Page.ACHIEVEMENT },
            onOpenHistory = { currentPage = Page.HISTORY },
            onOpenDiag = { currentPage = Page.DIAG },
            onLevelComplete = { levelId, stars, score ->
                levelVm.saveResult(levelId, stars, score)
            },
            permissionDenied = permissionDenied,
            onOpenSettings = onOpenSettings,
            onRequestPermission = onRequestPermission,
        )
        Page.LEVEL -> LevelScreen(
            onLevelSelected = { levelId ->
                // 加载关卡并回到练习页
                vm.loadLevel(levelId)
                currentPage = Page.PRACTICE
            },
            onBack = { currentPage = Page.PRACTICE },
        )
        Page.ACHIEVEMENT -> AchievementScreen(
            onBack = { currentPage = Page.PRACTICE },
        )
        Page.HISTORY -> HistoryScreen(
            onBack = { currentPage = Page.PRACTICE },
            onOpenProgress = { currentPage = Page.PROGRESS },
        )
        Page.PROGRESS -> ProgressScreen(
            onBack = { currentPage = Page.HISTORY },
        )
        Page.DIAG -> DiagnosticsScreen(
            onBack = { currentPage = Page.PRACTICE },
        )
    }
}
