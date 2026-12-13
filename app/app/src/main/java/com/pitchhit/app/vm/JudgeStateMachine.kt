package com.pitchhit.app.vm

/**
 * 判定防抖状态机（纯 Kotlin，无 Android 依赖，可在 JVM 上单测）。
 *
 * ## 时间基准是「hop」不是「窗口」
 *
 * 音高分析窗口是 8192 采样 @44.1kHz（≈186ms），但读数并不是 186ms 才更新一次——
 * 采集采用 **1/2 重叠滑动窗口**（每 93ms 出新读数）。这是「跟手」的关键：
 * 窗口决定精度，hop 决定响应速度，两者必须解耦。
 *
 * 因此本类的时间步长是 hop（[HOP_MILLIS] = 93ms），默认需要连续 [DEFAULT_REQUIRED_FRAMES]
 * = 6 个 hop 才判定，合计仍是 558ms（约 0.6 秒），对用户的承诺没有变。
 *
 * 实时音高读数每个 hop 刷新；「得分 / 连击 / 历史」这类离散事件必须等结果稳定
 * 若干 hop 才触发一次，否则颤音与瞬时噪声会造成重复加分或漏判。
 *
 * @param requiredFrames 触发判定所需的连续稳定 hop 数（默认 6，合计 558ms）。
 * @param hopMillis 单个 hop 的音频时长（默认 93ms = 4096 采样 @44.1kHz）。
 * @param isSilent 判断某个结果是否代表「未检测到音高」。
 */
class JudgeStateMachine<T>(
    val requiredFrames: Int = DEFAULT_REQUIRED_FRAMES,
    val hopMillis: Int = HOP_MILLIS,
    private val isSilent: (T) -> Boolean = { false },
) {
    companion object {
        /** 4096 / 44100 * 1000 ≈ 92.9ms，取整 93ms。 */
        const val HOP_MILLIS = 93

        /** 分析窗口 8192 采样 ≈ 186ms（= 2 个 hop）。 */
        const val WINDOW_MILLIS = 186

        /** 6 × 93 = 558ms ≈ 0.6 秒，与「保持约 0.6 秒」的文案一致。 */
        const val DEFAULT_REQUIRED_FRAMES = 6
    }

    /** 一帧的输入输出快照，UI 与判定逻辑都只读这个值。 */
    data class Tick<T>(
        val grade: T,
        /** 本帧是否应触发一次离散判定（命中/合格/脱靶）。 */
        val shouldJudge: Boolean,
        /** 当前连续稳定 hop 数；静音为 0，触发后继续累计但不再重复触发。 */
        val holdFrames: Int,
        /** 0f..1f，进度条用；达到 1 表示「这一口气已经被判定」。 */
        val holdProgress: Float,
        /** 当前已稳定保持的毫秒数（封顶 requiredMillis）。 */
        val holdMillis: Int,
        /** 判定所需毫秒数。 */
        val requiredMillis: Int,
        /** 本帧刚好完成判定（仅触发帧为 true）。 */
        val justCompleted: Boolean,
    )

    /** 判定所需毫秒数。 */
    val requiredMillis: Int get() = requiredFrames * hopMillis

    init {
        require(requiredFrames > 0) { "requiredFrames 必须 > 0" }
        require(hopMillis > 0) { "hopMillis 必须 > 0" }
    }

    private var holdFrames = 0
    private var lastGrade: T? = null
    private var triggered = false

    /** 开始新一局 / 切换目标音时清空历史保持状态。 */
    fun reset() {
        holdFrames = 0
        lastGrade = null
        triggered = false
    }

    /**
     * 喂入当前 hop 的判定结果。
     *
     * - 静音：计数清零，不触发，UI 显示「请发声」；
     * - 结果变化（跨桶）：计数清零并解除触发锁，换状态后能再次判定；
     * - 连续同结果达到 [requiredFrames] 个 hop：触发一次并上锁；
     * - 触发后继续同结果：只刷新实时读数，不重复触发。
     */
    fun tick(grade: T): Tick<T> {
        if (isSilent(grade)) {
            holdFrames = 0
            lastGrade = grade
            triggered = false
            return Tick(
                grade = grade,
                shouldJudge = false,
                holdFrames = 0,
                holdProgress = 0f,
                holdMillis = 0,
                requiredMillis = requiredMillis,
                justCompleted = false,
            )
        }

        if (grade != lastGrade) {
            holdFrames = 0
            lastGrade = grade
            triggered = false
        }
        holdFrames++

        val capped = minOf(holdFrames, requiredFrames)
        val shouldJudge = !triggered && holdFrames >= requiredFrames
        if (shouldJudge) triggered = true

        return Tick(
            grade = grade,
            shouldJudge = shouldJudge,
            holdFrames = holdFrames,
            holdProgress = capped.toFloat() / requiredFrames.toFloat(),
            holdMillis = capped * hopMillis,
            requiredMillis = requiredMillis,
            justCompleted = shouldJudge,
        )
    }
}
