package com.pitchhit.app.vm

/**
 * 计分规则（纯 Kotlin，可 JVM 单测）。
 *
 * 把 150 / 100 / 60 这些魔法数字从 ViewModel 里收拢出来，只有两个目的：
 *   1. **单一事实来源**：验收测试断言的是同一份规则，而不是测试里再抄一遍数字
 *      （抄一遍就一定会漂移：改了实现忘了改测试，测试变成「验证自己」）；
 *   2. 让「唱得多准值多少分」变成可讨论的产品参数，而不是散落在 `onGrade` 里的字面量。
 *
 * 注意 gradeIndex 与判定档位是绑定关系（见 [PitchMath] 的 gradeOf）：
 *   0 = 完美（≤5 音分）、1 = 音准（5~25）、2 = 合格（25~50）、3 = 偏高/偏低（>50）。
 */
object ScoringRule {

    /** 完美命中的得分。 */
    const val PERFECT_GAIN = 150

    /** 音准命中的得分。 */
    const val ON_PITCH_GAIN = 100

    /** 合格（不进连击、不掉生命）的得分。 */
    const val CLOSE_GAIN = 60

    /** 脱靶得分（不扣分，但断连击、扣生命）。 */
    const val MISS_GAIN = 0

    /**
     * 按判定档位取本次得分。
     *
     * @param gradeIndex [PitchMath.evaluate] 返回的档位下标（0..3）。
     */
    fun gainOf(gradeIndex: Int): Int = when (gradeIndex) {
        0 -> PERFECT_GAIN
        1 -> ON_PITCH_GAIN
        2 -> CLOSE_GAIN
        else -> MISS_GAIN
    }

    /** 该档位是否算「命中」（进连击、可推进关卡）。 */
    fun isHit(gradeIndex: Int): Boolean = gradeIndex == 0 || gradeIndex == 1
}
