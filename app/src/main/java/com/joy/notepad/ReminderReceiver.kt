package com.joy.notepad

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra("note_id") ?: return
        val title = intent.getStringExtra("title")?.ifBlank { "NotePad রিমাইন্ডার" } ?: "NotePad রিমাইন্ডার"
        val body = intent.getStringExtra("body") ?: "নোটটি দেখার সময় হয়েছে"

        val mgr = context.getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel("notepad_rem_ch", "NotePad Reminders", NotificationManager.IMPORTANCE_HIGH)
        mgr.createNotificationChannel(ch)

        val openIntent = Intent(context, NoteEditorActivity::class.java).apply {
            putExtra("note_id", noteId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, noteId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = Notification.Builder(context, "notepad_rem_ch")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("⏰ $title")
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        mgr.notify(noteId.hashCode(), notif)
    }

    companion object {
        fun schedule(ctx: Context, note: NoteItem) {
            if (note.reminderAt <= System.currentTimeMillis()) return
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val i = Intent(ctx, ReminderReceiver::class.java).apply {
                putExtra("note_id", note.id)
                putExtra("title", note.title)
                val preview = if (note.isChecklist) {
                    note.checkItems.take(3).joinToString(", ") { it.text }
                } else note.body.take(80)
                putExtra("body", preview)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, note.id.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, note.reminderAt, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, note.reminderAt, pi)
                }
            } catch (_: Exception) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, note.reminderAt, pi)
            }
        }

        fun cancel(ctx: Context, noteId: String) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(
                ctx, noteId.hashCode(), Intent(ctx, ReminderReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }
    }
}
