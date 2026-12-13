package com.pitchhit.app.history

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单条逐音练习记录。
 *
 * @param id         唯一标识（时间戳 + 自增序号，避免同毫秒冲突）
 * @param timestamp  记录时间戳（毫秒）
 * @param targetNote 目标音名（如 "C4"）
 * @param solfege    目标唱名（do/re/mi/fa/so/la/si）
 * @param freq       用户实际唱出的频率（Hz）
 * @param cents      相对目标音的音分偏差（正=偏高，负=偏低）
 * @param verdict    判定等级（完美/音准/合格/偏高/偏低）
 */
data class PracticeRecord(
    val id: String,
    val timestamp: Long,
    val targetNote: String,
    val solfege: String,
    val freq: Double,
    val cents: Double,
    val verdict: String,
)

/**
 * 历史记录管理器：逐音记录的持久化存储。
 *
 * 采用与 AchievementManager 一致的 SharedPreferences + JSON 序列化方案。
 * 记录按时间倒序存储，最多保留 [MAX_RECORDS] 条（避免无限增长）。
 *
 * 用法：
 * ```kotlin
 * val mgr = HistoryManager.get(context)
 * mgr.add(PracticeRecord(...))
 * val recent = mgr.records.value  // StateFlow<List<PracticeRecord>>
 * ```
 */
class HistoryManager private constructor(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    // 内存自增序号，配合时间戳生成唯一 id（同毫秒多条记录不冲突）
    private var seq = 0L

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<PracticeRecord>> = _records.asStateFlow()

    /**
     * 生成一条记录（自动填充唯一 id 与时间戳）。
     */
    fun build(targetNote: String, solfege: String, freq: Double, cents: Double, verdict: String): PracticeRecord {
        val ts = System.currentTimeMillis()
        val id = "$ts-${seq++}"
        return PracticeRecord(
            id = id,
            timestamp = ts,
            targetNote = targetNote,
            solfege = solfege,
            freq = freq,
            cents = cents,
            verdict = verdict,
        )
    }

    /**
     * 追加一条逐音记录（时间倒序插入头部）。
     * 超出上限时裁剪最旧的记录。
     */
    fun add(record: PracticeRecord) = synchronized(lock) {
        val updated = (listOf(record) + _records.value).take(MAX_RECORDS)
        _records.value = updated
        persist(updated)
    }

    /** 清空所有历史记录。 */
    fun clear() = synchronized(lock) {
        _records.value = emptyList()
        prefs.edit().remove(KEY_RECORDS).apply()
    }

    // ---- 持久化辅助 ----

    private fun persist(records: List<PracticeRecord>) {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("ts", r.timestamp)
                    .put("note", r.targetNote)
                    .put("solfege", r.solfege)
                    .put("freq", r.freq)
                    .put("cents", r.cents)
                    .put("verdict", r.verdict)
            )
        }
        prefs.edit().putString(KEY_RECORDS, arr.toString()).apply()
    }

    private fun loadRecords(): List<PracticeRecord> {
        val json = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        PracticeRecord(
                            id = o.optString("id"),
                            timestamp = o.optLong("ts"),
                            targetNote = o.optString("note"),
                            solfege = o.optString("solfege"),
                            freq = o.optDouble("freq"),
                            cents = o.optDouble("cents"),
                            verdict = o.optString("verdict"),
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS_NAME = "pitchhit_history"
        private const val KEY_RECORDS = "records"
        private const val MAX_RECORDS = 500

        @Volatile
        private var instance: HistoryManager? = null

        /** 获取全局单例（线程安全双检锁）。 */
        fun get(context: Context): HistoryManager =
            instance ?: synchronized(this) {
                instance ?: HistoryManager(context).also { instance = it }
            }
    }
}
