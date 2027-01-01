package com.joy.notepad

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

data class CheckItem(
    val id: String = UUID.randomUUID().toString(),
    var text: String = "",
    var checked: Boolean = false
)

data class NoteItem(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "",
    var body: String = "",
    var isChecklist: Boolean = false,
    var checkItems: MutableList<CheckItem> = ArrayList(),
    var category: String = "Uncategorized",
    var colorHex: String = "",
    var pinned: Boolean = false,
    var locked: Boolean = false,
    var showAutoSum: Boolean = false,
    var trashedAt: Long = 0L,
    var reminderAt: Long = 0L,
    var imagePaths: MutableList<String> = ArrayList(),
    var audioPaths: MutableList<String> = ArrayList(),
    var updatedAt: Long = System.currentTimeMillis()
)

object NoteStore {
    private const val PREF = "notepad_prefs"
    private const val KEY_NOTES = "notes_json"
    private const val KEY_CATS = "cats_json"
    private const val KEY_LOCK_ON = "app_lock_on"
    private const val KEY_BIO_ON = "bio_on"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L

    val DEFAULT_CATS = listOf("Uncategorized", "ব্যক্তিগত", "কাজ", "হিসাব", "পড়াশোনা")
    val NOTE_COLORS = listOf(
        "" to "ডিফল্ট",
        "#422006" to "সোনালি",
        "#064E3B" to "সবুজ",
        "#1E3A8A" to "নীল",
        "#581C87" to "বেগুনি",
        "#7F1D1D" to "লালচে"
    )

