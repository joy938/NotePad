package com.joy.notepad

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.text.util.Linkify
import android.view.inputmethod.EditorInfo
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class NoteEditorActivity : Activity() {

    private companion object {
        const val REQ_IMG = 301
        const val REQ_MIC = 302
        const val REQ_EXPORT_TXT = 303
    }

    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#05070B"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#111827"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#1F2937"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSub() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cAmber() = "#F59E0B"

    private lateinit var note: NoteItem
    private lateinit var rootFrame: FrameLayout
    private lateinit var etTitle: EditText
    private lateinit var tvMeta: TextView
    private lateinit var tvCatDrop: TextView
    private lateinit var etBody: EditText
    private lateinit var checklistWrap: LinearLayout
    private lateinit var tvSumBar: TextView
    private lateinit var mediaWrap: LinearLayout
    private lateinit var searchBarWrap: LinearLayout
    private lateinit var etInSearch: EditText

    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var ignoreUndoPush = false

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar)
        super.onCreate(savedInstanceState)

        val existingId = intent.getStringExtra("note_id")
        note = (if (existingId != null) NoteStore.getById(this, existingId) else null) ?: NoteItem(
            category = intent.getStringExtra("default_cat") ?: "Uncategorized",
            isChecklist = intent.getBooleanExtra("default_checklist", false)
        )
        if (note.isChecklist && note.checkItems.isEmpty()) {
            note.checkItems.add(CheckItem(text = ""))
        }

        buildUi()
        loadNoteIntoUi()
    }

    override fun onPause() {
        super.onPause()
        saveNoteNow()
        stopAudioPlayer()
    }

    private fun saveNoteNow() {
        note.title = etTitle.text.toString().trim()
        note.body = etBody.text.toString()
        val hasContent = note.title.isNotEmpty() || note.body.isNotBlank() ||
            note.checkItems.any { it.text.isNotBlank() } ||
            note.imagePaths.isNotEmpty() || note.audioPaths.isNotEmpty()
        if (hasContent) {
            NoteStore.upsert(this, note)
        }
    }

    private fun loadNoteIntoUi() {
        ignoreUndoPush = true
        etTitle.setText(note.title)
        etBody.setText(note.body)
        ignoreUndoPush = false
        tvCatDrop.text = "${note.category} ▾"
        refreshModeVisibility()
        renderChecklist()
        renderMedia()
        updateMetaAndSum()
    }

    private fun refreshModeVisibility() {
        etBody.visibility = if (note.isChecklist) View.GONE else View.VISIBLE
        checklistWrap.visibility = if (note.isChecklist) View.VISIBLE else View.GONE
    }

    private fun updateMetaAndSum() {
        val dt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(note.updatedAt))
        val charCount = if (note.isChecklist) {
            note.checkItems.sumOf { it.text.length }
        } else {
            etBody.text.length
        }
        tvMeta.text = "$dt   $charCount অক্ষর"

        if (!note.showAutoSum) {
            tvSumBar.visibility = View.GONE
            return
        }
        var total = 0.0
        var checkedTotal = 0.0
        val numRe = Regex("""[-+]?\d+(?:\.\d+)?""")
        if (note.isChecklist) {
            for (c in note.checkItems) {
                val m = numRe.findAll(c.text).lastOrNull()?.value?.toDoubleOrNull() ?: 0.0
                total += m
                if (c.checked) checkedTotal += m
            }
            val rem = total - checkedTotal
            tvSumBar.text = String.format(Locale.US, "∑ মোট: %.0f   |   টিক: %.0f   |   বাকি: %.0f", total, checkedTotal, rem)
        } else {
            for (line in etBody.text.toString().lines()) {
                val m = numRe.findAll(line).lastOrNull()?.value?.toDoubleOrNull() ?: 0.0
                total += m
            }
            tvSumBar.text = String.format(Locale.US, "∑ মোট হিসাব: %.2f", total).removeSuffix(".00")
        }
        tvSumBar.visibility = View.VISIBLE
    }

    private fun renderChecklist(focusItem: CheckItem? = null) {
        checklistWrap.removeAllViews()
        // Auto-sort unchecked first, checked at bottom (matching screenshot behavior)
        val sorted = note.checkItems.sortedBy { it.checked }.toMutableList()
        note.checkItems.clear()
        note.checkItems.addAll(sorted)

        for (item in note.checkItems) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }

            val cb = TextView(this).apply {
                text = if (item.checked) "✓" else ""
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0F172A"))
                typeface = Typeface.DEFAULT_BOLD
                background = if (item.checked) {
                    roundBg("#F59E0B", 14)
                } else {
                    roundBg("#00000000", 14, "#64748B")
                }
                setOnClickListener {
                    item.checked = !item.checked
                    renderChecklist()
                    updateMetaAndSum()
                }
            }
            row.addView(cb, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) })

            val et = EditText(this).apply {
                setText(item.text)
                hint = "আইটেম লিখুন..."
                textSize = 15.5f
                background = null
                setPadding(0, dp(4), dp(6), dp(4))
                setTextColor(Color.parseColor(if (item.checked) "#64748B" else cText()))
                setHintTextColor(Color.parseColor("#475569"))
                if (item.checked) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_NEXT
                autoLinkMask = Linkify.WEB_URLS or Linkify.PHONE_NUMBERS
                linksClickable = true
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_NEXT || actionId == EditorInfo.IME_ACTION_DONE) {
                        val idx = note.checkItems.indexOf(item)
                        val newItem = CheckItem(text = "")
                        if (idx >= 0) note.checkItems.add(idx + 1, newItem) else note.checkItems.add(newItem)
                        renderChecklist(focusItem = newItem)
                        updateMetaAndSum()
                        true
                    } else false
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                        item.text = s?.toString() ?: ""
                        updateMetaAndSum()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
            if (focusItem === item) {
                et.requestFocus()
                et.post { et.setSelection(et.text.length) }
            }

            val btnDel = TextView(this).apply {
                text = "✕"
                textSize = 13f
                setTextColor(Color.parseColor("#64748B"))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener {
                    note.checkItems.remove(item)
                    if (note.checkItems.isEmpty()) note.checkItems.add(CheckItem(text = ""))
                    renderChecklist()
                    updateMetaAndSum()
                }
            }
            row.addView(btnDel)
            checklistWrap.addView(row)
        }

        val btnAddItem = TextView(this).apply {
            text = "+ নতুন আইটেম যোগ করুন"
            textSize = 14f
            setTextColor(Color.parseColor("#FBBF24"))
            setPadding(dp(36), dp(10), dp(8), dp(10))
            setOnClickListener {
                val newItem = CheckItem(text = "")
                note.checkItems.add(newItem)
                renderChecklist(focusItem = newItem)
            }
        }
        checklistWrap.addView(btnAddItem)
    }

    private fun renderMedia() {
        mediaWrap.removeAllViews()
        for (path in note.imagePaths.toList()) {
            val f = File(path)
            if (!f.exists()) continue
            val card = FrameLayout(this).apply {
                setPadding(0, dp(6), 0, dp(6))
            }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                maxHeight = dp(240)
                setImageBitmap(BitmapFactory.decodeFile(path))
            }
            val del = TextView(this).apply {
                text = "✕"
                textSize = 12f
                setTextColor(Color.WHITE)
                background = roundBg("#B3000000", 12)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    note.imagePaths.remove(path)
                    f.delete()
                    renderMedia()
                }
            }
            card.addView(iv, FrameLayout.LayoutParams(-1, -2))
            card.addView(del, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(8); rightMargin = dp(8) })
            mediaWrap.addView(card)
        }

        for (path in note.audioPaths.toList()) {
            val f = File(path)
            if (!f.exists()) continue
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(cCard(), 14, cStroke())
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            val btnPlay = Button(this).apply {
                text = "▶ ভয়েস নোট শুনুন"
                textSize = 12.5f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = roundBg("#0284C7", 10)
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener { toggleAudioPlay(path, this) }
            }
            val btnDel = TextView(this).apply {
                text = "🗑"
                textSize = 16f
                setPadding(dp(12), dp(4), dp(4), dp(4))
                setOnClickListener {
                    stopAudioPlayer()
                    note.audioPaths.remove(path)
                    f.delete()
                    renderMedia()
                }
            }
            row.addView(btnPlay, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(btnDel)
            mediaWrap.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
    }

    private fun toggleAudioPlay(path: String, btn: Button) {
        if (mediaPlayer != null) {
            stopAudioPlayer()
            btn.text = "▶ ভয়েস নোট শুনুন"
            return
        }
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    stopAudioPlayer()
                    btn.text = "▶ ভয়েস নোট শুনুন"
                }
                start()
            }
            btn.text = "⏸ থামান"
        } catch (_: Exception) {
            Toast.makeText(this, "অডিও চালানো যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopAudioPlayer() {
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun toggleChecklistMode() {
        if (!note.isChecklist) {
            val lines = etBody.text.toString().lines().filter { it.isNotBlank() }
            note.checkItems.clear()
            if (lines.isEmpty()) {
                note.checkItems.add(CheckItem(text = ""))
            } else {
                for (l in lines) note.checkItems.add(CheckItem(text = l))
            }
            note.isChecklist = true
        } else {
            etBody.setText(note.checkItems.joinToString("\n") { it.text })
            note.isChecklist = false
        }
        refreshModeVisibility()
        renderChecklist()
        updateMetaAndSum()
    }

    private fun openDrawingPad() {
        val pad = DrawCanvasView(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val colors = listOf("#FBBF24", "#38BDF8", "#34D399", "#F87171", "#FFFFFF")
        for (hex in colors) {
            val cBtn = Button(this).apply {
                background = roundBg(hex, 14)
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setOnClickListener { pad.setPenColor(Color.parseColor(hex)) }
            }
            colorRow.addView(cBtn, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(8) })
        }
        val btnClear = Button(this).apply {
            text = "মুছুন"
            textSize = 11.5f
            isAllCaps = false
            setOnClickListener { pad.clearCanvas() }
        }
        colorRow.addView(btnClear)
        wrap.addView(colorRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        wrap.addView(pad, LinearLayout.LayoutParams(-1, dp(280)))

        AlertDialog.Builder(this)
            .setTitle("🖌️ হাতে আঁকুন")
            .setView(wrap)
            .setPositiveButton("নোটে যুক্ত করুন") { _, _ ->
                val bmp = pad.exportBitmap()
                val dir = File(filesDir, "media").apply { mkdirs() }
                val out = File(dir, "draw_${System.currentTimeMillis()}.png")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                note.imagePaths.add(out.absolutePath)
                renderMedia()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun toggleVoiceRecorder() {
        if (recorder != null) {
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            recorder = null
            recordingFile?.let { f ->
                if (f.exists() && f.length() > 512L) {
                    note.audioPaths.add(f.absolutePath)
                    renderMedia()
                    Toast.makeText(this, "ভয়েস নোট যুক্ত হয়েছে", Toast.LENGTH_SHORT).show()
                }
            }
            recordingFile = null
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        try {
            val dir = File(filesDir, "audio").apply { mkdirs() }
            val out = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(22050)
            mr.setOutputFile(out.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            recordingFile = out
            Toast.makeText(this, "🎙️ রেকর্ড হচ্ছে... থামাতে আবার 🎙️ চাপুন", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "রেকর্ডিং শুরু করা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EXPORT_TXT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val content = buildPlainTextContent()
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, ".txt ফাইল সেভ হয়েছে", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, ".txt ফাইল সেভ করতে সমস্যা হয়েছে", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (requestCode == REQ_IMG && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val dir = File(filesDir, "media").apply { mkdirs() }
                val out = File(dir, "img_${System.currentTimeMillis()}.jpg")
                contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(out).use { fos -> inp.copyTo(fos) }
                }
                note.imagePaths.add(out.absolutePath)
                renderMedia()
            } catch (_: Exception) {
                Toast.makeText(this, "ছবি যুক্ত করা যায়নি", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareAsText() {
        val bodyStr = if (note.isChecklist) {
            note.checkItems.joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
        } else etBody.text.toString()
        val full = listOf(etTitle.text.toString().trim(), bodyStr).filter { it.isNotEmpty() }.joinToString("\n\n")
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, full)
        }
        startActivity(Intent.createChooser(i, "নোট শেয়ার করুন"))
    }

    private fun exportToPdf() {
        try {
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val c = page.canvas
            val pTitle = Paint().apply { color = Color.BLACK; textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
            val pBody = Paint().apply { color = Color.DKGRAY; textSize = 13f }
            var y = 60f
            c.drawText(etTitle.text.toString().ifBlank { "NotePad" }, 45f, y, pTitle)
            y += 30f
            val lines = if (note.isChecklist) {
                note.checkItems.map { (if (it.checked) "[✓] " else "[ ] ") + it.text }
            } else etBody.text.toString().lines()
            for (line in lines) {
                if (y > 790f) break
                c.drawText(line, 45f, y, pBody)
                y += 20f
            }
            doc.finishPage(page)

            val fileName = "${etTitle.text.toString().ifBlank { "Note" }.take(30)}_${System.currentTimeMillis() % 10000}.pdf"
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                Toast.makeText(this, "Downloads ফোল্ডারে PDF সেভ হয়েছে: $fileName", Toast.LENGTH_LONG).show()
            }
            doc.close()
        } catch (_: Exception) {
            Toast.makeText(this, "PDF তৈরি করা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickReminder() {
        val cal = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, h, min ->
                cal.set(y, m, d, h, min, 0)
                note.reminderAt = cal.timeInMillis
                saveNoteNow()
                ReminderReceiver.schedule(this, note)
                Toast.makeText(this, "রিমাইন্ডার সেট হয়েছে!", Toast.LENGTH_SHORT).show()
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun buildUi() {
        rootFrame = FrameLayout(this)
        applyNoteColor()
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), 0)
        }

        // Top Bar (Back, Undo, Redo, Share, Search, More)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(roundIcon("←") { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(roundIcon("↩") {
            if (!note.isChecklist && undoStack.isNotEmpty()) {
                redoStack.addLast(etBody.text.toString())
                ignoreUndoPush = true
                etBody.setText(undoStack.removeLast())
                etBody.setSelection(etBody.text.length)
                ignoreUndoPush = false
            }
        }, lpLeft(6))
        top.addView(roundIcon("↪") {
            if (!note.isChecklist && redoStack.isNotEmpty()) {
                undoStack.addLast(etBody.text.toString())
                ignoreUndoPush = true
                etBody.setText(redoStack.removeLast())
                etBody.setSelection(etBody.text.length)
                ignoreUndoPush = false
            }
        }, lpLeft(6))
        top.addView(roundIcon("📤") { shareAsText() }, lpLeft(6))
        top.addView(roundIcon("🔍") {
            searchBarWrap.visibility = if (searchBarWrap.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }, lpLeft(6))
        top.addView(roundIcon("⋮") { showMoreMenu() }, lpLeft(6))
        main.addView(top)

        // In-note Search Bar
        searchBarWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(4))
        }
        etInSearch = EditText(this).apply {
            hint = "নোটের ভেতর খুঁজুন..."
            textSize = 13f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#64748B"))
            background = roundBg(cCard(), 12, cStroke())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    val q = s?.toString()?.trim().orEmpty()
                    if (q.isNotEmpty() && !note.isChecklist) {
                        val idx = etBody.text.toString().indexOf(q, ignoreCase = true)
                        if (idx >= 0) {
                            etBody.requestFocus()
                            etBody.setSelection(idx, idx + q.length)
                        }
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        searchBarWrap.addView(etInSearch, LinearLayout.LayoutParams(-1, -2))
        main.addView(searchBarWrap)

        // Scrollable Note Content
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val bodyCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(100))
        }

        etTitle = EditText(this).apply {
            hint = "শিরোনাম (Title)"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#64748B"))
            background = null
            setPadding(0, dp(4), 0, dp(4))
        }
        bodyCol.addView(etTitle)

        // Meta row: date + count + category dropdown
        val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tvMeta = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor(cSub()))
        }
        tvCatDrop = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#FBBF24"))
            setPadding(dp(12), dp(4), dp(8), dp(4))
            setOnClickListener {
                val cats = NoteStore.getCategories(this@NoteEditorActivity).toTypedArray()
                AlertDialog.Builder(this@NoteEditorActivity)
                    .setTitle("ফোল্ডার বাছুন")
                    .setItems(cats) { _, w ->
                        note.category = cats[w]
                        tvCatDrop.text = "${note.category} ▾"
                    }.show()
            }
        }
        metaRow.addView(tvMeta)
        metaRow.addView(tvCatDrop)
        bodyCol.addView(metaRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // Auto-Sum Pill
        tvSumBar = TextView(this).apply {
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#34D399"))
            background = roundBg("#064E3B", 12, "#10B981")
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        bodyCol.addView(tvSumBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        etBody = EditText(this).apply {
            hint = "এখানে লেখা শুরু করুন..."
            autoLinkMask = Linkify.WEB_URLS or Linkify.PHONE_NUMBERS
            linksClickable = true
            textSize = 16f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#475569"))
            background = null
            gravity = Gravity.TOP or Gravity.START
            minLines = 10
            setPadding(0, dp(4), 0, dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    if (!ignoreUndoPush && s != null) {
                        if (undoStack.size >= 25) undoStack.removeFirst()
                        undoStack.addLast(s.toString())
                    }
                }
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { updateMetaAndSum() }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        bodyCol.addView(etBody)

        checklistWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bodyCol.addView(checklistWrap)

        mediaWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bodyCol.addView(mediaWrap)

        scroll.addView(bodyCol)
        main.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        rootFrame.addView(main, FrameLayout.LayoutParams(-1, -1))

        // Floating Classy Black-Translucent Bottom Toolbar (matching screenshot)
        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), dp(16))
        }
        val btnDraw = Button(this).apply {
            text = "🖌️"
            textSize = 18f
            background = roundBg("#CC0B0F17", 26, "#33FFFFFF")
            elevation = dp(10).toFloat()
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setOnClickListener { openDrawingPad() }
        }
        bottomWrap.addView(btnDraw, LinearLayout.LayoutParams(dp(50), dp(50)))
        bottomWrap.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val pillTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg("#CC0B0F17", 26, "#33FFFFFF")
            elevation = dp(10).toFloat()
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        pillTools.addView(pillBtn("☑") { toggleChecklistMode() })
        pillTools.addView(pillBtn("🖼️") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(i, REQ_IMG)
        })
        pillTools.addView(pillBtn("∑") {
            note.showAutoSum = !note.showAutoSum
            updateMetaAndSum()
            Toast.makeText(this, if (note.showAutoSum) "অটো-হিসাব চালু হয়েছে" else "অটো-হিসাব বন্ধ হয়েছে", Toast.LENGTH_SHORT).show()
        })
        pillTools.addView(pillBtn("⏰") { pickReminder() })
        pillTools.addView(pillBtn("🎙️") { toggleVoiceRecorder() })

        bottomWrap.addView(pillTools)
        rootFrame.addView(bottomWrap, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(rootFrame)
    }

    private fun applyNoteColor() {
        val bgHex = NoteStore.displayColor(note.colorHex, isLightTheme, cPage())
        rootFrame.setBackgroundColor(Color.parseColor(bgHex))
    }

    private fun buildPlainTextContent(): String {
        val t = etTitle.text.toString().trim()
        val b = etBody.text.toString()
        return if (t.isNotEmpty()) "$t\n\n$b" else b
    }

    private fun exportToTxt() {
        val rawTitle = etTitle.text.toString().trim().ifEmpty { "note" }
        val safeName = rawTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "$safeName.txt")
        }
        try {
            startActivityForResult(intent, REQ_EXPORT_TXT)
        } catch (_: Exception) {
            Toast.makeText(this, "ফাইল সেভার খোলা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareAsTxt() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, etTitle.text.toString().trim())
            putExtra(Intent.EXTRA_TEXT, buildPlainTextContent())
        }
        startActivity(Intent.createChooser(send, "নোট শেয়ার করুন"))
    }

    private fun showLinksAndPhonesDialog() {
        val fullText = if (note.isChecklist) {
            note.checkItems.joinToString("\n") { it.text }
        } else {
            etBody.text.toString()
        }
        val urlRegex = Regex("https?://[^\\s)]+")
        val phoneRegex = Regex("(\\+?880|01)[0-9\\-\\s]{7,13}")
        val found = LinkedHashSet<String>()
        urlRegex.findAll(fullText).forEach { found.add(it.value.trimEnd('.', ',', ';')) }
        phoneRegex.findAll(fullText).forEach {
            val cleaned = it.value.trim()
            if (cleaned.count { ch -> ch.isDigit() } >= 8) found.add(cleaned)
        }
        if (found.isEmpty()) {
            Toast.makeText(this, "এই নোটে কোনো লিংক বা ফোন নম্বর পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
            return
        }
        val items = found.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("🔗 লিংক ও ফোন নম্বর")
            .setItems(items) { _, which ->
                val target = items[which]
                try {
                    if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                    } else {
                        val digits = target.filter { it.isDigit() || it == '+' }
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")))
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "খোলা যায়নি", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বন্ধ", null)
            .show()
    }

    private fun showFindReplaceDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(6))
        }
        val etFind = EditText(this).apply {
            hint = "কী খুঁজবেন? (Find)"
            isSingleLine = true
            textSize = 14f
        }
        val etReplace = EditText(this).apply {
            hint = "কী দিয়ে বদলাবেন? (Replace)"
            isSingleLine = true
            textSize = 14f
        }
        wrap.addView(etFind, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        wrap.addView(etReplace, LinearLayout.LayoutParams(-1, -2))

        AlertDialog.Builder(this)
            .setTitle("🔍 খুঁজুন ও বদলান (Find & Replace)")
            .setView(wrap)
            .setPositiveButton("সব বদলান") { _, _ ->
                val needle = etFind.text.toString()
                val repl = etReplace.text.toString()
                if (needle.isEmpty()) {
                    Toast.makeText(this, "খোঁজার শব্দ লিখুন", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val body = etBody.text.toString()
                var count = 0
                var idx = body.indexOf(needle, 0, ignoreCase = true)
                while (idx >= 0) {
                    count++
                    idx = body.indexOf(needle, idx + needle.length, ignoreCase = true)
                }
                if (count > 0) {
                    val updated = body.replace(needle, repl, ignoreCase = true)
                    etBody.setText(updated)
                    etBody.setSelection(updated.length)
                    Toast.makeText(this, "$count জায়গায় বদলানো হয়েছে", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, ""$needle" পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("পরেরটি খুঁজুন") { _, _ ->
                val needle = etFind.text.toString()
                if (needle.isEmpty()) {
                    Toast.makeText(this, "খোঁজার শব্দ লিখুন", Toast.LENGTH_SHORT).show()
                    return@setNeutralButton
                }
                val body = etBody.text.toString()
                val startPos = etBody.selectionEnd.coerceAtLeast(0)
                var found = body.indexOf(needle, startPos, ignoreCase = true)
                if (found < 0) found = body.indexOf(needle, 0, ignoreCase = true)
                if (found >= 0) {
                    etBody.requestFocus()
                    etBody.setSelection(found, found + needle.length)
                } else {
                    Toast.makeText(this, ""$needle" পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showMoreMenu() {
        val opts = arrayOf(
            if (note.pinned) "📌 আনপিন করুন" else "📌 পিন করুন",
            if (note.locked) "🔓 আনলক করুন" else "🔒 নোট লক করুন",
            "🎨 নোটের রঙ বদলান",
            "🔍 খুঁজুন ও বদলান (Find & Replace)",
            "🔗 লিংক / ফোন নম্বর খুলুন",
            "📝 .txt ফাইল হিসেবে সেভ করুন",
            "📤 টেক্সট হিসেবে শেয়ার করুন",
            "📄 PDF হিসেবে সেভ করুন",
            "🗑 ট্র্যাশে পাঠান"
        )
        AlertDialog.Builder(this)
            .setItems(opts) { _, w ->
                when (w) {
                    0 -> {
                        note.pinned = !note.pinned
                        NoteStore.upsert(this, note)
                        Toast.makeText(this, if (note.pinned) "পিন হয়েছে" else "আনপিন হয়েছে", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        if (!NoteStore.hasPin(this)) {
                            SecurityHelper.askSetPin(this) {
                                note.locked = true
                                NoteStore.upsert(this, note)
                            }
                        } else {
                            note.locked = !note.locked
                            NoteStore.upsert(this, note)
                        }
                    }
                    2 -> {
                        val names = NoteStore.NOTE_COLORS.map { it.second }.toTypedArray()
                        AlertDialog.Builder(this).setTitle("রঙ বেছে নিন").setItems(names) { _, c ->
                            note.colorHex = NoteStore.NOTE_COLORS[c].first
                            NoteStore.upsert(this, note)
                            applyNoteColor()
                            Toast.makeText(this, "রঙ পরিবর্তন হয়েছে", Toast.LENGTH_SHORT).show()
                        }.show()
                    }
                    3 -> showFindReplaceDialog()
                    4 -> showLinksAndPhonesDialog()
                    5 -> exportToTxt()
                    6 -> shareAsTxt()
                    7 -> exportToPdf()
                    8 -> {
                        note.trashedAt = System.currentTimeMillis()
                        note.pinned = false
                        NoteStore.upsert(this, note)
                        finish()
                    }
                }
            }.show()
    }

    private fun roundIcon(lbl: String, onClick: () -> Unit): Button = Button(this).apply {
        text = lbl
        textSize = 15f
        setTextColor(Color.parseColor(cText()))
        background = roundBg(cCard(), 20, cStroke())
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { onClick() }
    }

    private fun pillBtn(lbl: String, onClick: () -> Unit): Button = Button(this).apply {
        text = lbl
        textSize = 17f
        setTextColor(Color.WHITE)
        background = null
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(11), dp(8), dp(11), dp(8))
        setOnClickListener { onClick() }
    }

    private fun lpLeft(v: Int) = LinearLayout.LayoutParams(dp(38), dp(38)).apply { leftMargin = dp(v) }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private class DrawCanvasView(ctx: Context) : View(ctx) {
        private val strokes = ArrayList<Pair<Path, Paint>>()
        private var currentPath = Path()
        private var currentColor = Color.parseColor("#FBBF24")

        init {
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        fun setPenColor(c: Int) { currentColor = c }
        fun clearCanvas() { strokes.clear(); invalidate() }

        private fun makePaint(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c
            style = Paint.Style.STROKE
            strokeWidth = 8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    currentPath = Path().apply { moveTo(event.x, event.y) }
                    strokes.add(currentPath to makePaint(currentColor))
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    currentPath.lineTo(event.x, event.y)
                    invalidate()
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for ((p, pt) in strokes) canvas.drawPath(p, pt)
        }

        fun exportBitmap(): Bitmap {
            val bmp = Bitmap.createBitmap(width.coerceAtLeast(300), height.coerceAtLeast(300), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            draw(c)
            return bmp
        }
    }
}
