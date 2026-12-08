package com.skald.data.service

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.skald.R
import com.skald.core.log.logE
import com.skald.ui.common.helpers.showToast

/**
 * The one way to start a foreground service. Android 12+ refuses starts from
 * the background (widget, media button, boot); a refusal is logged and shown
 * to the user instead of crashing or doing nothing.
 */
object ForegroundServiceStarter {

    /** @return false when the system refused the start; the user has been told. */
    fun start(context: Context, intent: Intent): Boolean =
        attempt({ context.startForegroundService(intent) }) { refusal ->
            logE("ForegroundServiceStarter", "Start of ${intent.component?.className} refused: $refusal")
            val appContext = context.applicationContext
            Handler(Looper.getMainLooper()).post {
                appContext.getString(R.string.error_foreground_start_refused).showToast(appContext)
            }
        }

    /**
     * ForegroundServiceStartNotAllowedException is an IllegalStateException;
     * SecurityException covers a missing foreground-service permission. Anything
     * else is a bug and propagates.
     */
    internal fun attempt(start: () -> Unit, onRefused: (RuntimeException) -> Unit): Boolean = try {
        start()
        true
    } catch (refusal: IllegalStateException) {
        onRefused(refusal)
        false
    } catch (refusal: SecurityException) {
        onRefused(refusal)
        false
    }
}
