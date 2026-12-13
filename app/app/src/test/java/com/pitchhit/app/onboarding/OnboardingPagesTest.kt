package com.pitchhit.app.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首次引导内容完整性：新用户第一眼看到的三步不能缺字、顺序不能乱。 */
class OnboardingPagesTest {

    @Test
    fun `三步引导内容齐全且非空`() {
        assertEquals(3, OnboardingPages.pages.size)
        OnboardingPages.pages.forEach { p ->
            assertTrue("标题不能空", p.title.isNotBlank())
            assertTrue("正文不能空", p.body.isNotBlank())
            assertTrue("提示不能空", p.tip.isNotBlank())
            assertTrue("图标不能空", p.emoji.isNotBlank())
        }
    }

    @Test
    fun `顺序为听标准音唱六秒看结果`() {
        val titles = OnboardingPages.pages.map { it.title }
        assertTrue(titles[0].contains("听"))
        assertTrue(titles[1].contains("唱"))
        assertTrue(titles[2].contains("结果"))
        assertTrue(OnboardingPages.pages[1].body.contains("0.6"))
        assertTrue(OnboardingPages.pages[2].body.contains("历史"))
    }
}
