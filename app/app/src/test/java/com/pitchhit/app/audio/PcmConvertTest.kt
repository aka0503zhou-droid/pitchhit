package com.pitchhit.app.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * JNI 数据格式契约测试：PCM 16-bit → float32 小端。
 *
 * Go 侧 bridge.bytesToF32 按小端 float32 解析。若字节序/归一化写错，
 * 引擎收到的是噪声或全零，症状是「怎么唱都没反应」，且没有任何异常可捕获。
 */
class PcmConvertTest {

    private fun f32LE(bytes: ByteArray): FloatArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) out[i] = buf.float
        return out
    }

    private fun pcm16(vararg samples: Short): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it) }
        return buf.array()
    }

    @Test
    fun `输出长度是输入的两倍字节数`() {
        val out = PcmConvert.pcm16ToF32Bytes(pcm16(0, 1, 2, 3))
        assertEquals(4 * 4, out.size)
    }

    @Test
    fun `半量程与满量程归一化正确`() {
        val out = f32LE(PcmConvert.pcm16ToF32Bytes(pcm16(16384, -16384, 32767, -32768)))
        assertEquals(0.5f, out[0], 1e-6f)
        assertEquals(-0.5f, out[1], 1e-6f)
        assertTrue("正向满量程应 ≈ 0.99997，实际 ${out[2]}", out[2] in 0.999f..1.0f)
        assertEquals(-1.0f, out[3], 1e-9f)
    }

    @Test
    fun `字节序为小端（与 Go 侧 binary LittleEndian 对齐）`() {
        // 0x4000 = 16384 → float 0.5f = 0x3F000000，小端字节序为 00 00 00 3F
        val out = PcmConvert.pcm16ToF32Bytes(pcm16(0x4000))
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 0x3F), out)
    }

    @Test
    fun `全零输入输出全零（静音不被放大）`() {
        val out = PcmConvert.pcm16ToF32Bytes(ByteArray(8192))
        assertTrue("全零输入不应产生非零采样", out.all { it == 0.toByte() })
    }

    @Test
    fun `奇数长度不崩溃（丢弃半个采样）`() {
        val out = PcmConvert.pcm16ToF32Bytes(byteArrayOf(0, 0, 0))
        assertEquals(4, out.size)
    }

    @Test
    fun `8192 采样帧转出 32768 字节（与引擎帧长对齐）`() {
        val pcm = ByteArray(8192 * 2)
        val out = PcmConvert.pcm16ToF32Bytes(pcm)
        assertEquals(8192 * 4, out.size)
    }
}
