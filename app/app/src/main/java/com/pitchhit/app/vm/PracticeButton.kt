package com.pitchhit.app.vm

/**
 * 「开始练习」按钮的纯文案逻辑（可 JVM 单测）。
 *
 * 历史问题：成就横幅挤出屏幕后，用户点不到按钮；引擎未就绪时按钮文字仍是
 * 「开始练习」，点了也没反应。把状态→文案抽出来，保证任何组合都有明确出口。
 */
object PracticeButton {

    /** 按钮文字。 */
    fun label(isRecording: Boolean, engineReady: Boolean): String =
        label(isRecording, engineReady, permissionDenied = false)

    /** 按钮文字（含权限被拒状态）。 */
    fun label(isRecording: Boolean, engineReady: Boolean, permissionDenied: Boolean): String = when {
        isRecording -> "■ 停止练习"
        permissionDenied -> "🎤 开启麦克风后开始"
        !engineReady -> "🎤 重试引擎并练习"
        else -> "🎤 开始练习"
    }

    /** 按钮上方的辅助提示；正常可练时不需要。 */
    fun hint(isRecording: Boolean, engineReady: Boolean): String? =
        hint(isRecording, engineReady, permissionDenied = false)

    /** 按钮上方的辅助提示（含权限被拒状态）。 */
    fun hint(isRecording: Boolean, engineReady: Boolean, permissionDenied: Boolean): String? = when {
        isRecording -> "唱出目标音并保持约 0.6 秒"
        permissionDenied -> "点按钮会请求麦克风权限，拒绝也可去设置页开启"
        !engineReady -> "音高引擎未就绪，点按钮会重新尝试加载"
        else -> null
    }

    /** 按钮底色（true=停止色）。 */
    fun isStopStyle(isRecording: Boolean): Boolean = isRecording
}
