package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「开始练习」按钮的状态文案：任何组合都必须有明确、可点的出口。 */
class PracticeButtonTest {

    @Test
    fun `正常状态显示开始练习且无额外提示`() {
        assertEquals("🎤 开始练习", PracticeButton.label(false, true))
        assertNull(PracticeButton.hint(false, true))
    }

    @Test
    fun `引擎未就绪时按钮提示重试而不是静默失败`() {
        assertEquals("🎤 重试引擎并练习", PracticeButton.label(false, false))
        assertTrue(PracticeButton.hint(false, false)!!.contains("重新尝试"))
    }

    @Test
    fun `录音中显示停止并给出保持时长提示`() {
        assertEquals("■ 停止练习", PracticeButton.label(true, true))
        assertTrue(PracticeButton.hint(true, true)!!.contains("0.6"))
    }

    @Test
    fun `录音中即使引擎状态异常也优先显示停止`() {
        // 引擎异常可能在录音过程中被置位，此时按钮必须仍然能停止录音
        assertEquals("■ 停止练习", PracticeButton.label(true, false))
        assertTrue(PracticeButton.isStopStyle(true))
    }

    @Test
    fun `权限被拒时按钮改为请求权限且录音中仍可停止`() {
        assertEquals("🎤 开启麦克风后开始", PracticeButton.label(false, true, true))
        assertTrue(PracticeButton.hint(false, true, true)!!.contains("权限"))
        // 录音中权限状态变化不能挡住「停止」
        assertEquals("■ 停止练习", PracticeButton.label(true, true, true))
    }
}
