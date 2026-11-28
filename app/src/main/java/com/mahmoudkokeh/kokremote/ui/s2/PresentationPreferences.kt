package com.mahmoudkokeh.kokremote.ui.s2

import android.content.SharedPreferences
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.HidKeyCode
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import com.mahmoudkokeh.kokremote.hid.MODIFIER_LEFT_SHIFT

internal enum class PresentationAction(val label: Int) {
    Next(R.string.pres_next),
    Previous(R.string.pres_previous),
    Start(R.string.pres_start),
    StartCurrent(R.string.pres_start_current),
    End(R.string.pres_end),
    BlackScreen(R.string.pres_black),
}

internal enum class PresentationProfile(val label: Int) {
    Generic(R.string.pres_generic),
    PowerPoint(R.string.pres_powerpoint),
    Impress(R.string.pres_impress),
    GoogleSlides(R.string.pres_google_slides);

    fun defaultStroke(action: PresentationAction): KeyboardStroke? = when (this) {
        Generic -> when (action) {
            PresentationAction.Next -> KeyboardStroke(HidKeyCode.RIGHT_ARROW)
            PresentationAction.Previous -> KeyboardStroke(HidKeyCode.LEFT_ARROW)
            PresentationAction.End -> KeyboardStroke(HidKeyCode.ESCAPE)
            else -> null
        }
        PowerPoint -> when (action) {
            PresentationAction.Next -> KeyboardStroke(HidKeyCode.RIGHT_ARROW)
            PresentationAction.Previous -> KeyboardStroke(HidKeyCode.LEFT_ARROW)
            PresentationAction.Start -> KeyboardStroke(HidKeyCode.F5)
            PresentationAction.StartCurrent -> KeyboardStroke(HidKeyCode.F5, MODIFIER_LEFT_SHIFT)
            PresentationAction.End -> KeyboardStroke(HidKeyCode.ESCAPE)
            PresentationAction.BlackScreen -> KeyboardStroke(HidKeyCode.B)
        }
        Impress, GoogleSlides -> null
    }
}

internal enum class PresentationReminder(val label: Int, val flag: Int) {
    Halfway(R.string.pres_alert_halfway, 1),
    FiveMinutes(R.string.pres_alert_five, 2),
    OneMinute(R.string.pres_alert_one, 4),
    Finished(R.string.pres_alert_finished, 8);

    fun timeAt(durationMillis: Long): Long = when (this) {
        Halfway -> durationMillis / 2
        FiveMinutes -> durationMillis - 300_000L
        OneMinute -> durationMillis - 60_000L
        Finished -> durationMillis
    }
}

internal val PresentationDurationRange = 1..999
internal val PresentationDurationPresets = listOf(5, 10, 15, 20, 30)

internal data class PresentationPreferences(
    val profile: PresentationProfile = PresentationProfile.PowerPoint,
    val countdown: Boolean = false,
    val durationMinutes: Int = 15,
    val reminders: Int = PresentationReminder.Finished.flag,
    val startTimerWithShow: Boolean = false,
    val volumeKeys: Boolean = true,
    val reverseVolume: Boolean = false,
    val keepAwake: Boolean = true,
    // NONE is an explicit override that clears a profile's default.
    val mappings: Map<Pair<PresentationProfile, PresentationAction>, KeyboardStroke> = emptyMap(),
) {
    fun stroke(action: PresentationAction): KeyboardStroke? =
        (mappings[profile to action] ?: profile.defaultStroke(action))?.takeUnless { it.key == HidKeyCode.NONE }

    fun withStroke(action: PresentationAction, stroke: KeyboardStroke?): PresentationPreferences {
        val mapping = profile to action
        return copy(mappings = if (stroke == profile.defaultStroke(action)) mappings - mapping
            else mappings + (mapping to (stroke ?: KeyboardStroke(HidKeyCode.NONE))))
    }

    fun resetProfile() = copy(mappings = mappings.filterKeys { it.first != profile })

    fun save(store: SharedPreferences) {
        val editor = store.edit()
            .putString("presentation_profile", profile.name)
            .putBoolean("presentation_countdown", countdown)
            .putInt("presentation_minutes", durationMinutes)
            .putInt("presentation_reminders", reminders)
            .putBoolean("presentation_start_timer", startTimerWithShow)
            .putBoolean("presentation_volume_keys", volumeKeys)
            .putBoolean("presentation_reverse_volume", reverseVolume)
            .putBoolean("presentation_keep_awake", keepAwake)
        for (profile in PresentationProfile.entries) {
            for (action in PresentationAction.entries) {
                val setting = mappingSetting(profile, action)
                val stroke = mappings[profile to action]
                if (stroke == null) {
                    editor.remove(setting)
                } else {
                    editor.putString(setting, "${stroke.key.name}:${stroke.modifiers}")
                }
            }
        }
        editor.apply()
    }

    companion object {
        fun load(store: SharedPreferences): PresentationPreferences {
            val defaults = PresentationPreferences()
            val mappings = buildMap {
                for (profile in PresentationProfile.entries) {
                    for (action in PresentationAction.entries) {
                        val saved = store.getString(mappingSetting(profile, action), null) ?: continue
                        val key = HidKeyCode.entries.firstOrNull { it.name == saved.substringBefore(':') } ?: continue
                        val modifiers = saved.substringAfter(':', "").toIntOrNull()?.takeIf { it in 0..15 } ?: continue
                        put(profile to action, KeyboardStroke(key, modifiers))
                    }
                }
            }
            val profileName = store.getString("presentation_profile", null)
            return PresentationPreferences(
                profile = PresentationProfile.entries.firstOrNull { it.name == profileName } ?: defaults.profile,
                countdown = store.getBoolean("presentation_countdown", defaults.countdown),
                durationMinutes = store.getInt("presentation_minutes", defaults.durationMinutes)
                    .coerceIn(PresentationDurationRange),
                reminders = store.getInt("presentation_reminders", defaults.reminders),
                startTimerWithShow = store.getBoolean("presentation_start_timer", defaults.startTimerWithShow),
                volumeKeys = store.getBoolean("presentation_volume_keys", defaults.volumeKeys),
                reverseVolume = store.getBoolean("presentation_reverse_volume", defaults.reverseVolume),
                keepAwake = store.getBoolean("presentation_keep_awake", defaults.keepAwake),
                mappings = mappings,
            )
        }

        private fun mappingSetting(profile: PresentationProfile, action: PresentationAction) =
            "presentation_key_${profile.name}_${action.name}"
    }
}
