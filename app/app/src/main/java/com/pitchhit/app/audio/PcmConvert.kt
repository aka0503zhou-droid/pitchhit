package com.pitchhit.app.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * PCM 16-bit → float32 小端字节转换。
 *
 * 这是 Kotlin 与 Go 引擎之间**唯一的数据格式契约**（Go 侧 `bridge.bytesToF32` 按
 * 小端 float32 解析，取值 [-1, 1]）。字节序写错或归一化除数写错，引擎收到的就是
 * 一堆噪声或全零，表现正好是「怎么唱都没反应/永远不准」，且不会有任何异常抛出。
 * 因此把它抽成纯函数，用 JVM 测试锁死字节级行为。
 */
object PcmConvert {

    /** 16-bit 满量程（负半轴 -32768 归一化为 -1.0）。 */
    private const val FULL_SCALE = 32768.0f

    /**
     * 将 PCM 16-bit 字节转为 float32 小端字节（供 Go 引擎使用）。
     * 采样值从 [-32768, 32767] 归一化到 [-1.0, 1.0]。
     *
     * 输出长度 = 输入长度 / 2 * 4（单声道、无交织）。
     */
    fun pcm16ToF32Bytes(pcm16: ByteArray): ByteArray {
        val sampleCount = pcm16.size / 2
        val out = ByteBuffer.allocate(sampleCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        val inBuf = ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val s = inBuf.short.toFloat()
            out.putFloat(s / FULL_SCALE)
        }
        return out.array()
    }
}
