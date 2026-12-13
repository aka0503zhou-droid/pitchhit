package com.pitchhit.app.vm

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 把「音分差」翻译成唱歌的人能直接用的语言（纯 Kotlin，可 JVM 单测）。
 *
 * ## 为什么需要它
 *
 * 判定只在 ±5 / ±25 / ±50 音分上分档，超过 50 音分一律显示「偏高/偏低」。
 * 但真实场景里「偏高 60 音分」和「你把 re 唱成了 mi」是完全不同的两件事：
 *   - 前者微调气息就能回来，说「偏高」有用；
 *   - 后者差了 200~400 音分，**你已经在唱另一个音了**，再听一百遍「偏高」也调不回来，
 *     只会得到「这个 App 一直说我不准」的挫败感。
 *
 * 所以超出 50 音分时，必须明确告诉用户「你现在唱的是 D4，比目标 C4 高 2 个半音」，
 * 也就是把频率差换算成**半音/音程**，而不是继续用音分讲细节。
 */
object PitchDiagnosis {

    /** 一个半音 = 100 音分。 */
    private const val CENTS_PER_SEMITONE = 100.0

    /** 音程名（按半音数 0..12）。 */
    private val INTERVAL_NAMES = arrayOf(
        "同音",       // 0
        "小二度",     // 1
        "大二度",     // 2（一个全音）
        "小三度",     // 3
        "大三度",     // 4
        "纯四度",     // 5
        "三全音",     // 6
        "纯五度",     // 7
        "小六度",     // 8
        "大六度",     // 9
        "小七度",     // 10
        "大七度",     // 11
        "纯八度",     // 12
    )

    /** 诊断结果。 */
    data class Result(
        /**
         * 相对目标音的半音差：0 = 同一个音（只是没唱准）；
         * +2 = 高了两个半音（例如目标 do 唱成了 re）；-1 = 低了一个半音。
         * 已把八度差折算进来，所以 -12 表示「低了一个八度」。
         */
        val semitones: Int,
        /** true = 偏高/偏高八度；false = 偏低/偏低八度。 */
        val sharp: Boolean,
        /** 音程名，如「大二度」「纯八度」。 */
        val intervalName: String,
        /**
         * 是否属于「唱成别的音了」：|semitones| >= 1。
         * 为 true 时不应再劝「微调」，而应先让用户听清目标音。
         */
        val isWrongNote: Boolean,
    ) {
        /** 半音差的中文描述，如「高 2 个半音」。 */
        val offsetText: String
            get() = when {
                semitones == 0 -> "同一音高"
                semitones > 0 -> "高 $semitones 个半音"
                else -> "低 ${-semitones} 个半音"
            }
    }

    /**
     * 由「折八度后的音分差 + 八度偏移」推出半音级诊断。
     *
     * @param cents [PitchMath.evaluate] 给出的音分差（已折叠到 ±600 内）。
     * @param octaveOffset 八度差（-1 低一个八度 / +1 高一个八度）。
     */
    fun describe(cents: Double, octaveOffset: Int): Result {
        val total = cents + octaveOffset * 1200.0
        val semitones = (total / CENTS_PER_SEMITONE).roundToInt()
        val absSt = abs(semitones)
        return Result(
            semitones = semitones,
            // 方向必须看 total 的符号，不能看 semitones 的符号：
            // |total| < 50 时 semitones 会四舍五入成 0，符号信息只存在于 total 里。
            // 曾经写成 `semitones > 0`，导致「偏高 20 音分」被显示成「偏低 20 音分」。
            sharp = total > 0.0,
            intervalName = INTERVAL_NAMES.getOrElse(absSt) { "$absSt 个半音" },
            isWrongNote = absSt >= 1,
        )
    }

    /**
     * 生成一句可直接展示的建议。
     *
     * @param targetName 目标音名（如 C4）
     * @param actualName 实唱音名（如 D4），未知时传 "--"
     */
    fun advice(cents: Double, octaveOffset: Int, targetName: String, actualName: String): String {
        val r = describe(cents, octaveOffset)

        if (!r.isWrongNote) {
            // 同一个音，只是没咬准：给可执行的动作，不要给半音概念。
            // 门槛用「完美」的 5 音分：20 音分虽然算「音准」，但已经听得出来，
            // 这时只夸不教，用户就失去了往靶心再靠一点的方向。
            val absCents = abs(cents).roundToInt()
            return when {
                absCents <= 5 -> "已经贴在靶心上了，保持这个感觉"
                r.sharp -> "只高约 $absCents 音分，气息收一点点就回来了"
                else -> "只低约 $absCents 音分，多一点支撑就上去了"
            }
        }

        val actual = if (actualName == "--") "相邻的音" else actualName
        return buildString {
            append("你现在唱的是 $actual，比目标 $targetName ${r.offsetText}（${r.intervalName}）。")
            append(
                when {
                    // 差到半音以上：先解决「唱哪个音」，不要再谈音分
                    abs(r.semitones) >= 2 -> "这不是准不准的问题，是唱成了另一个音——先点音符听一遍标准音，再跟着唱。"
                    else -> "只差一个半音，注意别把相邻的键唱进来。"
                }
            )
        }
    }
}
