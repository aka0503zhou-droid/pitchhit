package com.pitchhit.app.achievement

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 游戏事件（由游戏主流程在关键节点上报给成就系统）。
 *
 * 采用 sealed interface 表达「一个事件可同时触发多个成就」：
 *   - [OnPracticeComplete]：一局练习结束（结算页入口）
 *   - [OnComboReached]：实时连击达到某数值
 *   - [OnPerfectHit]：单音完美判定（|cents| <= 5）
 *   - [OnPitchHit]：单音「音准」判定（|cents| <= 25，含完美）
 *   - [OnLevelComplete]：完成一个关卡
 *   - [OnChapterCleared]：一整章零失误三星通关
 *   - [OnDailyLogin]：登录练习（携带连续天数）
 */
sealed interface GameEvent {

    /**
     * 一局练习结束。
     *
     * @param maxCombo      本局最大连击
     * @param score         本局总分
     * @param sangSolfeges  本局按时间顺序唱准的音阶序列（用于「音阶大师」）
     */
    data class OnPracticeComplete(
        val maxCombo: Int = 0,
        val score: Int = 0,
        val sangSolfeges: List<String> = emptyList(),
    ) : GameEvent

    /** 实时连击数达到某值。 */
    data class OnComboReached(val combo: Int) : GameEvent

    /** 单音完美判定（偏差 ≤5 音分）。 */
    data object OnPerfectHit : GameEvent

    /**
     * 单音「音准」判定（偏差 ≤25 音分，含完美）。
     * 每命中一次上报一次，用于累计「百步穿杨」与推进「音阶大师」。
     *
     * @param solfege 命中的唱名（do/re/mi/fa/so/la/si），用于音阶序列追踪，可为 null
     */
    data class OnPitchHit(val solfege: String? = null) : GameEvent

    /**
     * 完成一个关卡。
     *
     * @param keyRoot    关卡调性根音（0=C, 2=D, 4=E, 5=F, 7=G, 9=A, 11=B），用于「全调通吃」
     * @param zeroMiss   本关是否零失误
     * @param threeStars 本关是否三星
     */
    data class OnLevelComplete(
        val keyRoot: Int = 0,
        val zeroMiss: Boolean = false,
        val threeStars: Boolean = false,
    ) : GameEvent

    /** 一整章所有关卡零失误三星通关。 */
    data class OnChapterCleared(val chapterIndex: Int = 0) : GameEvent

    /** 登录练习，[consecutiveDays] 为当前连续登录天数。 */
    data class OnDailyLogin(val consecutiveDays: Int) : GameEvent
}

/**
 * 成就管理器：判定与解锁 + SharedPreferences 持久化。
 *
 * 用法：
 * ```kotlin
 * val manager = AchievementManager.get(context)
 * val newUnlocks = manager.checkAndUnlock(GameEvent.OnPracticeComplete(score = 1200))
 * // newUnlocks 为本次新解锁的成就列表，可弹横幅
 * ```
 *
 * 通过 [unlocked] StateFlow 暴露解锁集合，UI 可直接 collectAsState 刷新成就墙。
 */
