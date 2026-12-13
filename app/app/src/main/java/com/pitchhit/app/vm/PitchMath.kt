package com.pitchhit.app.vm

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 音高数学工具（纯函数，无 Android / JNI 依赖，便于单元测试）。
 *
 * 与 Go 引擎侧 `pitch/standard.go` 的语义保持一致：
 *   - 十二平均律，A4 = 440Hz；
 *   - 唱名相对主音的半音偏移 do=0, re=2, mi=4, fa=5, so=7, la=9, si=11；
 *   - 音分公式 cents = 1200 * log2(f / f_ref)。
 *
 * 存在的意义：标准音播放与判定不应依赖 JNI（原生库加载失败时会静默失效），
 * 这里用纯 Kotlin 计算，既消除故障面，又能被单元测试覆盖。
 */
object PitchMath {

    /** 唱名 → 相对主音的半音数（大调自然音阶）。 */
    private val SOLFEGE_STEPS = mapOf(
        "do" to 0,
        "re" to 2,
        "mi" to 4,
        "fa" to 5,
        "so" to 7,
        "la" to 9,
        "si" to 11,
    )

    /** 半音索引 → 音名。 */
    private val NOTE_NAMES = arrayOf(
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B",
    )

    /** A4 基准频率（Hz）。 */
    private const val A4 = 440.0

    /** A4 的 MIDI 音高号。 */
    private const val A4_MIDI = 69

    /** 八度折叠结果。 */
    data class FoldResult(
        /** 折叠到目标八度后的频率。 */
        val foldedFreq: Double,
        /** 用户相对目标音的八度差：-1 表示低一个八度，+1 表示高一个八度，0 表示同八度。 */
        val octaveOffset: Int,
    )

    /**
     * 查询某唱名在某调性、某八度下的标准频率（Hz）。
     *
     * @param keyRoot 主音半音索引（C=0 … B=11）
     * @param solfege 唱名（do/re/mi/fa/so/la/si），非法唱名返回 0
     * @param octave  八度（C4 的 octave=4）
     */
    fun standardFrequency(keyRoot: Int, solfege: String, octave: Int): Double {
        val step = SOLFEGE_STEPS[solfege] ?: return 0.0
        var index = keyRoot + step
        var oct = octave
        while (index >= 12) { index -= 12; oct++ }
        while (index < 0) { index += 12; oct-- }
        return frequencyOf(index, oct)
    }

    /**
     * 由音名字符串（如 "C4"、"A#3"、"Bb3"）求标准频率。
     * 用于历史记录回放：记录里只存了目标音名，需要还原成频率才能试听、对比。
     * 无法解析时返回 0。
     */
    fun parseNoteName(noteName: String): Double {
        val m = Regex("^([A-Ga-g])([#b]?)(\\d+)$").matchEntire(noteName.trim()) ?: return 0.0
        val natural = when (m.groupValues[1].uppercase()) {
            "C" -> 0; "D" -> 2; "E" -> 4; "F" -> 5
            "G" -> 7; "A" -> 9; "B" -> 11
            else -> return 0.0
        }
        var index = natural + when (m.groupValues[2]) {
            "#" -> 1
            "b" -> -1
            else -> 0
        }
        var octave = m.groupValues[3].toIntOrNull() ?: return 0.0
        while (index >= 12) { index -= 12; octave++ }
        while (index < 0) { index += 12; octave-- }
        return frequencyOf(index, octave)
    }

    /** 由半音索引与八度求频率（十二平均律）。 */
    fun frequencyOf(noteIndex: Int, octave: Int): Double {
        val midi = (octave + 1) * 12 + noteIndex
        return A4 * 2.0.pow((midi - A4_MIDI) / 12.0)
    }

    /** 由频率求最接近的半音索引与八度，以及相对该半音的音分偏差。 */
    fun noteOf(freq: Double): Triple<Int, Int, Double> {
        if (freq <= 0.0) return Triple(0, 0, 0.0)
        val midiExact = A4_MIDI + 12.0 * ln(freq / A4) / ln(2.0)
        val midi = midiExact.roundToInt()
        val cents = (midiExact - midi) * 100.0
        val index = ((midi % 12) + 12) % 12
        val octave = midi / 12 - 1
        return Triple(index, octave, cents)
    }

