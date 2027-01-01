package com.gavrovis.navyhod

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.gavrovis.navyhod.ui.RingingScreen
import com.gavrovis.navyhod.ui.theme.NaVykhodTheme
import java.time.LocalDateTime

/**
 * Всплывающее окно сигнала. Открывается full-screen intent'ом уведомления,
 * показывается поверх блокировки и содержит крупные кнопки.
 */
class AlarmRingingActivity : ComponentActivity() {

    private var remainingMinutes by mutableIntStateOf(-1)
    private var lateMinutes by mutableIntStateOf(0)
    private var receiverRegistered = false

    private val ringFinishedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            finishAndRemoveTask()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmLog.event(
            "ring_screen_create",
            "remaining" to intent?.getIntExtra(EXTRA_REMAINING, -1),
            "late" to intent?.getIntExtra(EXTRA_LATE_MINUTES, 0),
            "confirmStop" to intent?.getBooleanExtra(EXTRA_CONFIRM_STOP, false),
            "ringing" to AlarmService.isRinging,
            "recreated" to (savedInstanceState != null),
            "locked" to {
                getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked
            }(),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        readIntent(intent)
        if (savedInstanceState != null) {
            remainingMinutes = savedInstanceState.getInt(EXTRA_REMAINING, remainingMinutes)
            lateMinutes = savedInstanceState.getInt(EXTRA_LATE_MINUTES, lateMinutes)
        }

        setContent {
            NaVykhodTheme(darkTheme = true) {
                val settings = SettingsStore(this).load()
                val shownRemaining = if (remainingMinutes >= 0) {
                    remainingMinutes
                } else {
                    SchedulePlanner.remainingMinutesNow(LocalDateTime.now(), settings)
                }
                RingingScreen(
                    remainingMinutes = shownRemaining,
                    lateMinutes = lateMinutes,
                    wakeLabel = settings.wakeLabel,
                    leaveLabel = settings.leaveLabel,
                    onSilence = {
                        AlarmLog.event("ring_screen_silence")
                        AlarmService.silence(this)
                        finishAndRemoveTask()
                    },
                    onStop = {
                        AlarmLog.event("ring_screen_stop")
                        AlarmService.stopAlarm(this)
                        finishAndRemoveTask()
                    },
                    onRemindDeparture = {
                        AlarmLog.event("ring_screen_remind")
                        AlarmService.remindDeparture(this)
                        finishAndRemoveTask()
                    },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(EXTRA_REMAINING, remainingMinutes)
        outState.putInt(EXTRA_LATE_MINUTES, lateMinutes)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AlarmLog.event("ring_screen_start", "ringing" to AlarmService.isRinging)
        if (!AlarmService.isRinging) {
            AlarmLog.event("ring_screen_close_stale")
            finishAndRemoveTask()
            return
        }
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                ringFinishedReceiver,
                IntentFilter(AlarmService.ACTION_RING_FINISHED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(ringFinishedReceiver) }
            receiverRegistered = false
        }
    }

    private fun readIntent(intent: Intent?) {
        if (intent == null) return
        remainingMinutes = intent.getIntExtra(EXTRA_REMAINING, -1)
        lateMinutes = intent.getIntExtra(EXTRA_LATE_MINUTES, 0)
        // Кнопка «Остановить» в шторке ведёт сразу к остановке, без вопроса.
        if (intent.getBooleanExtra(EXTRA_CONFIRM_STOP, false)) {
            AlarmLog.event("ring_screen_stop_from_notification")
            AlarmService.stopAlarm(this)
            finishAndRemoveTask()
        }
    }

    companion object {
        const val EXTRA_REMAINING = "extra_remaining"
        const val EXTRA_LATE_MINUTES = "extra_late_minutes"
        const val EXTRA_CONFIRM_STOP = "extra_confirm_stop"
    }
}