class AchievementManager private constructor(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    // 已解锁成就 id 集合（StateFlow 驱动 UI）
    private val _unlocked = MutableStateFlow(loadUnlocked())
    val unlocked: StateFlow<Set<String>> = _unlocked.asStateFlow()

    // ---- 累计进度（持久化） ----
    private var totalOnPitch = prefs.getInt(KEY_TOTAL_ON_PITCH, 0)           // 累计音准次数
    private var completedKeys = loadIntSet(KEY_COMPLETED_KEYS).toMutableSet() // 已完成调性

    // ---- 音阶追踪（仅内存） ----
    private var scaleIndex = 0

    /** 判断某成就是否已解锁。 */
    fun isUnlocked(id: String): Boolean = id in _unlocked.value

    /**
     * 接收游戏事件，判断并解锁新成就。
     *
     * @return 本次新解锁的成就列表（顺序即解锁顺序，供 UI 弹横幅/撒花）
     */
    fun checkAndUnlock(event: GameEvent): List<Achievement> = synchronized(lock) {
        val newly = mutableListOf<Achievement>()

        when (event) {
            is GameEvent.OnPracticeComplete -> {
                // 初试啼声：完成任意一局
                unlock("first_practice", newly)
                // 金嗓子：单局总分 >= 1000
                if (event.score >= 1000) unlock("golden_voice", newly)
                // 音阶大师：重放本局唱准序列
                event.sangSolfeges.forEach { advanceScale(it, newly) }
            }

            is GameEvent.OnComboReached -> {
                // 十连珠：达成 10 连击
                if (event.combo >= 10) unlock("combo_10", newly)
            }

            is GameEvent.OnPerfectHit -> {
                // 正中靶心：单音完美判定
                unlock("perfect_hit", newly)
            }

            is GameEvent.OnPitchHit -> {
                // 百步穿杨：累计 100 次音准
                totalOnPitch++
                prefs.edit().putInt(KEY_TOTAL_ON_PITCH, totalOnPitch).apply()
                if (totalOnPitch >= 100) unlock("on_pitch_100", newly)
                // 音阶大师：逐音推进
                event.solfege?.let { advanceScale(it, newly) }
            }

            is GameEvent.OnLevelComplete -> {
                // 全调通吃：累计完成的调性
                if (event.keyRoot in ALL_KEYS) {
                    completedKeys.add(event.keyRoot)
                    persistIntSet(KEY_COMPLETED_KEYS, completedKeys)
                    if (completedKeys.containsAll(ALL_KEYS)) unlock("all_keys", newly)
                }
            }

            is GameEvent.OnChapterCleared -> {
                // 零失误传说：整章零失误三星通关
                unlock("chapter_flawless", newly)
            }

            is GameEvent.OnDailyLogin -> {
                // 七日之约：连续 7 天登录练习
                if (event.consecutiveDays >= 7) unlock("daily_streak_7", newly)
            }
        }

        // 全能王：集齐其余 9 个（每次事件后兜底检查）
        checkCollectAll(newly)

        if (newly.isNotEmpty()) persistUnlocked()
        newly
    }

    // ---- 内部解锁逻辑 ----

    /** 若尚未解锁，则加入解锁集合并记录到本次新解锁列表。 */
    private fun unlock(id: String, out: MutableList<Achievement>) {
        if (id in _unlocked.value) return
        val achievement = AllAchievements.firstOrNull { it.id == id } ?: return
        _unlocked.value = _unlocked.value + id
        out += achievement
    }

    /** 检查「全能王」：其余 9 个全部解锁时触发。 */
    private fun checkCollectAll(out: MutableList<Achievement>) {
        val others = AllAchievements.filter { it.id != "collect_all" }
        if (others.all { it.id in _unlocked.value }) {
            unlock("collect_all", out)
        }
    }

    /**
     * 推进「音阶大师」的连续序列：期望依次唱准 do-re-mi-fa-so-la-si，
     * 唱错则重置（若唱回 do 则从 do 重新开始）。
     */
    private fun advanceScale(solfege: String, out: MutableList<Achievement>) {
        val target = SCALE_SEQUENCE[scaleIndex]
        if (solfege == target) {
            scaleIndex++
            if (scaleIndex >= SCALE_SEQUENCE.size) {
                unlock("scale_master", out)
                scaleIndex = 0
            }
        } else {
            scaleIndex = if (solfege == SCALE_SEQUENCE.first()) 1 else 0
        }
    }

    // ---- 持久化辅助 ----

    private fun persistUnlocked() {
        prefs.edit().putStringSet(KEY_UNLOCKED, _unlocked.value).apply()
    }

    private fun loadUnlocked(): Set<String> =
        prefs.getStringSet(KEY_UNLOCKED, emptySet())?.toSet() ?: emptySet()

    private fun loadIntSet(key: String): Set<Int> =
        prefs.getStringSet(key, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()

    private fun persistIntSet(key: String, values: Set<Int>) {
        prefs.edit().putStringSet(key, values.map { it.toString() }.toSet()).apply()
    }

    companion object {
        private const val PREFS_NAME = "pitchhit_achievements"
        private const val KEY_UNLOCKED = "unlocked_ids"
        private const val KEY_TOTAL_ON_PITCH = "total_on_pitch"
        private const val KEY_COMPLETED_KEYS = "completed_keys"

        // do-re-mi-fa-so-la-si 音阶序列
        private val SCALE_SEQUENCE = listOf("do", "re", "mi", "fa", "so", "la", "si")

        // C/D/E/F/G/A/B 对应根音半音偏移（0=C, 2=D, 4=E, 5=F, 7=G, 9=A, 11=B）
        private val ALL_KEYS = setOf(0, 2, 4, 5, 7, 9, 11)

        @Volatile
        private var instance: AchievementManager? = null

        /** 获取全局单例（线程安全的双检锁）。 */
        fun get(context: Context): AchievementManager =
            instance ?: synchronized(this) {
                instance ?: AchievementManager(context).also { instance = it }
            }
    }
}
