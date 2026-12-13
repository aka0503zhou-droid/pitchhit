package com.pitchhit.app.diag

import com.pitchhit.app.audio.PcmConvert
import com.pitchhit.app.audio.ToneWaveform
import com.pitchhit.app.audio.Waveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 自检信号工具单测：自检本身也必须可验证，否则「体检通过」没有意义。 */
class DiagSignalTest {

    @Test
    fun `PCM16 转字节使用小端序`() {
        val bytes = DiagSignal.shortArrayToBytes(shortArrayOf(0x0102, -1))
        assertEquals(4, bytes.size)
        assertEquals(0x02.toByte(), bytes[0])
        assertEquals(0x01.toByte(), bytes[1])
        assertEquals((-1).toByte(), bytes[2])
        assertEquals((-1).toByte(), bytes[3])
    }

    @Test
    fun `RMS 计算正确`() {
        val buf = ByteBuffer.allocate(4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(4) { buf.putFloat(0.5f) }
        assertEquals(0.5f, DiagSignal.rmsOfF32Bytes(buf.array()), 1e-6f)
    }

    @Test
    fun `静音与非有限值返回零`() {
        assertEquals(0f, DiagSignal.rmsOfF32Bytes(ByteArray(8)), 1e-9f)
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        buf.putFloat(Float.NaN).putFloat(Float.NaN)
        assertEquals(0f, DiagSignal.rmsOfF32Bytes(buf.array()), 1e-9f)
    }

    @Test
    fun `合成 440Hz 帧经转换后电平非零`() {
        val pcm = ToneWaveform.generate(440.0, 8192, 44100, Waveform.SINE)
        val f32 = PcmConvert.pcm16ToF32Bytes(DiagSignal.shortArrayToBytes(pcm))
        val rms = DiagSignal.rmsOfF32Bytes(f32)
        assertTrue("合成信号不应是静音，实际 RMS=$rms", rms > 0.3f)
    }
}
