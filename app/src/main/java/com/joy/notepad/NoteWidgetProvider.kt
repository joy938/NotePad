package com.joy.notepad

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class NoteWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context)
    }

    companion object {
        fun updateAll(context: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, NoteWidgetProvider::class.java))
                if (ids == null || ids.isEmpty()) return

                val active = NoteStore.getAll(context)
                    .filter { it.trashedAt == 0L && !it.locked }
                    .sortedWith(compareByDescending<NoteItem> { it.pinned }.thenByDescending { it.updatedAt })
                val note = active.firstOrNull()

                val rv = RemoteViews(context.packageName, R.layout.widget_note)
                if (note != null) {
                    rv.setTextViewText(R.id.tvWidgetNoteTitle, (if (note.pinned) "📌 " else "📝 ") + note.title.ifBlank { "শিরোনামহীন নোট" })
                    val body = if (note.isChecklist) {
                        note.checkItems.take(5).joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
                    } else note.body
                    rv.setTextViewText(R.id.tvWidgetNoteBody, body.ifBlank { "..." })
                    val open = Intent(context, NoteEditorActivity::class.java).apply {
                        putExtra("note_id", note.id)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val pi = PendingIntent.getActivity(context, 41, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    rv.setOnClickPendingIntent(R.id.noteWidgetRoot, pi)
                } else {
                    rv.setTextViewText(R.id.tvWidgetNoteTitle, "📝 NotePad")
                    rv.setTextViewText(R.id.tvWidgetNoteBody, "নতুন নোট লিখতে ট্যাপ করুন")
                    val open = Intent(context, MainActivity::class.java)
                    val pi = PendingIntent.getActivity(context, 42, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    rv.setOnClickPendingIntent(R.id.noteWidgetRoot, pi)
                }

                for (id in ids) mgr.updateAppWidget(id, rv)
            } catch (_: Exception) {}
        }
    }
}
