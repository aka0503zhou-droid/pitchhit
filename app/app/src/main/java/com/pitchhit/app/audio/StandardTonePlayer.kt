package com.pitchhit.app.audio

import com.pitchhit.app.vm.PitchMath
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * 标准音提示播放器：封装 [ToneSink]，提供面向业务层的唱名播放能力。
 *
 * 职责：
 *   - 将唱名（do~si）+ 调性 + 八度解析为标准频率。**默认使用本地纯 Kotlin 计算**
 *     （[PitchMath.standardFrequency]），不依赖 AAR/JNI——原生库加载异常时 JNI 调用会
 *     抛错并被吞掉，导致「点了试听却完全没声音」且无从诊断；
 *   - 单音播放 [playSolfege]；
 *   - 序列播放 [playSolfegeSequence]（关卡开始前的 do-re-mi 引导，音间隔 500ms）；
 *   - **输出采集抑制窗口**（[shouldSuppressCapture]）：从「点击播放」那一刻起，
 *     到播完后再留一段尾音冷却，期间的麦克风帧必须丢弃；
 *   - 播放失败时通过 [onError] 上报原因，由上层显示给用户；
 *   - 所有播放都在单线程后台执行器上串行执行，避免阻塞主线程。
 *
 * ## 为什么抑制窗口要从「点击瞬间」算起
 *
 * 历史缺陷（用户反馈「指针浮动、找不准自己的音」）：早期实现只在 [isPlaying] 为真时丢帧，
 * 而 [isPlaying] 是在**后台任务开始执行后**才置位的。点击音符 → 目标音已经切到新音 →
 * 执行器排队的这几十毫秒里，真实人声仍按**新目标**判定，指针先跳到远处再弹回；
 * 正弦波起音、扬声器尾音又会在播完后继续被麦克风收进去，形成第二次跳动。
 * 现在 [isPlaying] 在提交任务时**同步**置位，并在播完后追加 [TAIL_SUPPRESS_MS]
 * 的冷却期，把「起音—发声—尾音」整段都挡在判定之外。
 */
