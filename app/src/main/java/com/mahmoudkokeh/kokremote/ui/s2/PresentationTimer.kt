package com.mahmoudkokeh.kokremote.ui.s2

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

internal data class PresentationTimerSession(
    val durationMinutes: Int,
    val reminders: Int,
    val accumulatedMillis: Long,
    val startedAt: Long,
) {
    val running get() = startedAt >= 0L
    val durationMillis get() = durationMinutes * 60_000L

    fun elapsed(now: Long = SystemClock.elapsedRealtime()): Long =
        accumulatedMillis + if (running) (now - startedAt).coerceAtLeast(0L) else 0L
}

internal class PresentationTimer {
    var session by mutableStateOf<PresentationTimerSession?>(null)
        private set
    private var handledReminders = 0

    fun start(preferences: PresentationPreferences) {
        if (session != null) return
        session = PresentationTimerSession(
            durationMinutes = if (preferences.countdown) preferences.durationMinutes else 0,
            reminders = preferences.reminders,
            accumulatedMillis = 0L,
            startedAt = SystemClock.elapsedRealtime(),
        )
    }

    fun toggle(preferences: PresentationPreferences) {
        val current = session
        val now = SystemClock.elapsedRealtime()
        when {
            current == null -> start(preferences)
            current.running -> session = current.copy(accumulatedMillis = current.elapsed(now), startedAt = -1L)
            else -> session = current.copy(startedAt = now)
        }
    }

    fun reset() {
        session = null
        handledReminders = 0
    }

    fun pendingReminders(current: PresentationTimerSession): List<PresentationReminder> =
        PresentationReminder.entries.filter {
            current.reminders and it.flag != 0 && handledReminders and it.flag == 0 &&
                it.timeAt(current.durationMillis) > 0L
        }

    fun markHandled(reminder: PresentationReminder) {
        handledReminders = handledReminders or reminder.flag
    }

    companion object {
        val saver = listSaver<PresentationTimer, Long>(
            save = { timer ->
                val current = timer.session
                if (current == null) emptyList() else listOf(
                    current.durationMinutes.toLong(), current.reminders.toLong(),
                    current.accumulatedMillis, current.startedAt, timer.handledReminders.toLong(),
                )
            },
            restore = { values ->
                PresentationTimer().apply {
                    session = PresentationTimerSession(
                        values[0].toInt(), values[1].toInt(), values[2], values[3],
                    )
                    handledReminders = values[4].toInt()
                }
            },
        )
    }
}

@Composable
internal fun rememberPresentationTimer(): PresentationTimer =
    rememberSaveable(saver = PresentationTimer.saver) { PresentationTimer() }

@Composable
internal fun PresentationTimerAlerts(timer: PresentationTimer, foreground: Boolean) {
    val session = timer.session
    val context = LocalContext.current.applicationContext
    LaunchedEffect(timer, session, foreground, context) {
        if (!foreground || session == null || !session.running || session.durationMillis == 0L) {
            return@LaunchedEffect
        }
        val duration = session.durationMillis
        val elapsedOnEntry = session.elapsed()
        val scheduled = timer.pendingReminders(session).groupBy { it.timeAt(duration) }.toSortedMap()
        for ((deadline, reminders) in scheduled) {
            // Missed alerts are skipped on return from outside the feature or from the background.
            if (deadline > elapsedOnEntry) {
                delay((deadline - session.elapsed()).coerceAtLeast(0L))
                if (timer.session !== session) break
                if (context.getSystemService(PowerManager::class.java)?.isInteractive == true) {
                    vibratePresentationAlert(context, PresentationReminder.Finished in reminders)
                }
            }
            reminders.forEach(timer::markHandled)
        }
    }
}

@Suppress("DEPRECATION")
internal fun presentationVibrator(context: Context): Vibrator? =
    if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(Vibrator::class.java)
    }

@Suppress("DEPRECATION")
private fun vibratePresentationAlert(context: Context, finished: Boolean) {
    val vibrator = presentationVibrator(context)?.takeIf { it.hasVibrator() } ?: return
    val effect = if (finished) {
        VibrationEffect.createWaveform(longArrayOf(0L, 55L, 90L, 100L), -1)
    } else {
        VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
    }
    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
    vibrator.vibrate(effect, attributes)
}
