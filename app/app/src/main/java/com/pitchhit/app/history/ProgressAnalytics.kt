package com.pitchhit.app.history

import kotlin.math.abs

/**
 * 历史记录的长期聚合分析（纯 Kotlin，可 JVM 单测）。
 *
 * 单局结算回答「这一局怎么样」，本分析回答「练了这么多天，我到底进步没有、
 * 哪个唱名一直拖后腿」。输入是HistoryManager持久化的逐音记录（时间倒序），
 * 输出命中率、平均偏差、趋势点与七声短板排行。
 */
object ProgressAnalytics {

    /** 单个唱名的长期表现。 */
    data class SolfegeStat(
        val solfege: String,
        val count: Int,
        val avgAbsCents: Double,
        val avgCents: Double,
        val hitRate: Double,
    )

    /** 趋势图上的一个点（按时间正序）。 */
    data class TrendPoint(
        val index: Int,
        val cents: Double,
        val timestamp: Long,
    )

    data class ProgressStats(
        val total: Int,
        val hitCount: Int,
        val accurateRate: Double,
        val avgAbsCents: Double,
        /** 平均带符号偏差：正=整体偏高，负=整体偏低。 */
        val tendencyCents: Double,
        val perSolfege: List<SolfegeStat>,
        val trend: List<TrendPoint>,
        /** 按平均绝对偏差降序的短板唱名（最多 3 个）。 */
        val worstSolfeges: List<String>,
        val bestSolfege: String?,
        val advice: String,
    )

    /** 趋势图最多显示最近多少条记录，避免数据量大时曲线看不清。 */
    private const val TREND_WINDOW = 40

    /** 命中口径与判定链路一致：|cents| <= 25 视为音准/完美。 */
    private fun isHit(record: PracticeRecord): Boolean =
        abs(record.cents) <= 25.0 + 1e-6

    /** 分析全部历史记录；空列表返回全零结果，UI 直接显示空态。 */
    fun analyze(records: List<PracticeRecord>): ProgressStats {
        if (records.isEmpty()) {
            return ProgressStats(
                total = 0,
                hitCount = 0,
                accurateRate = 0.0,
                avgAbsCents = 0.0,
                tendencyCents = 0.0,
                perSolfege = emptyList(),
                trend = emptyList(),
                worstSolfeges = emptyList(),
                bestSolfege = null,
                advice = "还没有记录，先去练习页唱几个音吧。",
            )
        }

        val hitCount = records.count { isHit(it) }
        val avgAbs = records.sumOf { abs(it.cents) } / records.size
        val tendency = records.sumOf { it.cents } / records.size

        val perSolfege = records.groupBy { it.solfege }
            .map { (solfege, group) ->
                SolfegeStat(
                    solfege = solfege,
                    count = group.size,
                    avgAbsCents = group.sumOf { abs(it.cents) } / group.size,
                    avgCents = group.sumOf { it.cents } / group.size,
                    hitRate = group.count { isHit(it) }.toDouble() / group.size,
                )
            }
            .sortedByDescending { it.count }

        val ranked = perSolfege.sortedByDescending { it.avgAbsCents }
        val worst = ranked.take(3).map { it.solfege }
        val best = ranked.lastOrNull()?.solfege

        // 记录是时间倒序存储，趋势需要按时间正序画（最近的点在最右）。
        val chronological = records.sortedBy { it.timestamp }
        val trendPoints = chronological.takeLast(TREND_WINDOW)
            .mapIndexed { index, r -> TrendPoint(index, r.cents, r.timestamp) }

        val direction = when {
            tendency > 5.0 -> "整体偏高 ${"%.1f".format(tendency)} 音分，唱的时候放松一点、别顶着嗓子"
            tendency < -5.0 -> "整体偏低 ${"%.1f".format(abs(tendency))} 音分，先把气息托住再唱"
            else -> "整体音高稳定，重点放在个别唱名上"
        }
        val weakText = if (worst.isEmpty()) "" else "最该练的是 ${worst.take(2).joinToString("、")}。"
        val advice = "宋大叔说：$direction。${weakText}先听标准音两遍，再唱 3 遍自己验收。"

        return ProgressStats(
            total = records.size,
            hitCount = hitCount,
            accurateRate = hitCount.toDouble() / records.size,
            avgAbsCents = avgAbs,
            tendencyCents = tendency,
            perSolfege = perSolfege,
            trend = trendPoints,
            worstSolfeges = worst,
            bestSolfege = best,
            advice = advice,
        )
    }
}
