package dev.andikune.iocloud.data.preferences

import android.content.Context

object DeveloperModePreferences {
    private const val PREFERENCES_NAME = "iocloud_developer_preferences"
    private const val KEY_ENABLED = "dev_mode_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}
