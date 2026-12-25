package com.aidomari.app.core.lockscreen

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LockScreenTarget {
    ALL,
    BOOKMARK_ONLY,
    DAYS_AGO,
}

data class LockScreenConfig(
    val isEnabled: Boolean = false,
    val target: LockScreenTarget = LockScreenTarget.ALL,
    val daysThreshold: Int = DEFAULT_DAYS_THRESHOLD,
    val cooldownMinutes: Int = DEFAULT_COOLDOWN_MINUTES,
) {
    companion object {
        const val DEFAULT_DAYS_THRESHOLD = 3
        const val DEFAULT_COOLDOWN_MINUTES = 15
        val COOLDOWN_MINUTE_OPTIONS = listOf(0, 5, 15, 30, 60)
    }
}

object LockScreenCooldownPolicy {
    private const val MILLIS_PER_MINUTE = 60_000L

    fun isWithinCooldown(
        lastClosedAtMillis: Long,
        cooldownMinutes: Int,
        nowMillis: Long,
    ): Boolean {
        if (cooldownMinutes <= 0 || lastClosedAtMillis <= 0L) return false
        val elapsedMillis = nowMillis - lastClosedAtMillis
        if (elapsedMillis < 0L) return false
        return elapsedMillis < cooldownMinutes.toLong() * MILLIS_PER_MINUTE
    }
}

class LockScreenPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<LockScreenConfig> = _config.asStateFlow()

    private fun loadConfig(): LockScreenConfig {
        val isEnabled = prefs.getBoolean(KEY_ENABLED, false)
        val targetName = prefs.getString(KEY_TARGET, LockScreenTarget.ALL.name)
            ?: LockScreenTarget.ALL.name
        val target = try {
            LockScreenTarget.valueOf(targetName)
        } catch (_: Exception) {
            LockScreenTarget.ALL
        }
        val daysThreshold = prefs.getInt(KEY_DAYS_THRESHOLD, LockScreenConfig.DEFAULT_DAYS_THRESHOLD)
        val cooldownMinutes = prefs
            .getInt(KEY_COOLDOWN_MINUTES, LockScreenConfig.DEFAULT_COOLDOWN_MINUTES)
            .coerceAtLeast(0)
        return LockScreenConfig(
            isEnabled = isEnabled,
            target = target,
            daysThreshold = daysThreshold,
            cooldownMinutes = cooldownMinutes,
        )
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _config.value = _config.value.copy(isEnabled = enabled)
    }

    fun setTarget(target: LockScreenTarget) {
        prefs.edit().putString(KEY_TARGET, target.name).apply()
        _config.value = _config.value.copy(target = target)
    }

    fun setDaysThreshold(daysThreshold: Int) {
        prefs.edit().putInt(KEY_DAYS_THRESHOLD, daysThreshold).apply()
        _config.value = _config.value.copy(daysThreshold = daysThreshold)
    }

    fun setCooldownMinutes(cooldownMinutes: Int) {
        val normalized = cooldownMinutes.coerceAtLeast(0)
        prefs.edit().putInt(KEY_COOLDOWN_MINUTES, normalized).apply()
        _config.value = _config.value.copy(cooldownMinutes = normalized)
    }

    fun recordCardClosed(closedAtMillis: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_DISMISSED_AT, closedAtMillis).apply()
    }

    fun getLastCardClosedAt(): Long = prefs.getLong(KEY_LAST_DISMISSED_AT, 0L)

    fun isWithinCooldown(nowMillis: Long = System.currentTimeMillis()): Boolean =
        LockScreenCooldownPolicy.isWithinCooldown(
            lastClosedAtMillis = getLastCardClosedAt(),
            cooldownMinutes = _config.value.cooldownMinutes,
            nowMillis = nowMillis,
        )

    fun updateConfig(config: LockScreenConfig) {
        val normalizedConfig = config.copy(cooldownMinutes = config.cooldownMinutes.coerceAtLeast(0))
        prefs.edit()
            .putBoolean(KEY_ENABLED, normalizedConfig.isEnabled)
            .putString(KEY_TARGET, normalizedConfig.target.name)
            .putInt(KEY_DAYS_THRESHOLD, normalizedConfig.daysThreshold)
            .putInt(KEY_COOLDOWN_MINUTES, normalizedConfig.cooldownMinutes)
            .apply()
        _config.value = normalizedConfig
    }

    companion object {
        private const val PREFS_NAME = "aidomari_lock_screen_prefs"
        private const val KEY_ENABLED = "lock_screen_enabled"
        private const val KEY_TARGET = "lock_screen_target"
        private const val KEY_DAYS_THRESHOLD = "lock_screen_days_threshold"
        private const val KEY_COOLDOWN_MINUTES = "lock_screen_cooldown_minutes"
        private const val KEY_LAST_DISMISSED_AT = "lock_screen_last_dismissed_at"
    }
}
