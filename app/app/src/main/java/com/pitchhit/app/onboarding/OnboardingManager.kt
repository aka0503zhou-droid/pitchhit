package com.pitchhit.app.onboarding

import android.content.Context

/** 首次使用引导的「是否已展示」持久化。 */
class OnboardingManager(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 是否需要展示引导：默认展示，展示完成后不再打扰。 */
    fun shouldShow(): Boolean = prefs.getBoolean(KEY_SHOWN, false) == false

    /** 标记引导已完成。 */
    fun markShown() {
        prefs.edit().putBoolean(KEY_SHOWN, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "pitchhit_onboarding"
        private const val KEY_SHOWN = "shown"

        @Volatile
        private var instance: OnboardingManager? = null

        fun get(context: Context): OnboardingManager =
            instance ?: synchronized(this) {
                instance ?: OnboardingManager(context).also { instance = it }
            }
    }
}
