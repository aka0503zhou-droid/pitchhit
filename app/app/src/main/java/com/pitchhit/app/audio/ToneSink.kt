package com.pitchhit.app.audio

/**
 * 标准音输出端抽象。
 *
 * 抽出接口的唯一目的是**可测**：[StandardTonePlayer] 里真正容易出错的是
 * 「播放窗口 → 采集抑制窗口」这段时序（点击瞬间起算、播完再加尾音冷却），
 * 而真机上的 [ToneGenerator] 依赖 AudioTrack，JVM 单测无法构造。
 * 有了这层接口，单测可以注入一个不碰音频硬件的假实现 + 假时钟，
 * 精确验证「什么时候必须丢掉麦克风帧」。
 */
interface ToneSink {

    /** 最近一次播放失败的原因；成功时为 null。 */
    val lastError: String?

    /**
     * 播放一个指定频率、时长、音色的音（阻塞调用）。
     *
     * @return true 表示已成功播完；false 表示失败，原因见 [lastError]。
     */
    fun playTone(frequency: Double, durationMs: Int, waveform: Waveform): Boolean

    /** 中断当前正在播放的音。可在任意线程调用。 */
    fun stop()
}
