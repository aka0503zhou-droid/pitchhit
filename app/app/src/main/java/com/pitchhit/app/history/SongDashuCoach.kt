package com.pitchhit.app.history

import com.pitchhit.app.vm.PitchMath
import kotlin.math.abs

/**
 * 「宋大叔式」唱法建议生成器（纯 Kotlin，可 JVM 单测）。
 *
 * 教学原则取自宋大叔教音乐：学音乐最重要的不是喉咙而是耳朵，
 * 听得准才唱得准；按部就班、反复听辨、把每一个音练到位。
 * 这里只借鉴其教学理念，不含任何宗教内容。
 *
 * 输入是一条历史记录（目标音名 + 实唱频率 + 音分偏差），输出：
 *   - 目标/实唱频率还原与八度差定位；
 *   - 偏高/偏低、偏差严重程度；
 *   - 可直接照做的练习步骤。
 */
object SongDashuCoach {

    data class Analysis(
        val targetFreq: Double,
        val userFreq: Double,
        /** 折叠八度后的音分偏差（正=偏高）。 */
        val cents: Double,
        val octaveOffset: Int,
        val direction: String,
        val severity: String,
        val headline: String,
        val tips: List<String>,
    )

    /** 根据一条历史记录生成对比结论与唱法建议。 */
    fun analyze(record: PracticeRecord): Analysis {
        val targetFreq = PitchMath.parseNoteName(record.targetNote)
        val eval = if (targetFreq > 0.0) PitchMath.evaluate(record.freq, targetFreq) else null
        // 记录里已存判定时的 cents；若目标音名无法解析（老数据），退回原值。
        val cents = eval?.cents ?: record.cents
        val octaveOffset = eval?.octaveOffset ?: 0
        val absCents = abs(cents)

        val direction = when {
            absCents <= 5.0 -> "音高对上了"
            cents > 0 -> "偏高"
            else -> "偏低"
        }
        val severity = when {
            absCents <= 5.0 -> "很准"
            absCents <= 25.0 -> "轻微偏差"
            absCents <= 50.0 -> "明显偏差"
            else -> "差得较多"
        }

        val centText = "%.1f".format(absCents)
        val headline = when {
            // 八度差优先提示：音分看起来很准（折叠后≈0），但用户确实唱到了另一个八度，
            // 若先说「唱对了」会掩盖真实差异。
            octaveOffset != 0 ->
                "宋大叔说：音级唱对了，但差了${PitchMath.octaveHint(octaveOffset)}。先听清楚高低的差别，再开口。"
            absCents <= 5.0 ->
                "宋大叔说：这一口唱对了。记住刚才耳朵听到的感觉，这就叫「听得准、唱得准」。"
            cents > 0 ->
                "宋大叔说：偏高了 $centText 音分。耳朵比喉咙重要，别急着用力，先把音听准。"
            else ->
                "宋大叔说：偏低了 $centText 音分。别硬扯嗓子，先把气稳住，听准了再唱。"
        }

        val tips = mutableListOf<String>()
        tips += "第一步：点「听标准音」，闭着眼听两遍，用耳朵把这个音高记牢。"
        when {
            absCents <= 5.0 ->
                tips += "第二步：点「听你唱的」，和标准音对照一下听感，然后照这个状态再唱 3 遍。"
            cents > 0 ->
                tips += "第二步：偏高多半是喉咙太紧、气顶得太冲。放松下巴，气息稳稳送出去，再唱一遍。"
            else ->
                tips += "第二步：偏低多半是气息托不住、声音往下塌。先吸足气，把声音「托」住再唱。"
        }
        if (octaveOffset != 0) {
            tips += "特别提醒：这次${PitchMath.octaveHint(octaveOffset)}，音级是对的。多听标准音的低/高八度，找到同样的位置。"
        }
        tips += "宋大叔的功课：这条音连唱 3 遍，每遍之前都先听标准音，唱完点「听你唱的」自己验收。"

        return Analysis(
            targetFreq = targetFreq,
            userFreq = record.freq,
            cents = cents,
            octaveOffset = octaveOffset,
            direction = direction,
            severity = severity,
            headline = headline,
            tips = tips,
        )
    }
}
