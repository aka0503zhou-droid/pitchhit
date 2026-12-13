package com.pitchhit.app.diag

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 自检用的纯 Kotlin 信号工具（无 Android 依赖，可 JVM 单测）。
 *
 * 自检要回答三件事：扬声器能否出声、麦克风能否收到声、原生引擎能否算对音高。
 * 其中「合成 440Hz 帧喂给引擎」和「麦克风能量计算」都依赖这里的字节契约，
 * 与 App 主链路使用同一套 float32 小端格式。
 */
object DiagSignal {

    /** ShortArray(PCM16) → 小端字节，供 PcmConvert 转成引擎输入。 */
    fun shortArrayToBytes(samples: ShortArray): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it) }
        return buf.array()
    }

    /**
     * 计算 float32 小端字节流的 RMS（0~1）。
     * 用于麦克风电平条：用户说话时条应明显跳动，静音时接近 0。
     */
    fun rmsOfF32Bytes(bytes: ByteArray): Float {
        if (bytes.size < 4) return 0f
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        var count = 0
        while (buf.remaining() >= 4) {
            val v = buf.float
            if (v.isFinite()) {
                sum += v.toDouble() * v
                count++
            }
        }
        if (count == 0) return 0f
        return sqrt(sum / count).toFloat().coerceIn(0f, 1f)
    }
}