class StandardTonePlayer(
    private val toneGenerator: ToneSink = ToneGenerator(),
    private val frequencyProvider: (solfege: String, keyRoot: Int, octave: Int) -> Double =
        { solfege, keyRoot, octave -> PitchMath.standardFrequency(keyRoot, solfege, octave) },
    private val toneDurationMs: Int = DEFAULT_TONE_DURATION_MS,
    private val onError: (String) -> Unit = {},
    /** 时钟注入点：单测用假时钟验证冷却窗口，避免依赖真实 wall clock。 */
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {

    companion object {
        /** 单音默认时长。 */
        private const val DEFAULT_TONE_DURATION_MS = 600

        /** 序列播放中相邻两音的间隔。 */
        private const val SEQUENCE_GAP_MS = 500L

        /**
         * 播放结束后的「尾音冷却」时长。
         *
         * 扬声器余振 + 房间混响 + 音频通路缓冲，实测在几十毫秒到两百毫秒量级；
         * 留 400ms 可覆盖常见机型，同时短于一次判定所需的 558ms，
         * 不会让用户觉得「点了音符之后好久都没反应」。
         */
        const val TAIL_SUPPRESS_MS = 400L

        /** 默认音色：纯正弦，最接近调音器标准音。 */
        private val DEFAULT_WAVEFORM = Waveform.SINE
    }

    /** 单线程执行器，保证音按顺序播放。 */
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "StandardTonePlayer").apply { isDaemon = true }
    }

    /** 停止标志：终止正在进行的序列/排队任务。 */
    @Volatile
    private var stopped = false

    /** 是否已释放。页面销毁后仍可能有残留点击把任务投给已关闭的执行器，必须防御。 */
    @Volatile
    private var released = false

    /** 冷却截止时间戳（毫秒）。 */
    @Volatile
    private var suppressUntilMs = 0L

    /**
     * 是否处于「自己正在出声」的状态。
     *
     * 采集侧据此丢弃「自己的扬声器声」：否则麦克风会把标准音录进去，
     * 造成每次开始练习/每推进一个关卡音都白送一次「完美」命中（关卡可自动通关）。
     *
     * 注意语义：从点击播放开始为 true（含执行器排队期），到播放结束才为 false。
     */
    @Volatile
    var isPlaying: Boolean = false
        private set

    /**
     * 采集侧的唯一判断入口：此刻的麦克风帧是否应该丢弃。
     *
     * = 正在出声 **或** 仍处于尾音冷却期。
     *
     * @param now 当前时间戳（毫秒），默认取注入的时钟。
     */
    fun shouldSuppressCapture(now: Long = nowMs()): Boolean = isPlaying || now < suppressUntilMs

    /**
     * 安全提交播放任务：执行器已关闭时不抛 RejectedExecutionException，改为上报错误。
     * 历史页播放闪退的根因即「页面销毁 release 后，残留点击再调 playSolfege」。
     *
     * @return 是否成功入队。返回 false 时调用方必须回滚 [isPlaying]，否则会永久丢帧。
     */
    private fun submit(task: () -> Unit): Boolean {
        if (released) {
            onError("播放器已释放，无法播放")
            return false
        }
        return try {
            // 注意：这里必须是 executor.execute，不能写回 submit（会自我递归 → StackOverflowError）
            executor.execute {
                if (!released) task()
            }
            true
        } catch (_: RejectedExecutionException) {
            onError("播放器已停止，无法播放")
            false
        }
    }

    /** 进入出声窗口：同步置位，使点击那一刻起的采集帧就被丢弃。 */
    private fun beginPlayback(): Boolean {
        if (released) {
            onError("播放器已释放，无法播放")
            return false
        }
        suppressUntilMs = 0L
        isPlaying = true
        return true
    }

    /** 退出出声窗口，并开启尾音冷却。 */
    private fun endPlayback() {
        // 顺序不能反：先立起冷却截止，再撤掉 isPlaying。
        // 反过来的话，两者之间会有一个瞬间「既不播放、也不冷却」，
        // 采集线程恰好落在这一帧就会把扬声器尾音判成用户的声音。
        suppressUntilMs = nowMs() + TAIL_SUPPRESS_MS
        isPlaying = false
    }

    /**
     * 播放一个标准音。
     *
     * @param solfege 唱名，如 "do"、"re"、"mi"。
     * @param keyRoot 调性根音（0=C … 11=B）。
     * @param octave 八度。
     * @param frequency 显式指定频率（Hz）；为 null 时通过 [frequencyProvider] 查询。
     * @param waveform 音色，默认纯正弦。
     */
    @JvmOverloads
    fun playSolfege(
        solfege: String,
        keyRoot: Int,
        octave: Int,
        frequency: Double? = null,
        waveform: Waveform = DEFAULT_WAVEFORM,
    ) {
        stopped = false
        if (!beginPlayback()) return

        val queued = submit task@{
            try {
                if (stopped) return@task
                val freq = frequency ?: frequencyProvider(solfege, keyRoot, octave)
                if (freq <= 0.0) {
                    onError("标准音频率计算失败（$solfege，${keyRoot}调，第${octave}八度）")
                    return@task
                }
                if (!toneGenerator.playTone(freq, toneDurationMs, waveform)) {
                    onError(toneGenerator.lastError ?: "标准音播放失败")
                }
            } finally {
                endPlayback()
            }
        }
        if (!queued) endPlayback()
    }

    /**
     * A/B 对比播放：先标准音，再用户当时唱的音（按记录频率合成）。
     *
     * 历史记录没有保存原始录音，但频率已足够用合成音复现当时的音高，
     * 让用户直接听出「标准 vs 我唱的」的差别。两个音在同一后台任务里串行播放，
     * 抑制窗口覆盖整个对比过程，避免被麦克风误采。
     */
    fun playComparison(standardFreq: Double, userFreq: Double) {
        if (standardFreq <= 0.0 || userFreq <= 0.0) {
            onError("这条记录缺少可回放的频率，无法对比")
            return
        }
        stopped = false
        if (!beginPlayback()) return

        val queued = submit task@{
            try {
                val okStandard = toneGenerator.playTone(standardFreq, toneDurationMs, DEFAULT_WAVEFORM)
                if (!okStandard) {
                    onError(toneGenerator.lastError ?: "标准音播放失败")
                    return@task
                }
                try {
                    Thread.sleep(SEQUENCE_GAP_MS)
                } catch (_: InterruptedException) {
                    return@task
                }
                if (stopped) return@task
                if (!toneGenerator.playTone(userFreq, toneDurationMs, DEFAULT_WAVEFORM)) {
                    onError(toneGenerator.lastError ?: "对比音播放失败")
                }
            } finally {
                endPlayback()
            }
        }
        if (!queued) endPlayback()
    }

    /**
     * 依次播放一串唱名（如 do-re-mi），每个音之间间隔 500ms。
     * 用于关卡开始前的引导提示。
     *
     * 抑制窗口覆盖**整段序列**（含音之间的间隔）：历史上的实现只在每个音发声时置位，
     * 间隔的 500ms 里采集是开着的，用户跟着哼会被按「下一个目标音」判定，凭空扣分。
     */
    fun playSolfegeSequence(solfegeList: List<String>, keyRoot: Int, octave: Int) {
        if (solfegeList.isEmpty()) return
        stopped = false
        if (!beginPlayback()) return

        val queued = submit task@{
            try {
                for (solfege in solfegeList) {
                    if (stopped) break

                    val freq = frequencyProvider(solfege, keyRoot, octave)
                    if (freq > 0.0) {
                        val ok = toneGenerator.playTone(freq, toneDurationMs, DEFAULT_WAVEFORM)
                        if (!ok) {
                            onError(toneGenerator.lastError ?: "标准音播放失败")
                            break
                        }
                    }

                    if (stopped) break
                    try {
                        Thread.sleep(SEQUENCE_GAP_MS)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                endPlayback()
            }
        }
        if (!queued) endPlayback()
    }

    /** 中断当前播放并终止序列。 */
    fun stop() {
        stopped = true
        toneGenerator.stop()
        // 停止也可能留下余振，同样给一个短冷却，避免「刚停就判」。
        isPlaying = false
        suppressUntilMs = nowMs() + TAIL_SUPPRESS_MS
    }

    /** 释放后台线程与音频资源。可重复调用。 */
    fun release() {
        if (released) return
        released = true
        stop()
        executor.shutdownNow()
    }
}
