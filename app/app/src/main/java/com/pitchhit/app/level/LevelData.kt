package com.pitchhit.app.level

/**
 * 关卡静态数据模型与 6 大章 60 关的内置数据。
 *
 * 设计依据：设计文档《游戏化产品设计方案》第 3.1 节，
 * 用「音的数量 + 音程跨度 + 节奏 + 阈值 + 调性」五个维度螺旋递进：
 *   第 1 章 单音启蒙（7 关）
 *   第 2 章 双音衔接（10 关）
 *   第 3 章 音阶上行/下行（12 关）
 *   第 4 章 移动 do（10 关）
 *   第 5 章 八度挑战（10 关）
 *   第 6 章 实战曲目（11 关）
 */

/** 调性根音（半音偏移 0=C）对应的调名。 */
private val KEY_NAMES = listOf(
    "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B",
)

/** 返回调性根音偏移对应的调名，如 0 -> "C"、2 -> "D"。 */
fun keyName(root: Int): String =
    KEY_NAMES.getOrElse(((root % 12) + 12) % 12) { "C" }

/**
 * 章节数据。
 *
 * @property id        章节序号（1~6）
 * @property title     章节主题名
 * @property subtitle  一句话副标题
 */
data class Chapter(
    val id: Int,
    val title: String,
    val subtitle: String,
)

/**
 * 关卡数据。
 *
 * @property id              全局唯一关卡号（1~60，连续）
 * @property chapter         所属章节（1~6）
 * @property name            关卡名称
 * @property solfege         目标音序列（英文唱名列表，如 ["do","re","mi"]）
 * @property keyRoot         调性根音（半音偏移，0=C、2=D…）
 * @property octave          基准八度（如 4 表示中央 C 所在八度）
 * @property octaves         逐音八度；为空时每个音都使用 [octave]。用于第 5 章八度跳进（如 [3,4]）
 * @property starRequirement 推荐/目标星级（1~3，用于展示与结算参考）
 * @property tolerance       容错阈值（音分），随章节收紧：35 → 30 → 25
 * @property unlocked        默认是否解锁（仅第 1 关为 true，其余动态判断见 LevelViewModel）
 */
data class Level(
    val id: Int,
    val chapter: Int,
    val name: String,
    val solfege: List<String>,
    val keyRoot: Int = 0,
    val octave: Int = 4,
    val octaves: List<Int> = emptyList(),
    val starRequirement: Int = 1,
    val tolerance: Int = 35,
    val unlocked: Boolean = false,
) {
    /** 返回序列第 [index] 个音的实际八度。 */
    fun octaveAt(index: Int): Int =
        if (octaves.isNotEmpty() && index < octaves.size) octaves[index] else octave
}

/** 6 大章静态数据。 */
private val chapters: List<Chapter> = listOf(
    Chapter(1, "单音启蒙", "唱准一个音，逐个解锁"),
    Chapter(2, "双音衔接", "两音之间跳转，靶心移动"),
    Chapter(3, "音阶上下行", "级进到跳进，完整七声"),
    Chapter(4, "移动 do", "换调性，同一旋律"),
    Chapter(5, "八度挑战", "跨八度，音域拉伸"),
    Chapter(6, "实战曲目", "综合旋律片段"),
)

/** 60 关静态数据。 */
private val levels: List<Level> = buildLevels()

/** 返回所有章节。 */
fun allChapters(): List<Chapter> = chapters

/** 返回所有关卡（按 id 升序）。 */
fun allLevels(): List<Level> = levels

/** 返回指定章节下的所有关卡。 */
fun levelsOfChapter(chapterId: Int): List<Level> =
    levels.filter { it.chapter == chapterId }

/** 按 id 查找关卡，找不到返回 null。 */
fun findLevel(id: Int): Level? = levels.firstOrNull { it.id == id }

/** 关卡总数（应为 60）。 */
fun levelCount(): Int = levels.size

