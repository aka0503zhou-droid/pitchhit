package com.pitchhit.app.audio

/**
 * 标准音音色。
 *
 * 独立于 [ToneGenerator] 定义，使波形生成逻辑可以脱离 Android 框架单独测试。
 */
enum class Waveform {
    /** 纯正弦波，最接近调音器的纯净标准音。 */
    SINE,

    /** 三角波，含少量谐波，听感柔和。 */
    TRIANGLE,

    /** 方波，谐波丰富，听感明亮、辨识度高。 */
    SQUARE,
}
