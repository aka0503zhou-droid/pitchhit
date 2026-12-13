package com.pitchhit.app.vm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滑动窗口切分测试。
 *
 * 这段逻辑决定「读数多久刷新一次」以及「交给检测器的窗口是否对齐」，
 * 算错的表现是「完全没读数」或「读数卡住」，真机上极难定位，必须在这里钉死。
 */
class PitchWindowSlicerTest {

    /** 造一段内容可辨认的字节流：第 i 个字节的值 = (offset + i) % 256。 */
    private fun bytes(count: Int, offset: Int = 0): ByteArray =
        ByteArray(count) { ((offset + it) % 256).toByte() }

    @Test
    fun `凑满一个窗口才回调一次`() {
        val slicer = PitchWindowSlicer(windowBytes = 8, hopBytes = 4)
        val windows = mutableListOf<ByteArray>()

        slicer.feed(bytes(7), windows::add)
        assertTrue("不足一个窗口不应回调", windows.isEmpty())

        slicer.feed(bytes(1, offset = 7), windows::add)
        assertEquals("凑满 8 字节应回调 1 个窗口", 1, windows.size)
        assertEquals(8, windows[0].size)
        assertArrayEquals(bytes(8), windows[0])
    }

    @Test
    fun `每前进一个 hop 就出一个窗口，前后半窗重叠`() {
        val slicer = PitchWindowSlicer(windowBytes = 8, hopBytes = 4)
        val windows = mutableListOf<ByteArray>()

        // 一次喂 11 字节：只够 1 个完整窗口（0..7），剩 4..10
        slicer.feed(bytes(11), windows::add)
        assertEquals(1, windows.size)
        assertArrayEquals(bytes(8), windows[0])

        // 再喂 1 字节（11）：缓冲变成 4..11 共 8 字节 → 出窗口 4..11
        slicer.feed(bytes(1, offset = 11), windows::add)
        assertEquals(2, windows.size)
        assertArrayEquals("第二个窗口应与第一个重叠后半段", bytes(8, offset = 4), windows[1])
    }

    @Test
    fun `逐字节喂入与整块喂入结果一致`() {
        val whole = PitchWindowSlicer(windowBytes = 8, hopBytes = 4)
        val byChunk = PitchWindowSlicer(windowBytes = 8, hopBytes = 4)
        val a = mutableListOf<ByteArray>()
        val b = mutableListOf<ByteArray>()

        // 控制在积压上限之内（不超过 2 个窗口），否则「只留最新一窗」的裁剪策略
        // 会让不同分块方式得到不同结果——那是有意为之的丢旧保新，不是 bug。
        whole.feed(bytes(12), a::add)
        repeat(12) { byChunk.feed(bytes(1, offset = it), b::add) }
        assertEquals(a.size, b.size)
        a.indices.forEach { assertArrayEquals("第 $it 个窗口不一致", a[it], b[it]) }
    }

    @Test
    fun `积压过多时只保留最新一个窗口`() {
        val slicer = PitchWindowSlicer(windowBytes = 8, hopBytes = 4, maxBufferedWindows = 2)
        val windows = mutableListOf<ByteArray>()

        // 一次涌入 40 字节（远超 2 个窗口的上限）：宁可丢旧数据，也不判几秒前的声音
        slicer.feed(bytes(40), windows::add)

        assertEquals(1, windows.size)
        assertArrayEquals("应分析最新的一个窗口", bytes(8, offset = 32), windows[0])
        assertTrue("裁剪后缓冲不应继续膨胀，实际 ${slicer.bufferedBytes}", slicer.bufferedBytes < 8)
    }

    @Test
    fun `reset 后不残留半窗`() {
        val slicer = PitchWindowSlicer(windowBytes = 8, hopBytes = 4)
        val windows = mutableListOf<ByteArray>()

        slicer.feed(bytes(6), windows::add)
        slicer.reset()
        assertEquals(0, slicer.bufferedBytes)

        // 重置后必须重新凑满一个完整窗口，不能拿旧数据拼
        slicer.feed(bytes(2, offset = 100), windows::add)
        assertTrue("重置后不足一窗不应回调", windows.isEmpty())

        slicer.feed(bytes(6, offset = 102), windows::add)
        assertEquals(1, windows.size)
        assertArrayEquals("窗口应完全由重置后的数据构成", bytes(8, offset = 100), windows[0])
    }

    @Test
    fun `默认 hop 是窗口的一半`() {
        val slicer = PitchWindowSlicer(windowBytes = 8192 * 4)
        assertEquals("默认 50% 重叠，读数频率是窗口频率的两倍", 8192 * 2, slicer.hopBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `hop 超过窗口必须快速失败`() {
        PitchWindowSlicer(windowBytes = 8, hopBytes = 16)
    }
}
