package com.pitchhit.app

import com.pitchhit.app.achievement.AllAchievements
import com.pitchhit.app.level.allChapters
import com.pitchhit.app.level.allLevels
import com.pitchhit.app.level.chapterCount
import com.pitchhit.app.level.findLevel
import com.pitchhit.app.level.levelCount
import com.pitchhit.app.level.levelsOfChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静态游戏数据完整性测试。
 *
 * 关卡/成就都是手写静态表，过去只靠肉眼保证「60 关、10 成就、唱名合法」。
 * 一旦某关空序列、id 重复或唱名拼错，真机上表现为「关卡点不动/永远不判定」，
 * 而单测此前完全没有覆盖这一层。
 */
class GameDataIntegrityTest {

    private val validSolfeges = setOf("do", "re", "mi", "fa", "so", "la", "si")

    @Test
    fun `关卡与章节数量符合设计`() {
        assertEquals(60, levelCount())
        assertEquals(6, chapterCount())
        // 静态数据并非每章 10 关：按设计稿为 7 / 10 / 12 / 10 / 10 / 11，合计 60。
        val expectedPerChapter = mapOf(1 to 7, 2 to 10, 3 to 12, 4 to 10, 5 to 10, 6 to 11)
        allChapters().forEach { chapter ->
            assertEquals(
                "第 ${chapter.id} 章关卡数",
                expectedPerChapter[chapter.id],
                levelsOfChapter(chapter.id).size,
            )
        }
        assertEquals(60, allChapters().sumOf { levelsOfChapter(it.id).size })
    }

    @Test
    fun `关卡 id 连续且唯一`() {
        val ids = allLevels().map { it.id }
        assertEquals((1..60).toList(), ids)
        assertEquals(ids.size, ids.toSet().size)
        (1..60).forEach { assertNotNull(findLevel(it)) }
    }

    @Test
    fun `每关都有合法唱名与调性八度`() {
        allLevels().forEach { level ->
            assertTrue("关卡 ${level.id} 序列不能为空", level.solfege.isNotEmpty())
            assertTrue("关卡 ${level.id} 唱名非法", level.solfege.all { it in validSolfeges })
            assertTrue("关卡 ${level.id} 调性越界", level.keyRoot in 0..11)
            assertTrue("关卡 ${level.id} 八度越界", level.octave in 2..6)
            assertTrue("关卡 ${level.id} 容错必须为正", level.tolerance > 0)
            assertTrue("关卡 ${level.id} 星级要求越界", level.starRequirement in 1..3)
            if (level.octaves.isNotEmpty()) {
                assertEquals(
                    "关卡 ${level.id} octaves 长度应等于唱名数",
                    level.solfege.size,
                    level.octaves.size,
                )
                assertTrue("关卡 ${level.id} octaves 八度越界", level.octaves.all { it in 2..6 })
            }
            // octaveAt 必须对序列内所有下标安全
            level.solfege.indices.forEach { i -> assertTrue(level.octaveAt(i) in 2..6) }
        }
    }

    @Test
    fun `成就数量唯一性与字段完整`() {
        assertEquals(10, AllAchievements.size)
        assertEquals(AllAchievements.size, AllAchievements.map { it.id }.toSet().size)
        AllAchievements.forEach { a ->
            assertTrue("成就 ${a.id} 名称不能空", a.name.isNotBlank())
            assertTrue("成就 ${a.id} 描述不能空", a.description.isNotBlank())
            assertTrue("成就 ${a.id} 图标不能空", a.emoji.isNotBlank())
            assertTrue("成就 ${a.id} 目标值必须为正", a.target > 0)
        }
        assertTrue(AllAchievements.any { it.id == "collect_all" })
        assertEquals(9, AllAchievements.count { it.id != "collect_all" })
    }
}
