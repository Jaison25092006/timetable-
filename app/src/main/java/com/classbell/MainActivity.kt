package com.classbell

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.ServiceLocator
import com.classbell.notify.Notifications
import com.classbell.share.TimetableShare
import com.classbell.ui.nav.ClassBellRoot
import com.classbell.ui.theme.ClassBellTheme

class MainActivity : ComponentActivity() {

    /** A timetable code or JSON that arrived via a share / file-open intent. */
    private var pendingImport by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        Notifications.createChannel(this)
        AlarmScheduler.rescheduleInBackground(this)

        pendingImport = extractSharedTimetable(intent)

        val repository = ServiceLocator.repository(this)

        setContent {
            ClassBellTheme {
                ClassBellRoot(
                    repository = repository,
                    pendingImport = pendingImport,
                    onPendingImportConsumed = { pendingImport = null }
                )
            }
        }
    }

    /** `launchMode="singleTop"`: a second share lands here rather than in onCreate. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedTimetable(intent)?.let { pendingImport = it }
    }

    /**
     * Handles the three ways a friend's timetable can reach us:
     *  - ACTION_VIEW on a `.json` file,
     *  - ACTION_SEND of that file,
     *  - ACTION_SEND of the `CBELL1:` text code.
     */
    private fun extractSharedTimetable(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { TimetableShare.readFromUri(this, it) }

            Intent.ACTION_SEND -> {
                val streamUri = if (android.os.Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                }
                streamUri?.let { TimetableShare.readFromUri(this, it) }
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                        ?.takeIf { it.contains("CBELL1:") || it.trimStart().startsWith("{") }
            }

            else -> null
        }
    }
}
