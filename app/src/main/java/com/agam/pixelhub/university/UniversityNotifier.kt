package com.agam.pixelhub.university

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.agam.pixelhub.R

/** The one note a scheduled refresh can post: the user has to log in to Amizone again. */
object UniversityNotifier {
    const val CHANNEL = "university"
    private const val ID = 32_000

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "University", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When Amizone needs you to log in again"
            },
        )
    }

    /** False when notifications are off, so nothing was shown. */
    @SuppressLint("MissingPermission") // checked below
    internal fun showNeedsUser(context: Context): Boolean {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        val open = PendingIntent.getActivity(
            context, ID,
            Intent(context, AmizoneLoginActivity::class.java)
                .setAction("com.agam.pixelhub.open.AMIZONE_LOGIN")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pixelhub)
            .setContentTitle("Log in to Amizone again")
            .setContentText("Your login is filled in. Just tap Login.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID, notification)
        return true
    }

    internal fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
