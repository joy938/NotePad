package com.joy.notepad

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#070B12"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#111827"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#1F2937"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSub() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cChip() = if (isLightTheme) "#E2E8F0" else "#1E293B"
    private fun cAmber() = if (isLightTheme) "#D97706" else "#FBBF24"

    private fun toggleTheme() {
        getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).edit().putBoolean("is_light", !isLightTheme).apply()
        recreate()
    }

    private lateinit var etSearch: EditText
    private lateinit var catRow: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var navButtons: List<Button>

    private var activeNav = 0 // 0=All, 1=Checklist, 2=Locked, 3=Trash
    private var activeCat = "সব"
    private var searchQuery = ""
    private var appUnlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar)
        super.onCreate(savedInstanceState)

        buildUi()
        if (NoteStore.isAppLockEnabled(this) && !appUnlocked) {
            SecurityHelper.authenticate(this, "NotePad আনলক করুন") {
                appUnlocked = true
                renderNotes()
            }
        } else {
            appUnlocked = true
        }
    }

    override fun onResume() {
        super.onResume()
        renderCategories()
        renderNotes()
    }

    private fun openNote(note: NoteItem) {
        if (note.locked) {
            SecurityHelper.authenticate(this, "লক করা নোট খুলুন") {
                val i = Intent(this, NoteEditorActivity::class.java).putExtra("note_id", note.id)
                startActivity(i)
            }
        } else {
            val i = Intent(this, NoteEditorActivity::class.java).putExtra("note_id", note.id)
            startActivity(i)
        }
    }

    private fun renderCategories() {
        catRow.removeAllViews()
        val cats = listOf("সব") + NoteStore.getCategories(this)
        for (c in cats) {
            val act = c == activeCat
            val b = Button(this).apply {
                text = c
                textSize = 11.5f
                isAllCaps = false
                setTextColor(Color.parseColor(if (act) "#0F172A" else cSub()))
                background = roundBg(if (act) "#FBBF24" else cCard(), 16, if (act) "#F59E0B" else cStroke())
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    activeCat = c
                    renderCategories()
                    renderNotes()
                }
            }
            catRow.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        }
        val btnAddCat = Button(this).apply {
            text = "+ ফোল্ডার"
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.parseColor(cText()))
            background = roundBg(cChip(), 16, cStroke())
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                val et = EditText(this@MainActivity).apply { hint = "ফোল্ডারের নাম" }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("নতুন ফোল্ডার")
                    .setView(et)
                    .setPositiveButton("যোগ করুন") { _, _ ->
                        val name = et.text.toString().trim()
                        if (NoteStore.addCategory(this@MainActivity, name)) {
                            activeCat = name
                            renderCategories()
                            renderNotes()
                        }
                    }
                    .setNegativeButton("বাতিল", null)
                    .show()
            }
        }
        catRow.addView(btnAddCat)
    }

    private fun renderNotes() {
        listContainer.removeAllViews()
        if (NoteStore.isAppLockEnabled(this) && !appUnlocked) {
            val lockBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(60), dp(20), dp(40))
            }
            lockBox.addView(makeText("🔒 NotePad লক করা আছে", 18f, cText(), bold = true))
            val btnUnlock = Button(this).apply {
                text = "আনলক করুন"
                isAllCaps = false
                setTextColor(Color.parseColor("#0F172A"))
                background = roundBg("#FBBF24", 16)
                setPadding(dp(20), dp(10), dp(20), dp(10))
                setOnClickListener {
                    SecurityHelper.authenticate(this@MainActivity, "NotePad আনলক করুন") {
                        appUnlocked = true
                        renderNotes()
                    }
                }
            }
            lockBox.addView(btnUnlock, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
            listContainer.addView(lockBox)
            return
        }

        val all = NoteStore.getAll(this)
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        val filtered = all.filter { n ->
            val navOk = when (activeNav) {
                1 -> n.trashedAt == 0L && n.isChecklist
                2 -> n.trashedAt == 0L && n.locked
                3 -> n.trashedAt > 0L
                else -> n.trashedAt == 0L
            }
            val catOk = activeNav == 3 || activeCat == "সব" || n.category == activeCat
            val qOk = q.isEmpty() || n.title.lowercase().contains(q) ||
                n.body.lowercase().contains(q) ||
                n.checkItems.any { it.text.lowercase().contains(q) }
            navOk && catOk && qOk
        }.sortedWith(compareByDescending<NoteItem> { it.pinned }.thenByDescending { it.updatedAt })

        if (activeNav == 3 && filtered.isNotEmpty()) {
            val btnEmptyTrash = Button(this).apply {
                text = "🗑 ট্র্যাশ খালি করুন (${filtered.size})"
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.parseColor("#FCA5A5"))
                background = roundBg("#450A0A", 12)
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("সব মুছবেন?")
                        .setMessage("ট্র্যাশের সব নোট স্থায়ীভাবে মুছে যাবে।")
                        .setPositiveButton("মুছুন") { _, _ ->
                            NoteStore.emptyTrash(this@MainActivity)
                            renderNotes()
                        }
                        .setNegativeButton("না", null)
                        .show()
                }
            }
            listContainer.addView(btnEmptyTrash, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }

        if (filtered.isEmpty()) {
            val empty = makeText(
                if (activeNav == 3) "ট্র্যাশ খালি" else "কোনো নোট নেই — নিচের '+' বাটনে নতুন নোট লিখুন",
                14f, cSub()
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(60), dp(16), dp(20))
            }
            listContainer.addView(empty)
            return
        }

        for (note in filtered) {
            listContainer.addView(buildNoteCard(note), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        // Bottom space so floating pill nav doesn't cover the last card
        listContainer.addView(View(this), LinearLayout.LayoutParams(-1, dp(88)))
    }

    private fun buildNoteCard(note: NoteItem): LinearLayout {
        val bgHex = if (note.colorHex.isNotEmpty() && !isLightTheme) note.colorHex else cCard()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(bgHex, 18, if (note.pinned) "#FBBF24" else cStroke())
            setPadding(dp(14), dp(13), dp(14), dp(13))
            setOnClickListener {
                if (note.trashedAt > 0L) showTrashMenu(note) else openNote(note)
            }
            setOnLongClickListener {
                if (note.trashedAt > 0L) showTrashMenu(note) else showNoteActions(note)
                true
            }
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val badges = buildString {
            if (note.pinned) append("📌 ")
            if (note.locked) append("🔒 ")
            if (note.reminderAt > System.currentTimeMillis()) append("⏰ ")
            if (note.imagePaths.isNotEmpty()) append("🖼️ ")
            if (note.audioPaths.isNotEmpty()) append("🎙️ ")
        }
        val titleTxt = badges + note.title.ifBlank { "শিরোনামহীন" }
        top.addView(makeText(titleTxt, 15.5f, cText(), bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(makeText(note.category, 10.5f, cAmber()).apply {
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundBg(cChip(), 8)
        })
        card.addView(top)

        if (!note.locked) {
            val preview = if (note.isChecklist) {
                note.checkItems.take(4).joinToString("\n") { (if (it.checked) "☑ " else "○ ") + it.text }
            } else {
                note.body.trim()
            }
            if (preview.isNotEmpty()) {
                card.addView(makeText(preview, 13f, cSub()).apply {
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                })
            }
        } else {
            card.addView(makeText("গোপন নোট — আনলক করে দেখুন", 12.5f, cSub()).apply { setPadding(0, dp(6), 0, 0) })
        }

        val dt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(note.updatedAt))
        card.addView(makeText(dt, 10.5f, cSub()).apply { setPadding(0, dp(7), 0, 0) })
        return card
    }

    private fun showNoteActions(note: NoteItem) {
        val opts = arrayOf(
            if (note.pinned) "📌 আনপিন করুন" else "📌 পিন করুন",
            if (note.locked) "🔓 লক খুলুন" else "🔒 নোট লক করুন",
            "🎨 কার্ডের রঙ বদলান",
            "🗑 ট্র্যাশে পাঠান"
        )
        AlertDialog.Builder(this)
            .setTitle(note.title.ifBlank { "নোট" })
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> {
                        note.pinned = !note.pinned
                        NoteStore.upsert(this, note)
                        renderNotes()
                    }
                    1 -> {
                        if (!NoteStore.hasPin(this)) {
                            SecurityHelper.askSetPin(this) {
                                note.locked = true
                                NoteStore.upsert(this, note)
                                renderNotes()
                            }
                        } else if (note.locked) {
                            SecurityHelper.authenticate(this, "নোট আনলক করুন") {
                                note.locked = false
                                NoteStore.upsert(this, note)
                                renderNotes()
                            }
                        } else {
                            note.locked = true
                            NoteStore.upsert(this, note)
                            renderNotes()
                        }
                    }
                    2 -> {
                        val names = NoteStore.NOTE_COLORS.map { it.second }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("নোটের রঙ")
                            .setItems(names) { _, cIdx ->
                                note.colorHex = NoteStore.NOTE_COLORS[cIdx].first
                                NoteStore.upsert(this, note)
                                renderNotes()
                            }.show()
                    }
                    3 -> {
                        note.trashedAt = System.currentTimeMillis()
                        note.pinned = false
                        NoteStore.upsert(this, note)
                        Toast.makeText(this, "ট্র্যাশে পাঠানো হয়েছে (৩০ দিন থাকবে)", Toast.LENGTH_SHORT).show()
                        renderNotes()
                    }
                }
            }.show()
    }

    private fun showTrashMenu(note: NoteItem) {
        AlertDialog.Builder(this)
            .setTitle(note.title.ifBlank { "ট্র্যাশের নোট" })
            .setItems(arrayOf("♻️ ফিরিয়ে আনুন", "❌ স্থায়ীভাবে মুছুন")) { _, which ->
                if (which == 0) {
                    note.trashedAt = 0L
                    NoteStore.upsert(this, note)
                    renderNotes()
                } else {
                    NoteStore.deletePermanent(this, note.id)
                    renderNotes()
                }
            }.show()
    }

    private fun showSecurityAndBackupMenu() {
        val lockOn = NoteStore.isAppLockEnabled(this)
        val opts = arrayOf(
            if (lockOn) "🔓 অ্যাপ লক বন্ধ করুন" else "🔒 অ্যাপ লক চালু করুন",
            "🔑 পিন পরিবর্তন করুন",
            "📤 ব্যাকআপ কপি করুন (JSON)",
            "📥 ব্যাকআপ রিস্টোর করুন"
        )
        AlertDialog.Builder(this)
            .setTitle("সিকিউরিটি ও ব্যাকআপ")
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> {
                        if (lockOn) {
                            SecurityHelper.authenticate(this, "অ্যাপ লক বন্ধ করুন") {
                                NoteStore.setAppLockEnabled(this, false)
                                Toast.makeText(this, "অ্যাপ লক বন্ধ হয়েছে", Toast.LENGTH_SHORT).show()
                            }
                        } else if (!NoteStore.hasPin(this)) {
                            SecurityHelper.askSetPin(this) {
                                NoteStore.setAppLockEnabled(this, true)
                            }
                        } else {
                            NoteStore.setAppLockEnabled(this, true)
                            Toast.makeText(this, "অ্যাপ লক চালু হয়েছে", Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> SecurityHelper.askSetPin(this) {}
                    2 -> {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("NotePad Backup", NoteStore.exportJson(this)))
                        Toast.makeText(this, "সব নোট ক্লিপবোর্ডে ব্যাকআপ হয়েছে", Toast.LENGTH_LONG).show()
                    }
                    3 -> {
                        val et = EditText(this).apply { hint = "ব্যাকআপ JSON পেস্ট করুন" }
                        AlertDialog.Builder(this)
                            .setTitle("ব্যাকআপ রিস্টোর")
                            .setView(et)
                            .setPositiveButton("রিস্টোর") { _, _ ->
                                try {
                                    val count = NoteStore.importJson(this, et.text.toString())
                                    Toast.makeText(this, "$count টি নোট রিস্টোর হয়েছে", Toast.LENGTH_SHORT).show()
                                    renderNotes()
                                } catch (_: Exception) {
                                    Toast.makeText(this, "সঠিক JSON ব্যাকআপ দিন", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .setNegativeButton("বাতিল", null)
                            .show()
                    }
                }
            }.show()
    }

    private fun refreshNavStyles() {
        navButtons.forEachIndexed { idx, b ->
            val act = idx == activeNav
            b.setTextColor(Color.parseColor(if (act) "#FBBF24" else "#CBD5E1"))
            b.background = if (act) roundBg("#26FBBF24", 16) else null
        }
    }

    private fun buildUi() {
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.parseColor(cPage())) }
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(24), dp(14), 0)
        }

        // Top Bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(makeText("NotePad", 22f, cText(), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val btnTheme = topChip(if (isLightTheme) "🌙" else "☀️") { toggleTheme() }
        val btnSec = topChip("🛡️") { showSecurityAndBackupMenu() }
        top.addView(btnTheme, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        top.addView(btnSec)
        main.addView(top)

        // Search
        etSearch = EditText(this).apply {
            hint = "🔍 নোট বা চেকলিস্ট খুঁজুন..."
            textSize = 13.5f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#64748B"))
            background = roundBg(cCard(), 14, cStroke())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    searchQuery = s?.toString() ?: ""
                    renderNotes()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        main.addView(etSearch, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(8) })

        // Category Chips
        val catScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        catScroll.addView(catRow)
        main.addView(catScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        main.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        frame.addView(main, FrameLayout.LayoutParams(-1, -1))

        // Floating Classy Black-Translucent Bottom Nav Bar + "+" Button
        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(0), dp(14), dp(16))
        }
        val pillNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg("#CC0B0F17", 28, "#33FFFFFF")
            elevation = dp(10).toFloat()
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val navItems = listOf("সব", "তালিকা", "লক", "ট্র্যাশ")
        navButtons = navItems.mapIndexed { idx, lbl ->
            val b = Button(this).apply {
                text = lbl
                textSize = 12f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener {
                    activeNav = idx
                    refreshNavStyles()
                    renderNotes()
                }
            }
            pillNav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
            b
        }
        bottomWrap.addView(pillNav, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })

        val fabAdd = Button(this).apply {
            text = "+"
            textSize = 24f
            setTextColor(Color.parseColor("#0F172A"))
            setTypeface(typeface, Typeface.BOLD)
            background = roundBg("#FBBF24", 28, "#FDE68A")
            elevation = dp(12).toFloat()
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                val i = Intent(this@MainActivity, NoteEditorActivity::class.java)
                if (activeCat != "সব") i.putExtra("default_cat", activeCat)
                if (activeNav == 1) i.putExtra("default_checklist", true)
                startActivity(i)
            }
        }
        bottomWrap.addView(fabAdd, LinearLayout.LayoutParams(dp(54), dp(54)))

        val bwLp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        frame.addView(bottomWrap, bwLp)

        setContentView(frame)
        refreshNavStyles()
        renderCategories()
    }

    private fun topChip(lbl: String, onClick: () -> Unit): Button = Button(this).apply {
        text = lbl
        textSize = 14f
        isAllCaps = false
        setTextColor(Color.parseColor(cText()))
        background = roundBg(cCard(), 12, cStroke())
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(10), dp(7), dp(10), dp(7))
        setOnClickListener { onClick() }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