    fun displayColor(colorHex: String, isLight: Boolean, fallback: String): String {
        if (colorHex.isEmpty()) return fallback
        if (!isLight) return colorHex
        return when (colorHex.uppercase()) {
            "#422006" -> "#FEF3C7" // সোনালি (হালকা)
            "#064E3B" -> "#D1FAE5" // সবুজ (হালকা)
            "#1E3A8A" -> "#DBEAFE" // নীল (হালকা)
            "#581C87" -> "#F3E8FF" // বেগুনি (হালকা)
            "#7F1D1D" -> "#FEE2E2" // লালচে (হালকা)
            else -> fallback
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getCategories(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_CATS, null)
        val out = ArrayList<String>(DEFAULT_CATS)
        if (!raw.isNullOrEmpty()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotEmpty() && !out.contains(s)) out.add(s)
                }
            } catch (_: Exception) {}
        }
        return out
    }

    fun addCategory(ctx: Context, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val cats = getCategories(ctx)
        if (cats.any { it.equals(clean, ignoreCase = true) }) return false
        cats.add(clean)
        prefs(ctx).edit().putString(KEY_CATS, JSONArray(cats).toString()).apply()
        return true
    }

    fun getAll(ctx: Context): MutableList<NoteItem> {
        val raw = prefs(ctx).getString(KEY_NOTES, "[]") ?: "[]"
        val list = ArrayList<NoteItem>()
        val now = System.currentTimeMillis()
        var dirty = false
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val trashedAt = o.optLong("trashedAt", 0L)
                if (trashedAt > 0L && now - trashedAt > THIRTY_DAYS_MS) {
                    dirty = true
                    continue
                }
                val checks = ArrayList<CheckItem>()
                val cArr = o.optJSONArray("checkItems")
                if (cArr != null) {
                    for (j in 0 until cArr.length()) {
                        val co = cArr.getJSONObject(j)
                        checks.add(
                            CheckItem(
                                id = co.optString("id", UUID.randomUUID().toString()),
                                text = co.optString("text", ""),
                                checked = co.optBoolean("checked", false)
                            )
                        )
                    }
                }
                val imgs = ArrayList<String>()
                o.optJSONArray("imagePaths")?.let { ia ->
                    for (j in 0 until ia.length()) imgs.add(ia.optString(j, ""))
                }
                val auds = ArrayList<String>()
                o.optJSONArray("audioPaths")?.let { aa ->
                    for (j in 0 until aa.length()) auds.add(aa.optString(j, ""))
                }
                list.add(
                    NoteItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", ""),
                        body = o.optString("body", ""),
                        isChecklist = o.optBoolean("isChecklist", false),
                        checkItems = checks,
                        category = o.optString("category", "Uncategorized"),
                        colorHex = o.optString("colorHex", ""),
                        pinned = o.optBoolean("pinned", false),
                        locked = o.optBoolean("locked", false),
                        showAutoSum = o.optBoolean("showAutoSum", false),
                        trashedAt = trashedAt,
                        reminderAt = o.optLong("reminderAt", 0L),
                        imagePaths = imgs.filter { it.isNotEmpty() }.toMutableList(),
                        audioPaths = auds.filter { it.isNotEmpty() }.toMutableList(),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                )
            }
        } catch (_: Exception) {}
        if (dirty) saveAll(ctx, list)
        return list
    }

    fun getById(ctx: Context, id: String): NoteItem? = getAll(ctx).firstOrNull { it.id == id }

    fun saveAll(ctx: Context, notes: List<NoteItem>) {
        val arr = JSONArray()
        for (n in notes) {
            val cArr = JSONArray()
            for (c in n.checkItems) {
                cArr.put(JSONObject().apply {
                    put("id", c.id)
                    put("text", c.text)
                    put("checked", c.checked)
                })
            }
            arr.put(JSONObject().apply {
                put("id", n.id)
                put("title", n.title)
                put("body", n.body)
                put("isChecklist", n.isChecklist)
                put("checkItems", cArr)
                put("category", n.category)
                put("colorHex", n.colorHex)
                put("pinned", n.pinned)
                put("locked", n.locked)
                put("showAutoSum", n.showAutoSum)
                put("trashedAt", n.trashedAt)
                put("reminderAt", n.reminderAt)
                put("imagePaths", JSONArray(n.imagePaths))
                put("audioPaths", JSONArray(n.audioPaths))
                put("updatedAt", n.updatedAt)
            })
        }
        prefs(ctx).edit().putString(KEY_NOTES, arr.toString()).apply()
        NoteWidgetProvider.updateAll(ctx)
    }

    fun upsert(ctx: Context, note: NoteItem) {
        val all = getAll(ctx)
        val idx = all.indexOfFirst { it.id == note.id }
        note.updatedAt = System.currentTimeMillis()
        if (idx >= 0) all[idx] = note else all.add(0, note)
        saveAll(ctx, all)
    }

    fun deletePermanent(ctx: Context, id: String) {
        val all = getAll(ctx)
        all.removeAll { it.id == id }
        saveAll(ctx, all)
    }

    fun emptyTrash(ctx: Context) {
        val all = getAll(ctx).filter { it.trashedAt == 0L }
        saveAll(ctx, all)
    }

    fun exportJson(ctx: Context): String = prefs(ctx).getString(KEY_NOTES, "[]") ?: "[]"

    fun importJson(ctx: Context, jsonStr: String): Int {
        val arr = JSONArray(jsonStr.trim())
        val existing = getAll(ctx)
        val ids = existing.map { it.id }.toHashSet()
        var added = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id", UUID.randomUUID().toString())
            if (!ids.contains(id)) {
                val checks = ArrayList<CheckItem>()
                o.optJSONArray("checkItems")?.let { ca ->
                    for (j in 0 until ca.length()) {
                        val co = ca.getJSONObject(j)
                        checks.add(CheckItem(co.optString("id", UUID.randomUUID().toString()), co.optString("text", ""), co.optBoolean("checked", false)))
                    }
                }
                existing.add(NoteItem(
                    id = id,
                    title = o.optString("title", ""),
                    body = o.optString("body", ""),
                    isChecklist = o.optBoolean("isChecklist", false),
                    checkItems = checks,
                    category = o.optString("category", "Uncategorized"),
                    colorHex = o.optString("colorHex", ""),
                    pinned = o.optBoolean("pinned", false),
                    locked = o.optBoolean("locked", false),
                    showAutoSum = o.optBoolean("showAutoSum", false),
                    trashedAt = o.optLong("trashedAt", 0L),
                    reminderAt = o.optLong("reminderAt", 0L),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                ))
                ids.add(id)
                added++
            }
        }
        saveAll(ctx, existing)
        return added
    }

    // Security
    fun isAppLockEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOCK_ON, false) && hasPin(ctx)
    fun setAppLockEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LOCK_ON, v).apply()
    fun isBioEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BIO_ON, true)
    fun setBioEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_BIO_ON, v).apply()
    fun hasPin(ctx: Context): Boolean = !prefs(ctx).getString(KEY_PIN_HASH, null).isNullOrEmpty()
    fun setPin(ctx: Context, pin: String) = prefs(ctx).edit().putString(KEY_PIN_HASH, sha256(pin)).apply()
    fun verifyPin(ctx: Context, pin: String): Boolean = prefs(ctx).getString(KEY_PIN_HASH, null) == sha256(pin)
    fun clearSecurity(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_LOCK_ON, false).remove(KEY_PIN_HASH).apply()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
