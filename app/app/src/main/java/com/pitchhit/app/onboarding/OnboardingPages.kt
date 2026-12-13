package com.pitchhit.app.onboarding

/**
 * 首次使用引导的静态页面内容（纯 Kotlin，可 JVM 单测）。
 *
 * 这三步来自真实用户反馈的高频困惑：
 *   1. 不知道标准音怎么播（后来改成点音符自动播）；
 *   2. 不知道要唱多久（后来加了保持进度条）；
 *   3. 不知道结果在哪、错了怎么看（读数面板 + 历史 A/B 对比）。
 */
data class OnboardingPage(
    val emoji: String,
    val title: String,
    val body: String,
    val tip: String,
)

object OnboardingPages {
    val pages: List<OnboardingPage> = listOf(
        OnboardingPage(
            emoji = "🎵",
            title = "先听标准音",
            body = "点下方的 do / re / mi 任意音符，App 会自动播放这个音的标准音。换调性、换八度也会自动重播。",
            tip = "听两遍，用耳朵记住这个音高——听得准，才唱得准。",
        ),
        OnboardingPage(
            emoji = "🎤",
            title = "唱出来，保持约 0.6 秒",
            body = "点「开始练习」后，对着麦克风唱刚才那个音，保持约 0.6 秒。屏幕上的进度条走满即完成一次判定，不用唱很长。",
            tip = "男声唱低八度也算对；音级对了但差八度会单独提示你。",
        ),
        OnboardingPage(
            emoji = "🎯",
            title = "看结果，找差异",
            body = "实时面板会显示命中/偏高/偏低及音分偏差。停止练习可看本局结算；历史记录里点任意一条能重听对比。",
            tip = "遇到问题进「🔧 自检」，分别验证引擎、扬声器和麦克风。",
        ),
    )
}