/** 章节总数（应为 6）。 */
fun chapterCount(): Int = chapters.size

/**
 * 内置生成 6 大章 60 关数据。
 *
 * 递进逻辑：
 *  - 第 1 章：7 个单音，容错放宽到 ±35；
 *  - 第 2 章：双音衔接（大二度/小二度/跳进），容错 ±30；
 *  - 第 3 章：三音级进 → 五音 → 完整七声 → 跳进/折返，容错 ±25；
 *  - 第 4 章：同一旋律换 7 种调性，容错收紧到 ±25；
 *  - 第 5 章：低/高八度 + 八度跳进（用 [octaves] 表达跨八度）；
 *  - 第 6 章：简化旋律片段（小星星、欢乐颂等），综合考察。
 */
private fun buildLevels(): List<Level> {
    val list = ArrayList<Level>(60)

    // ---- 第 1 章 单音启蒙（id 1~7）----
    val singleSolfeges = listOf("do", "re", "mi", "fa", "so", "la", "si")
    singleSolfeges.forEachIndexed { i, s ->
        list += Level(
            id = i + 1,
            chapter = 1,
            name = "单音 $s",
            solfege = listOf(s),
            tolerance = 35,
            starRequirement = 1,
            unlocked = i == 0, // 仅第 1 关默认解锁
        )
    }

    // ---- 第 2 章 双音衔接（id 8~17）----
    val doubleSolfege = listOf(
        listOf("do", "re"),
        listOf("re", "mi"),
        listOf("mi", "fa"),
        listOf("fa", "so"),
        listOf("so", "la"),
        listOf("la", "si"),
        listOf("si", "do"),
        listOf("do", "mi"),
        listOf("so", "do"),
        listOf("re", "so"),
    )
    doubleSolfege.forEachIndexed { i, seq ->
        list += Level(
            id = 8 + i,
            chapter = 2,
            name = "双音 ${seq.joinToString("→")}",
            solfege = seq,
            tolerance = 30,
            starRequirement = 1,
        )
    }

    // ---- 第 3 章 音阶上行/下行（id 18~29）----
    val scaleSolfege = listOf(
        listOf("do", "re", "mi"),
        listOf("re", "mi", "fa"),
        listOf("mi", "fa", "so"),
        listOf("fa", "so", "la"),
        listOf("so", "la", "si"),
        listOf("do", "re", "mi", "fa", "so"),
        listOf("so", "fa", "mi", "re", "do"),
        listOf("do", "re", "mi", "fa", "so", "la", "si"),
        listOf("si", "la", "so", "fa", "mi", "re", "do"),
        listOf("do", "mi", "so"),
        listOf("do", "fa", "la"),
        listOf("do", "re", "mi", "re", "do"),
    )
    val scaleNames = listOf(
        "三音级进 do-re-mi", "三音级进 re-mi-fa", "三音级进 mi-fa-so",
        "三音级进 fa-so-la", "三音级进 so-la-si", "五音上行 do-so",
        "五音下行 so-do", "完整七声上行", "完整七声下行",
        "三度跳进 do-mi-so", "四度跳进 do-fa-la", "折返 do-re-mi-re-do",
    )
    scaleSolfege.forEachIndexed { i, seq ->
        list += Level(
            id = 18 + i,
            chapter = 3,
            name = scaleNames[i],
            solfege = seq,
            tolerance = 25,
            starRequirement = 2,
        )
    }

    // ---- 第 4 章 移动 do（id 30~39）----
    // 同一旋律在 C/D/E/F/G/A/B 调下演唱。
    val movingDoRoots = listOf(0, 2, 4, 5, 7, 9, 11)
    val movingDoSolfege = listOf(
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "re", "mi"),
        listOf("do", "mi", "so"),
        listOf("do", "mi", "so"),
        listOf("do", "re", "mi", "fa", "so"),
    )
    val movingDoExtraRoots = listOf(0, 7, 5) // 后三关的调性
    movingDoSolfege.forEachIndexed { i, seq ->
        val root = if (i < 7) movingDoRoots[i] else movingDoExtraRoots[i - 7]
        val seqLabel = when {
            seq.size == 5 -> "五音 do-so"
            seq[1] == "mi" -> "do-mi-so"
            else -> "do-re-mi"
        }
        list += Level(
            id = 30 + i,
            chapter = 4,
            name = "${keyName(root)}调 $seqLabel",
            solfege = seq,
            keyRoot = root,
            tolerance = 25,
            starRequirement = 2,
        )
    }

    // ---- 第 5 章 八度挑战（id 40~49）----
    val octaveSpecs = listOf(
        Triple("低八度 do", 3, listOf("do")),
        Triple("高八度 do", 5, listOf("do")),
        Triple("低八度 so", 3, listOf("so")),
        Triple("高八度 so", 5, listOf("so")),
        Triple("八度跳进 do低→do高", 3, listOf("do", "do")),
        Triple("八度跳进 do高→do低", 5, listOf("do", "do")),
        Triple("八度跳进 so低→so高", 3, listOf("so", "so")),
        Triple("高八度音阶 do-re-mi", 5, listOf("do", "re", "mi")),
        Triple("低八度音阶 do-re-mi", 3, listOf("do", "re", "mi")),
        Triple("八度综合 do低-do高-so高", 3, listOf("do", "do", "so")),
    )
    octaveSpecs.forEachIndexed { i, (name, oct, seq) ->
        // 八度跳进关卡用 octaves 表达逐音八度。
        val octaves = when (name) {
            "八度跳进 do低→do高" -> listOf(3, 4)
            "八度跳进 do高→do低" -> listOf(5, 4)
            "八度跳进 so低→so高" -> listOf(3, 4)
            "八度综合 do低-do高-so高" -> listOf(3, 4, 4)
            else -> emptyList()
        }
        list += Level(
            id = 40 + i,
            chapter = 5,
            name = name,
            solfege = seq,
            octave = oct,
            octaves = octaves,
            tolerance = 25,
            starRequirement = 2,
        )
    }

    // ---- 第 6 章 实战曲目（id 50~60）----
    val songSpecs = listOf(
        "小星星 A 段" to listOf("do", "do", "so", "so", "la", "la", "so"),
        "小星星 B 段" to listOf("fa", "fa", "mi", "mi", "re", "re", "do"),
        "小星星 完整" to listOf("do", "do", "so", "so", "la", "la", "so", "fa", "fa", "mi", "mi", "re", "re", "do"),
        "欢乐颂 A 段" to listOf("mi", "mi", "fa", "so", "so", "fa", "mi", "re", "do", "do", "re", "mi", "mi", "re", "re"),
        "欢乐颂 B 段" to listOf("mi", "mi", "fa", "so", "so", "fa", "mi", "re", "do", "do", "re", "mi", "re", "do", "do"),
        "玛丽有只小羊羔" to listOf("mi", "re", "do", "re", "mi", "mi", "mi"),
        "两只老虎 A 段" to listOf("do", "re", "mi", "do", "do", "re", "mi", "do"),
        "两只老虎 B 段" to listOf("mi", "fa", "so", "mi", "fa", "so"),
        "铃儿响叮当" to listOf("mi", "mi", "mi", "mi", "mi", "mi", "mi", "so", "do", "re", "mi"),
        "摇篮曲片段" to listOf("do", "mi", "so", "mi", "do", "mi", "so", "mi"),
        "终章 完整八度" to listOf("do", "re", "mi", "fa", "so", "la", "si", "do"),
    )
    songSpecs.forEachIndexed { i, (name, seq) ->
        list += Level(
            id = 50 + i,
            chapter = 6,
            name = name,
            solfege = seq,
            tolerance = 25,
            starRequirement = 3,
        )
    }

    return list
}
