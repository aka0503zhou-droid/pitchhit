package com.pitchhit.app.achievement

/**
 * 成就稀有度（对应设计文档 3.2 节的四档稀有度）。
 */
enum class Rarity(val label: String) {
    COMMON("普通"),
    RARE("稀有"),
    EPIC("史诗"),
    LEGENDARY("传说"),
}

/**
 * 成就解锁条件类型（用于 UI 展示标签，及 [AchievementManager] 判定分支的可读化）。
 */
enum class ConditionType(val label: String) {
    PRACTICE_COMPLETE("完成练习"),
    PERFECT_HIT("完美判定"),
    COMBO_REACHED("达成连击"),
    ON_PITCH_COUNT("累计音准"),
    SCALE_MASTERED("音阶大师"),
    ALL_KEYS("全调性"),
    CHAPTER_FLAWLESS("零失误"),
    SCORE_REACHED("单局得分"),
    DAILY_STREAK("连续登录"),
    COLLECT_ALL("集齐成就"),
}

/**
 * 成就定义。
 *
 * @param id            全局唯一标识，与持久化 key 一一对应
 * @param name          成就名称
 * @param description   解锁条件描述（未解锁时展示在成就墙上）
 * @param emoji         成就图标
 * @param rarity        稀有度（决定边框颜色）
 * @param conditionType 解锁条件类型
 * @param target        目标数值（如 10 连击、100 次、1000 分、7 天）
 */
data class Achievement(
    val id: String,
    val name: String,
    val description: String,
    val emoji: String,
    val rarity: Rarity,
    val conditionType: ConditionType,
    val target: Int = 0,
)

/**
 * 内置 10 个成就（严格对齐设计文档第 3.2 节）。
 */
val AllAchievements: List<Achievement> = listOf(
    Achievement(
        id = "first_practice",
        name = "初试啼声",
        description = "完成第一次练习",
        emoji = "🐣",
        rarity = Rarity.COMMON,
        conditionType = ConditionType.PRACTICE_COMPLETE,
        target = 1,
    ),
    Achievement(
        id = "perfect_hit",
        name = "正中靶心",
        description = "单音偏差 ≤5 音分（完美判定）",
        emoji = "🎯",
        rarity = Rarity.COMMON,
        conditionType = ConditionType.PERFECT_HIT,
        target = 1,
    ),
    Achievement(
        id = "combo_10",
        name = "十连珠",
        description = "达成 10 连击",
        emoji = "🔟",
        rarity = Rarity.RARE,
        conditionType = ConditionType.COMBO_REACHED,
        target = 10,
    ),
    Achievement(
        id = "on_pitch_100",
        name = "百步穿杨",
        description = "累计 100 次「音准」判定",
        emoji = "🏹",
        rarity = Rarity.RARE,
        conditionType = ConditionType.ON_PITCH_COUNT,
        target = 100,
    ),
    Achievement(
        id = "scale_master",
        name = "音阶大师",
        description = "一次性唱准 do-re-mi-fa-so-la-si 七个音",
        emoji = "🎼",
        rarity = Rarity.RARE,
        conditionType = ConditionType.SCALE_MASTERED,
        target = 7,
    ),
    Achievement(
        id = "all_keys",
        name = "全调通吃",
        description = "完成 C/D/E/F/G/A/B 全部调性的关卡",
        emoji = "🌈",
        rarity = Rarity.EPIC,
        conditionType = ConditionType.ALL_KEYS,
        target = 7,
    ),
    Achievement(
        id = "chapter_flawless",
        name = "零失误传说",
        description = "一整章所有关卡零失误三星通关",
        emoji = "💎",
        rarity = Rarity.EPIC,
        conditionType = ConditionType.CHAPTER_FLAWLESS,
        target = 1,
    ),
    Achievement(
        id = "golden_voice",
        name = "金嗓子",
        description = "单局总分 ≥1000",
        emoji = "👑",
        rarity = Rarity.EPIC,
        conditionType = ConditionType.SCORE_REACHED,
        target = 1000,
    ),
    Achievement(
        id = "daily_streak_7",
        name = "七日之约",
        description = "连续 7 天登录练习",
        emoji = "☀️",
        rarity = Rarity.RARE,
        conditionType = ConditionType.DAILY_STREAK,
        target = 7,
    ),
    Achievement(
        id = "collect_all",
        name = "全能王",
        description = "集齐其余 9 个成就",
        emoji = "🌟",
        rarity = Rarity.LEGENDARY,
        conditionType = ConditionType.COLLECT_ALL,
        target = 9,
    ),
)