    /** 音名格式化，如 (9, 4) → "A4"。 */
    fun formatNoteName(noteIndex: Int, octave: Int): String {
        val idx = ((noteIndex % 12) + 12) % 12
        return NOTE_NAMES[idx] + octave
    }

    /**
     * 两频率间的音分差：正表示 [freq] 高于 [ref]。
     */
    fun cents(freq: Double, ref: Double): Double {
        if (freq <= 0.0 || ref <= 0.0) return 0.0
        return 1200.0 * ln(freq / ref) / ln(2.0)
    }

    /**
     * 将 [userFreq] 折叠到离 [targetFreq] 最近的同名八度（八度等价）。
     *
     * 动机：音准训练的目标是「唱对音级」，而非「唱对绝对八度」。男声唱 do 通常落在
     * C3，若目标设为 C4，严格比较会得到 -1200 音分、永远判「偏低」，App 不可用。
     * 折叠后仅比较音级内的偏差（|cents| ≤ 600），同时把八度差单独返回，供 UI 提示。
     *
     * @return 折叠频率与实际八度差；参数非法时原样返回、八度差为 0
     */
    fun foldToOctave(userFreq: Double, targetFreq: Double): FoldResult {
        if (userFreq <= 0.0 || targetFreq <= 0.0) {
            return FoldResult(userFreq, 0)
        }
        // k = round(log2(target / user))：把 user 乘以 2^k 拉到 target 附近
        val k = (ln(targetFreq / userFreq) / ln(2.0)).roundToLong().toInt()
        val folded = userFreq * 2.0.pow(k.toDouble())
        // 用户比目标低 k 个八度 → offset = -k
        return FoldResult(folded, -k)
    }

    /**
     * 八度差的中文提示，同八度返回 null。
     */
    fun octaveHint(octaveOffset: Int): String? = when {
        octaveOffset < 0 -> "低 ${-octaveOffset} 个八度"
        octaveOffset > 0 -> "高 $octaveOffset 个八度"
        else -> null
    }

    /** 判定容差：避免浮点误差把恰好 25.0 / 50.0 音分算成 25.0000001 而错判（与 Go 侧 eps 对齐）。 */
    private const val GRADE_EPS = 1e-6

    /** 判定等级阈值：完美 ≤5、音准 ≤25、合格 ≤50（音分，取绝对值）。 */
    fun gradeOf(cents: Double): Int = when {
        abs(cents) <= 5.0 + GRADE_EPS -> 0   // PERFECT
        abs(cents) <= 25.0 + GRADE_EPS -> 1  // ON_PITCH
        abs(cents) <= 50.0 + GRADE_EPS -> 2  // CLOSE
        else -> 3                            // OFF
    }

    /** 一次判定的完整结果（纯数据，供 ViewModel 与测试共用）。 */
    data class Evaluation(
        /** 折叠到目标八度后的音分偏差（正=偏高）。 */
        val cents: Double,
        /** 相对目标音的八度差。 */
        val octaveOffset: Int,
        /** 等级索引：0 完美 / 1 音准 / 2 合格 / 3 偏高偏低。 */
        val gradeIndex: Int,
    )

    /**
     * 判定链路唯一入口：用户频率 + 目标频率 → 等级。
     *
     * ViewModel 与单元测试共用同一份实现，避免「测试自己拼装算法、产品代码另行拼装」
     * 造成两套逻辑漂移（正是「一直判不准」这类问题最难被发现的原因）。
     *
     * @return null 表示无法判定（频率非法/非有限值/目标非法），调用方应按「未检测到音高」处理
     */
    fun evaluate(userFreq: Double, targetFreq: Double): Evaluation? {
        if (!userFreq.isFinite() || !targetFreq.isFinite()) return null
        if (userFreq <= 0.0 || targetFreq <= 0.0) return null
        val fold = foldToOctave(userFreq, targetFreq)
        if (!fold.foldedFreq.isFinite()) return null
        val c = cents(fold.foldedFreq, targetFreq)
        if (!c.isFinite()) return null
        return Evaluation(cents = c, octaveOffset = fold.octaveOffset, gradeIndex = gradeOf(c))
    }
}
