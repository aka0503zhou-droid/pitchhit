package com.pitchhit.app.vm

import kotlin.math.abs

/**
 * 单次判定摘要（仅内存，供本局统计使用）。
 *
 * @param solfege 目标唱名
 * @param cents   音分偏差（正=偏高，负=偏低）
 * @param hit     是否命中（完美或音准）
 */
data class SessionTrial(
    val solfege: String,
    val cents: Double,
    val hit: Boolean,
)

/**
 * 一局练习的结算摘要。
 *
 * 用于回答「我这一局唱得怎么样、哪里不准」：
 *   - 战绩：得分、最高连击
 *   - 准确率：命中数 / 总判定数
 *   - 偏差：平均绝对偏差 + 平均带符号偏差（判断整体偏高/偏低）
 *   - 定位：最准的音、最需要练的音
 */
data class SessionSummary(
    val score: Int,
    val maxCombo: Int,
    val totalJudged: Int,
    val hitCount: Int,
    val avgAbsCents: Double,
    val avgSignedCents: Double,
    val bestSolfege: String?,
    val bestAvgCents: Double,
    val worstSolfege: String?,
    val worstAvgCents: Double,
    val levelName: String? = null,
    val levelCompleted: Boolean = false,
    val levelStars: Int = 0,
    /**
     * 本局「唱成了别的音」的次数（|音分| > 50）。
     *
     * 与「没唱准」是两类完全不同的错误：前者是**选错了音**（例如目标 do 唱成 re），
     * 再怎么微调气息也回不来，必须先去听标准音；后者只是同一个音没咬准。
     * 分开统计才能给出对得上的建议。
     */
    val wrongNoteCount: Int = 0,
    /** 本局「同一音高但没咬准」的次数（5 < |音分| ≤ 50）。 */
    val outOfTuneCount: Int = 0,
) {
    /** 准确率（0..1）。 */
    val accurateRate: Double
        get() = if (totalJudged <= 0) 0.0 else hitCount.toDouble() / totalJudged

    /** 整体倾向描述：用于告诉用户这一局是普遍偏高还是偏低。 */
    val tendencyText: String
        get() = when {
            avgSignedCents > 8.0 -> "整体偏高"
            avgSignedCents < -8.0 -> "整体偏低"
            else -> "音高居中"
        }

    /**
     * 本局最典型的毛病（把逐帧诊断汇总成「习惯判断」）。
     *
     * 逐帧提示只解决当下这一口气；结算时才可能看出模式：
     * 「你今天不是不准，是老是唱成相邻的音」——这类结论比任何单帧读数都有用。
     */
    val patternText: String
        get() = when {
            totalJudged <= 0 -> "本局没有有效判定"
            // 一半以上都是选错音：问题不在准不准，而是没听清目标
            wrongNoteCount * 2 >= totalJudged ->
                "本局最典型的问题：唱成了别的音（$wrongNoteCount/$totalJudged 次）——先点音符听标准音，再跟着唱"
            // 一半以上是同一音高没咬准：给发声动作而不是音准概念
            outOfTuneCount * 2 >= totalJudged ->
                "本局最典型的问题：音高没咬准（$outOfTuneCount/$totalJudged 次）——注意起音的落点，别一路滑上去"
            wrongNoteCount > 0 ->
                "大部分音都对了，只有 $wrongNoteCount 次唱成了别的音"
            else -> "命中率不错，继续保持"
        }

    /** 训练建议：优先针对最需要练的音。 */
    val adviceText: String
        get() {
            val worst = worstSolfege ?: return when {
                accurateRate >= 0.8 -> "表现稳定，可以挑战更高关卡"
                accurateRate >= 0.5 -> "继续巩固，注意起音位置"
                else -> "先放慢速度，听准标准音再发声"
            }
            val dir = if (worstAvgCents > 0) "偏高" else "偏低"
            return "重点练 $worst（平均$dir ${fmt1(abs(worstAvgCents))} 音分）"
        }

    companion object {
        fun fmt1(v: Double): String = String.format("%.1f", v)

        /**
         * 由本局判定记录构建摘要。
         *
         * 建议优先挑选样本数 >= [minSamples] 的唱名做「最准/最需练」定位，
         * 避免单个样本的偶然偏差造成误导。
         */
        fun build(
            trials: List<SessionTrial>,
            score: Int,
            maxCombo: Int,
            levelName: String? = null,
            levelCompleted: Boolean = false,
            levelStars: Int = 0,
            minSamples: Int = 2,
        ): SessionSummary? {
            if (trials.isEmpty()) return null

            val total = trials.size
            val hits = trials.count { it.hit }
            val avgAbs = trials.sumOf { abs(it.cents) } / total
            val avgSigned = trials.sumOf { it.cents } / total

            // 按唱名分组，计算每组的平均绝对偏差与样本数。
            val byNote = trials
                .groupBy { it.solfege }
                .mapValues { (_, list) -> list.sumOf { abs(it.cents) } / list.size }

            // 优先使用样本充足的组做推荐，样本不足时回退到全部组，
            // 避免单个样本的偶然偏差造成误导。
            val candidate = byNote
                .filterKeys { key -> trials.count { it.solfege == key } >= minSamples }
                .ifEmpty { byNote }

            val best = candidate.minByOrNull { it.value }
            // 只有一个唱名时无法比较，不给出「最需练」结论，避免误导。
            val worst = if (candidate.size >= 2) candidate.maxByOrNull { it.value } else null

            // 两类错误分开计数：选错音（>50 音分）与没咬准（5~50 音分）
            val wrongNote = trials.count { abs(it.cents) > 50.0 }
            val outOfTune = trials.count { abs(it.cents) > 5.0 && abs(it.cents) <= 50.0 }

            return SessionSummary(
                score = score,
                maxCombo = maxCombo,
                totalJudged = total,
                hitCount = hits,
                avgAbsCents = avgAbs,
                avgSignedCents = avgSigned,
                bestSolfege = best?.key,
                bestAvgCents = best?.value ?: 0.0,
                worstSolfege = worst?.key,
                worstAvgCents = worst?.value ?: 0.0,
                levelName = levelName,
                levelCompleted = levelCompleted,
                levelStars = levelStars,
                wrongNoteCount = wrongNote,
                outOfTuneCount = outOfTune,
            )
        }
    }
}
