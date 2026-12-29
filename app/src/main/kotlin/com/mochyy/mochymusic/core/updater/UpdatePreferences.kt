package com.mochyy.mochymusic.core.updater

import android.content.Context

const val PREFS_NAME = "settings"
private const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
private const val KEY_UPDATE_NOTIFICATIONS = "update_notifications"

private fun Context.updatePreferences() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

fun getAutoUpdateCheckSetting(context: Context): Boolean =
    context.updatePreferences().getBoolean(KEY_AUTO_UPDATE_CHECK, true)

fun getUpdateNotificationsSetting(context: Context): Boolean =
    context.updatePreferences().getBoolean(KEY_UPDATE_NOTIFICATIONS, true)

fun saveUpdateNotificationsSetting(context: Context, enabled: Boolean) {
    context.updatePreferences().edit().putBoolean(KEY_UPDATE_NOTIFICATIONS, enabled).apply()
}
