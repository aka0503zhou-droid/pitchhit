package com.pitchhit.app.vm

import java.io.ByteArrayOutputStream

/**
 * 把连续到达的 PCM 字节流切成「分析窗口」，支持 1/2 重叠滑动（纯 Kotlin，可 JVM 单测）。
 *
 * ## 为什么单独抽出来
 *
 * 这段逻辑原本内联在 `PitchViewModel.processFrame()` 里，运行在音频线程上，无法测试；
 * 而它一旦算错，用户看到的是「完全没读数」或「读数卡住不动」——是最难排查的一类故障。
 * 抽成纯函数组件后，可以用任意分块方式喂数据，逐窗口校验偏移与长度。
 *
 * ## 术语
 *
 * - **window**：一次音高分析需要的采样长度（8192 采样 = 32768 字节 float32）。
 *   它决定**精度**（FFT/ YIN 需要足够长的信号）；
 * - **hop**：相邻两次分析之间的前进量（默认 window/2 = 4096 采样 ≈ 93ms）。
 *   它决定**跟手程度**（读数多久刷新一次）。
 *
 * 早期实现 hop = window，等于「分析一次吃掉整帧」，读数 186ms 才更新一次；
 * 用户推声音时画面像跳格，无法细调。解耦后精度不变、刷新率翻倍。
 *
 * @param windowBytes 窗口字节数。
 * @param hopBytes 每次前进的字节数，默认半个窗口（50% 重叠）。
 * @param maxBufferedWindows 缓冲上限（以窗口数为单位）。处理跟不上采集时只保留最新一个窗口，
 *        宁可丢旧数据也不要判到几秒前的声音。
 */
class PitchWindowSlicer(
    val windowBytes: Int,
    val hopBytes: Int = windowBytes / 2,
    private val maxBufferedWindows: Int = 2,
) {

    init {
        require(windowBytes > 0) { "windowBytes 必须 > 0" }
        require(hopBytes in 1..windowBytes) { "hopBytes 必须落在 1..windowBytes" }
        require(maxBufferedWindows >= 1) { "maxBufferedWindows 必须 >= 1" }
    }

    private val buffer = ByteArrayOutputStream()

    /** 当前缓冲的字节数（供诊断/单测）。 */
    val bufferedBytes: Int get() = buffer.size()

    /**
     * 喂入一段任意长度的 PCM 字节（AudioRecord 的 read 长度并不固定，
     * 可能是 16KB，也可能是别的值），按 hop 依次回调就绪的窗口。
     *
     * 回调/抛出的窗口长度恒为 [windowBytes]，调用方可以直接交给原生检测器。
     */
    fun feed(chunk: ByteArray, onWindow: (ByteArray) -> Unit) {
        if (chunk.isEmpty()) return
        buffer.write(chunk, 0, chunk.size)

        // 积压保护：缓冲过多说明处理落后于采集，只保留最新一个窗口
        val cap = windowBytes * maxBufferedWindows
        if (buffer.size() > cap) {
            val all = buffer.toByteArray()
            buffer.reset()
            buffer.write(all, all.size - windowBytes, windowBytes)
        }

        while (buffer.size() >= windowBytes) {
            val all = buffer.toByteArray()
            onWindow(all.copyOfRange(0, windowBytes))
            // 只前进一个 hop，保留重叠部分
            buffer.reset()
            buffer.write(all, hopBytes, all.size - hopBytes)
        }
    }

    /** 清空缓冲（进入/退出标准音播放抑制窗口、重开局时调用）。 */
    fun reset() {
        buffer.reset()
    }
}
