package com.pitchhit.app.vm

/**
 * 显示用音分处理（纯 Kotlin，可 JVM 单测）。
 *
 * ## 设计原则：**先保证跟手，再顺手去毛刺**
 *
 * 用户两轮反馈把这个取舍说得很清楚：
 *   - 「浮动，找不准自己的音在哪里」→ 单帧读数会突然跳几十音分（倍频互串/爆音），光箭瞬移；
 *   - 「控制不了在靶心，那版好用，有一个控制自己声音的过程」→ 加指数平滑后光箭有惯性、
 *     跟不上嘴，人就没法靠它一点点把声音推到准的位置。
 *
 * 所以这里**只做中值滤波，不做低通/指数平滑**：
 *   - 中值（窗口 [window] 帧）能吃掉孤立的单帧尖峰——这正是「瞬移」的唯一来源；
 *   - 中值**不引入持续滞后**：声音真的往上走，1~2 帧内就跟上，嘴和光箭基本同步；
 *   - `alpha` 保留为接口（1.0 = 纯中值，即不额外平滑）。默认就是 1.0，不要再调低：
 *     低通会让「控制声音」的过程失去反馈，这是产品手感问题，不是精度问题。
 *
 * @param window 中值滤波窗口帧数，默认 3（诚实的去尖峰，不拖手）。
 * @param alpha 额外的指数平滑系数；1.0 表示不做二次平滑（推荐）。
 */
class CentsSmoother(
    private val window: Int = DEFAULT_WINDOW,
    private val alpha: Double = DEFAULT_ALPHA,
) {

    companion object {
        /** 窗口 3 帧 ≈ 0.56 秒：足够滤掉 1 帧异常，又不至于把手感拖慢。 */
        const val DEFAULT_WINDOW = 3

        /** 默认不做二次平滑，保证光箭与嘴同步。 */
        const val DEFAULT_ALPHA = 1.0

        /** 平滑前的粗裁剪范围：超出这个范围的读数视为异常，避免污染中值窗口。 */
        const val CLAMP_CENTS = 200.0
    }

    init {
        require(window >= 1) { "window 必须 >= 1" }
        require(alpha > 0.0 && alpha <= 1.0) { "alpha 必须落在 (0, 1]" }
    }

    private val recent = ArrayDeque<Double>()

    /** 当前输出值；未收到任何读数时为 null。 */
    var value: Double? = null
        private set

    /** 是否已经有过读数（UI 决定光箭是否该出现在音轨上）。 */
    val hasReading: Boolean get() = value != null

    /**
     * 喂入一帧原始音分，返回用于显示的值。
     */
    fun push(rawCents: Double): Double {
        val clamped = rawCents.coerceIn(-CLAMP_CENTS, CLAMP_CENTS)
        recent.addLast(clamped)
        while (recent.size > window) recent.removeFirst()

        val median = recent.sorted()[recent.size / 2]
        val prev = value
        // alpha = 1.0 时等价于直接取中值：跟手优先
        val next = if (prev == null) median else prev + (median - prev) * alpha
        value = next
        return next
    }

    /**
     * 清空全部历史。
     *
     * 用于换目标音、重新开局。**必须在换音时清**：否则新音的第一帧会带着
     * 上一个音的中值（窗口里还有旧读数），光箭会「从上一个音滑过来」。
     */
    fun reset() {
        recent.clear()
        value = null
    }
}
