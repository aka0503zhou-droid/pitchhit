package com.pitchhit.app.level

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 关卡进度 ViewModel。
 *
 * 职责：
 *  - 用 SharedPreferences 持久化每个关卡的星级（1~3）与最高分；
 *  - 通过 StateFlow 暴露进度，供 Compose 响应式刷新；
 *  - 提供「累计星数解锁下一关」的解锁判定（而非单关三星），
 *    并实现设计文档第 3.1 节的附加规则：第 4 章起要求「前一章平均星数 ≥ 2」。
 */
class LevelViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs =
        application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // 每个关卡的已获星级：levelId -> 1..3
    private val _stars = MutableStateFlow(loadStars())
    val stars: StateFlow<Map<Int, Int>> = _stars.asStateFlow()

    // 每个关卡的史上最高分：levelId -> score
    private val _bestScores = MutableStateFlow(loadScores())
    val bestScores: StateFlow<Map<Int, Int>> = _bestScores.asStateFlow()

    // ---- 持久化读取 ----

    private fun loadStars(): Map<Int, Int> {
        val map = mutableMapOf<Int, Int>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(KEY_STAR_PREFIX) && value is Int) {
                val id = key.removePrefix(KEY_STAR_PREFIX).toIntOrNull()
                if (id != null) map[id] = value
            }
        }
        return map
    }

    private fun loadScores(): Map<Int, Int> {
        val map = mutableMapOf<Int, Int>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(KEY_SCORE_PREFIX) && value is Int) {
                val id = key.removePrefix(KEY_SCORE_PREFIX).toIntOrNull()
                if (id != null) map[id] = value
            }
        }
        return map
    }

    // ---- 查询 ----

    /** 返回指定关卡已获星级（0~3）。 */
    fun getStars(levelId: Int): Int = _stars.value[levelId] ?: 0

    /** 返回指定关卡史上最高分。 */
    fun getBestScore(levelId: Int): Int = _bestScores.value[levelId] ?: 0

    /** 全部关卡累计星数。 */
    fun totalStars(): Int = _stars.value.values.sum()

    /** 指定章节的累计星数。 */
    fun chapterStars(chapterId: Int): Int =
        levelsOfChapter(chapterId).sumOf { getStars(it.id) }

    /** 指定章节的平均星数（0~3）。 */
    fun chapterAverageStars(chapterId: Int): Double {
        val chapterLevels = levelsOfChapter(chapterId)
        if (chapterLevels.isEmpty()) return 0.0
        return chapterStars(chapterId).toDouble() / chapterLevels.size
    }

    // ---- 写入 ----

    /**
     * 保存一局结果：星级与最高分均取历史最大值（只升不降）。
     *
     * @param levelId 关卡号
     * @param stars   本局星级（1~3，越界自动夹取）
     * @param score   本局得分
     */
    fun saveResult(levelId: Int, stars: Int, score: Int) {
        if (findLevel(levelId) == null) return
        val newStars = maxOf(getStars(levelId), stars.coerceIn(0, 3))
        val newScore = maxOf(getBestScore(levelId), score.coerceAtLeast(0))

        prefs.edit()
            .putInt(KEY_STAR_PREFIX + levelId, newStars)
            .putInt(KEY_SCORE_PREFIX + levelId, newScore)
            .apply()

        _stars.value = _stars.value + (levelId to newStars)
        _bestScores.value = _bestScores.value + (levelId to newScore)
    }

    // ---- 解锁判定 ----

    /**
     * 判断某关是否解锁。
     *
     * 规则（累计星数驱动，避免单关卡关）：
     *  1. 第 1 关始终解锁；
     *  2. 第 4 章起：要求前一章平均星数 ≥ 2；
     *  3. 其余关卡：累计星数 ≥ 本关序号 - 1 即解锁。
     */
    fun isUnlocked(levelId: Int): Boolean {
        val level = findLevel(levelId) ?: return false

        // 第 1 关始终解锁
        if (levelId == 1) return true

        // 第 4 章起，前一章平均星数须达标
        if (level.chapter >= 4) {
            val prevAvg = chapterAverageStars(level.chapter - 1)
            if (prevAvg < UNLOCK_PREV_CHAPTER_AVG) return false
        }

        // 累计星数解锁门槛
        return totalStars() >= levelId - 1
    }

    companion object {
        private const val PREFS_NAME = "pitchhit_level"
        private const val KEY_STAR_PREFIX = "stars_"
        private const val KEY_SCORE_PREFIX = "score_"

        /** 第 4 章起，解锁要求的前一章平均星数下限。 */
        private const val UNLOCK_PREV_CHAPTER_AVG = 2.0
    }
}
