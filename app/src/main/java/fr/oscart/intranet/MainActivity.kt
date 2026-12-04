package fr.oscart.intranet

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Html
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class MainActivity : Activity() {

    private val base = "https://icones.myintranet.online"
    private lateinit var web: WebView
    private lateinit var planning: LinearLayout
    private lateinit var monthLabel: TextView
    private lateinit var dayStrip: LinearLayout
    private lateinit var list: LinearLayout

    private var loginTried = false
    private var afterLogin: (() -> Unit)? = null
    private lateinit var notes: LinearLayout
    private lateinit var notesList: LinearLayout
    private var weekOffset = 0
    private var selectedDayIdx = 0
    private var currentDays: List<Pair<Calendar, List<Event>>> = emptyList()

    private lateinit var tabPlanningBtn: LinearLayout
    private lateinit var tabNotesBtn: LinearLayout
    private lateinit var tabMailBtn: LinearLayout
    private lateinit var barContainer: LinearLayout

    private class Event(
        val debut: String,
        val fin: String,
        val titre: String,
        val teacher: String,
        val room: String,
        val details: String,
        val color: Int
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#0D0D0F")
        window.navigationBarColor = Color.parseColor("#0D0D0F")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0F"))
        }
        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // ---- WebView (connexion)
        web = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            visibility = View.GONE
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                CookieManager.getInstance().flush()
                val onLogin = url.contains("/login", ignoreCase = true)
                if (onLogin && !loginTried) {
                    val email = prefs().getString("email", null) ?: return
                    loginTried = true
                    view.evaluateJavascript(autoLoginJs(email), null)
                }
                if (!onLogin) {
                    loginTried = false
                    val f = afterLogin
                    if (f != null) {
                        afterLogin = null
                        f()
                    }
                }
            }
        }

        // ---- Vue Planning (Style Dark Maquette 1)
        planning = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0F"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val headerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(12))
            setBackgroundColor(Color.parseColor("#0D0D0F"))
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "Planning"
            setTextColor(Color.WHITE)
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Campus Lyon • Intranet"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 13f
            setPadding(0, dp(2), 0, 0)
        })
        val todayChip = TextView(this).apply {
            text = "Aujourd'hui"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#232328"))
                cornerRadius = dp(20).toFloat()
            }
            setOnClickListener {
                weekOffset = 0
                selectedDayIdx = defaultTodayIndex()
                loadWeek()
            }
        }
        titleRow.addView(titleCol)
        titleRow.addView(todayChip)
        headerBox.addView(titleRow)

        // Barre mois + chevrons < Mois >
        val monthNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(10))
        }
        fun navArrow(sym: String, delta: Int) = TextView(this).apply {
            text = sym
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                weekOffset += delta
                selectedDayIdx = 0
                loadWeek()
            }
        }
        monthLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        monthNav.addView(navArrow("‹", -1))
        monthNav.addView(monthLabel)
        monthNav.addView(navArrow("›", 1))
        headerBox.addView(monthNav)

        // Bandeau des jours (07 LU, 08 MA, 09 ME...)
        dayStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        headerBox.addView(dayStrip)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        planning.addView(headerBox)
        planning.addView(scroll)

        // ---- Vue Notes (Style Clair + Carte Bleu Marine Maquette 2)
        notes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F5F4F0"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        notesList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(38), dp(18), dp(24))
        }
        notes.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(notesList)
        })

        content.addView(planning)
        content.addView(notes)
        content.addView(web)

        // ---- Barre de navigation du bas
        barContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(10))
            setBackgroundColor(Color.parseColor("#0D0D0F"))
        }

        fun makeTab(icon: String, label: String, action: () -> Unit): LinearLayout {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { action() }
            }
            val tvIcon = TextView(this).apply {
                text = icon
                textSize = 17f
                gravity = Gravity.CENTER
            }
            val tvLabel = TextView(this).apply {
                text = label
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            box.addView(tvIcon)
            box.addView(tvLabel)
            return box
        }

        tabPlanningBtn = makeTab("📅", "Planning") { showPlanning() }
        tabNotesBtn = makeTab("📊", "Notes") { showNotes() }
        tabMailBtn = makeTab("✉️", "Mon mail") { askEmail() }

        barContainer.addView(tabPlanningBtn)
        barContainer.addView(tabNotesBtn)
        barContainer.addView(tabMailBtn)

        root.addView(content)
        root.addView(barContainer)
        setContentView(root)

        selectedDayIdx = defaultTodayIndex()
        if (prefs().getString("email", null) == null) askEmail() else showPlanning()
    }

    private fun defaultTodayIndex(): Int {
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val idx = (dow + 5) % 7 // Mon=0 .. Sun=6
        return if (idx in 0..5) idx else 0
    }

    private fun updateNavStyle(activeTab: Int, darkMode: Boolean) {
        val bg = if (darkMode) Color.parseColor("#0D0D0F") else Color.WHITE
        val activeColor = if (darkMode) Color.parseColor("#E11D5A") else Color.parseColor("#111827")
        val inactiveColor = if (darkMode) Color.parseColor("#71717A") else Color.parseColor("#9CA3AF")

        window.statusBarColor = if (darkMode) Color.parseColor("#0D0D0F") else Color.parseColor("#F5F4F0")
        window.navigationBarColor = bg
        barContainer.setBackgroundColor(bg)

        val tabs = listOf(tabPlanningBtn, tabNotesBtn, tabMailBtn)
        tabs.forEachIndexed { idx, tab ->
            val col = if (idx == activeTab) activeColor else inactiveColor
            (tab.getChildAt(0) as TextView).setTextColor(col)
            (tab.getChildAt(1) as TextView).setTextColor(col)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun prefs() = getSharedPreferences("intranet", MODE_PRIVATE)

    private fun showPlanning() {
        web.visibility = View.GONE
        notes.visibility = View.GONE
        planning.visibility = View.VISIBLE
        updateNavStyle(0, darkMode = true)
        loadWeek()
    }

    private fun mondayOf(offset: Int): Calendar {
        val c = Calendar.getInstance()
        c.firstDayOfWeek = Calendar.MONDAY
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val diff = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        c.add(Calendar.DAY_OF_MONTH, -diff + offset * 7)
        return c
    }

    private fun loadWeek() {
        val monday = mondayOf(weekOffset)
        val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.FRENCH)
        monthLabel.text = monthFmt.format(monday.time).replaceFirstChar { it.uppercase() }

        // Afficher immédiatement la bande de jours
        val placeholderDays = (0..5).map { i ->
            val d = monday.clone() as Calendar
            d.add(Calendar.DAY_OF_MONTH, i)
            Pair(d, emptyList<Event>())
        }
        renderDayStrip(placeholderDays)

        list.removeAllViews()
        list.addView(TextView(this).apply {
            text = "Chargement du planning…"
            setTextColor(Color.parseColor("#9CA3AF"))
            setPadding(dp(8), dp(24), dp(8), dp(8))
            gravity = Gravity.CENTER
        })

        Thread {
            try {
                val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.US)
                utc.timeZone = TimeZone.getTimeZone("UTC")
                val days = ArrayList<Pair<Calendar, List<Event>>>()
                for (i in 0..5) {
                    val d = monday.clone() as Calendar
                    d.add(Calendar.DAY_OF_MONTH, i)
                    days.add(Pair(d, fetchDay(utc.format(d.time))))
                }
                runOnUiThread {
                    currentDays = days
                    renderDayStrip(days)
                    renderSelectedDay()
                }
            } catch (e: AuthException) {
                runOnUiThread {
                    afterLogin = { showPlanning() }
                    loginTried = false
                    planning.visibility = View.GONE
                    web.visibility = View.VISIBLE
                    web.loadUrl("$base/Calendar")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Impossible de charger le planning (réseau de l'école ?)
${e.message}"
                        setTextColor(Color.parseColor("#F87171"))
                        setPadding(dp(8), dp(16), dp(8), dp(8))
                    })
                }
            }
        }.start()
    }

    private fun renderDayStrip(days: List<Pair<Calendar, List<Event>>>) {
        dayStrip.removeAllViews()
        val numFmt = SimpleDateFormat("dd", Locale.US)
        val dowFmt = SimpleDateFormat("EE", Locale.FRENCH)
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

        days.forEachIndexed { idx, (cal, events) ->
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            val isSelected = idx == selectedDayIdx
            val isToday = key == todayKey

            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    when {
                        isSelected -> setColor(Color.parseColor("#E4E4E7"))
                        else -> setColor(Color.parseColor("#1C1C20"))
                    }
                    if (isToday && !isSelected) {
                        setStroke(dp(1), Color.parseColor("#E11D5A"))
                    }
                }
                setOnClickListener {
                    selectedDayIdx = idx
                    renderDayStrip(currentDays.ifEmpty { days })
                    renderSelectedDay()
                }
            }

            cell.addView(TextView(this).apply {
                text = numFmt.format(cal.time)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (isSelected) Color.parseColor("#111113") else Color.WHITE)
            })

            cell.addView(TextView(this).apply {
                text = dowFmt.format(cal.time).replace(".", "").uppercase().take(2)
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
                setTextColor(if (isSelected) Color.parseColor("#3F3F46") else Color.parseColor("#71717A"))
            })

            // Petit point indicateur si des cours existent ce jour-là
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(4) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        when {
                            events.isEmpty() -> Color.TRANSPARENT
                            isSelected -> Color.parseColor("#E11D5A")
                            else -> Color.parseColor("#22C55E")
                        }
                    )
                }
            }
            cell.addView(dot)
            dayStrip.addView(cell)
        }
    }

    private fun renderSelectedDay() {
        list.removeAllViews()
        if (currentDays.isEmpty()) return
        val idx = selectedDayIdx.coerceIn(0, currentDays.lastIndex)
        val (cal, events) = currentDays[idx]

        val fullDateFmt = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH)
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
        val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)

        list.addView(TextView(this).apply {
            text = fullDateFmt.format(cal.time).replaceFirstChar { it.uppercase() } +
                if (key == todayKey) "  •  Aujourd'hui" else ""
            setTextColor(if (key == todayKey) Color.parseColor("#22C55E") else Color.parseColor("#A1A1AA"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), dp(4), dp(2), dp(14))
        })

        if (events.isEmpty()) {
            val emptyBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(36), dp(20), dp(36))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#18181B"))
                    cornerRadius = dp(14).toFloat()
                }
            }
            emptyBox.addView(TextView(this).apply {
                text = "Aucun cours prévu ce jour"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 15f
                gravity = Gravity.CENTER
            })
            list.addView(emptyBox)
            return
        }

        events.forEachIndexed { i, ev ->
            list.addView(timelineEventRow(ev, i == 0))
            if (i < events.lastIndex) {
                val breakMins = diffMinutes(ev.fin, events[i + 1].debut)
                if (breakMins > 0) {
                    list.addView(breakDivider(breakMins))
                }
            }
        }
    }

    private fun diffMinutes(endIso: String, nextStartIso: String): Int {
        return try {
            val h1 = endIso.substring(11, 13).toInt()
            val m1 = endIso.substring(14, 16).toInt()
            val h2 = nextStartIso.substring(11, 13).toInt()
            val m2 = nextStartIso.substring(14, 16).toInt()
            (h2 * 60 + m2) - (h1 * 60 + m1)
        } catch (_: Exception) {
            0
        }
    }

    private fun breakDivider(minutes: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(64), dp(10), dp(4), dp(10))
        }
        fun line() = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f)
            setBackgroundColor(Color.parseColor("#2E2E34"))
        }
        val label = TextView(this).apply {
            val txt = if (minutes >= 60) {
                val h = minutes / 60
                val m = minutes % 60
                if (m == 0) "${h}h pause" else "${h}h${String.format("%02d", m)} pause"
            } else {
                "$minutes min pause"
            }
            text = txt
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            setPadding(dp(10), 0, dp(10), 0)
        }
        row.addView(line())
        row.addView(label)
        row.addView(line())
        return row
    }

    private fun timelineEventRow(e: Event, isFirst: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Colonne horaire gauche (09:00 --- | --- 11:00)
        val timeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginEnd = dp(8)
            }
        }
        val startStr = e.debut.substring(11, 16)
        val endStr = e.fin.substring(11, 16)

        timeCol.addView(TextView(this).apply {
            text = startStr
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        timeCol.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
            setBackgroundColor(Color.parseColor("#3F3F46"))
        })
        timeCol.addView(TextView(this).apply {
            text = endStr
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            gravity = Gravity.CENTER
        })

        // Carte cours sombre
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242429"))
                cornerRadius = dp(12).toFloat()
            }
            clipToOutline = true
        }

        // Barre verte/accent en haut de la carte
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5))
            setBackgroundColor(if (isFirst) Color.parseColor("#22C55E") else e.color)
        })

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        topRow.addView(TextView(this).apply {
            text = e.titre
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        })
        if (e.room.isNotEmpty()) {
            topRow.addView(TextView(this).apply {
                text = e.room
                setTextColor(Color.parseColor("#E4E4E7"))
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
            })
        }
        inner.addView(topRow)

        if (e.teacher.isNotEmpty()) {
            inner.addView(TextView(this).apply {
                text = e.teacher
                setTextColor(Color.parseColor("#A1A1AA"))
                textSize = 13f
                setPadding(0, dp(4), 0, 0)
            })
        }

        // Bouton rose framboise pleine largeur ("Détails salle" / action)
        val actionBtn = TextView(this).apply {
            text = if (e.room.isNotEmpty()) "Salle : ${e.room}" else "Détails du cours"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E11D5A"))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(e.titre)
                    .setMessage("Horaire : $startStr – $endStr
${e.details}")
                    .setPositiveButton("Fermer", null)
                    .show()
            }
        }
        inner.addView(actionBtn)
        card.addView(inner)

        row.addView(timeCol)
        row.addView(card)
        return row
    }

    private class AuthException : Exception()

    private fun fetchDay(startIso: String): List<Event> {
        val conn = URL("$base/Calendar/LoadEvents").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        conn.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
        CookieManager.getInstance().getCookie(base)?.let { conn.setRequestProperty("Cookie", it) }
        val body = "start=" + URLEncoder.encode(startIso, "UTF-8") + "&duration=1"
        conn.outputStream.use { it.write(body.toByteArray()) }
        val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
            .bufferedReader().use { it.readText() }.trim()
        if (!text.startsWith("[")) throw AuthException()
        val arr = JSONArray(text)
        val out = ArrayList<Event>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val lines = o.optString("Planification")
                .replace("", "")
                .replace(Regex("<br\s*/?>"), "
")
                .replace(Regex("<[^>]+>"), "")
                .split("
").map { it.trim() }.filter { it.isNotEmpty() }
            val titre = (lines.firstOrNull() ?: o.optString("Type")).replace(Regex("\s*\(\)\s*$"), "")
            val teacher = lines.getOrNull(1) ?: ""
            val room = lines.getOrNull(2)?.replace(Regex("\s*\(.*\)"), "") ?: ""
            val details = lines.drop(1).joinToString("
")
            val color = try { Color.parseColor(o.optString("BorderColor", "#E11D5A")) } catch (_: Exception) { Color.parseColor("#E11D5A") }
            out.add(Event(o.getString("Debut"), o.getString("Fin"), titre, teacher, room, details, color))
        }
        return out.sortedBy { it.debut }
    }

    // ================= NOTES (Style Maquette 2) =================
    private class Grade(val note: String, val label: String, val weight: String)
    private class Course(val name: String, val avg: String?, val grades: List<Grade>)
    private class Ue(val title: String, val courses: List<Course>)

    private fun clean(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\s+"), " ").trim()

    private fun showNotes() {
        web.visibility = View.GONE
        planning.visibility = View.GONE
        notes.visibility = View.VISIBLE
        updateNavStyle(1, darkMode = false)
        notesList.removeAllViews()
        notesList.addView(TextView(this).apply {
            text = "Chargement des notes…"
            setTextColor(Color.parseColor("#6B7280"))
            setPadding(dp(8), dp(24), dp(8), dp(8))
        })
        Thread {
            try {
                val ues = fetchNotes()
                runOnUiThread { renderNotes(ues) }
            } catch (e: AuthException) {
                runOnUiThread {
                    afterLogin = { showNotes() }
                    loginTried = false
                    notes.visibility = View.GONE
                    web.visibility = View.VISIBLE
                    web.loadUrl("$base/Calendar")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    notesList.removeAllViews()
                    notesList.addView(TextView(this).apply {
                        text = "Impossible de charger les notes (réseau de l'école ?)
${e.message}"
                        setTextColor(Color.parseColor("#DC2626"))
                        setPadding(dp(8), dp(16), dp(8), dp(8))
                    })
                }
            }
        }.start()
    }

    private fun fetchNotes(): List<Ue> {
        val conn = URL("$base/Note").openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        CookieManager.getInstance().getCookie(base)?.let { conn.setRequestProperty("Cookie", it) }
        val html = conn.inputStream.bufferedReader().use { it.readText() }
        if (!html.contains("Mes cours")) throw AuthException()

        val ueRe = Regex("""href="#\d+">(Unit[^<]*)</a>""")
        val avgRe = Regex("""<span>\((\d[^)]*)\)\s*</span>""")
        val gradeRe = Regex("""&bull;\s*<span>([^<]*)</span></dt>\s*<dd>(.*?)<small>\(([^)]*)\)</small></dd>""", RegexOption.DOT_MATCHES_ALL)
        val matches = ueRe.findAll(html).toList()
        val out = ArrayList<Ue>()
        for ((i, m) in matches.withIndex()) {
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else html.length
            val seg = html.substring(m.range.last + 1, end)
            val courses = ArrayList<Course>()
            for (p in seg.split("<strong>").drop(1)) {
                val close = p.indexOf("</strong>")
                if (close < 0) continue
                val name = clean(p.substring(0, close)).replace(Regex("^C\d+-\d+\s*-\s*"), "")
                val rest = p.substring(close)
                val avg = avgRe.find(rest.substringBefore("panel-body"))?.groupValues?.get(1)?.trim()
                val grades = gradeRe.findAll(rest).map { g ->
                    Grade(g.groupValues[1].trim(), clean(g.groupValues[2]), clean(g.groupValues[3]).substringAfter(":").trim())
                }.toList()
                courses.add(Course(name, avg, grades))
            }
            val title = clean(m.groupValues[1])
                .replace(Regex("^Unit.*?Enseignement\s*"), "UE ")
                .replace(Regex("\s*\(\d{2}/\d{2}/\d{4}.*\)$"), "")
            out.add(Ue(title, courses))
        }
        return out
    }

    private fun parseGrade(note: String?): Double? =
        note?.substringBefore("/")?.replace(',', '.')?.trim()?.toDoubleOrNull()

    private class RingProgressView(context: Context, private val progress: Float) : View(context) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 22f
            color = Color.argb(55, 255, 255, 255)
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 22f
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#D8B4FE")
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = 16f
            rect.set(pad, pad, width - pad, height - pad)
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)
            canvas.drawArc(rect, -90f, 360f * progress.coerceIn(0f, 1f), false, arcPaint)
        }
    }

    private fun renderNotes(ues: List<Ue>) {
        notesList.removeAllViews()

        // Titre "Notes" grand format
        notesList.addView(TextView(this).apply {
            text = "Notes"
            setTextColor(Color.parseColor("#111827"))
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        // Calcul moyenne globale et taux de validation
        val allCourses = ues.flatMap { it.courses }
        val gradedCourses = allCourses.filter { it.grades.isNotEmpty() }
        val numericAvgs = gradedCourses.mapNotNull { parseGrade(it.avg) }
        val globalAvg = if (numericAvgs.isNotEmpty()) numericAvgs.average() else 0.0
        val passedCount = numericAvgs.count { it >= 10.0 }
        val passRatio = if (allCourses.isNotEmpty()) passedCount.toFloat() / allCourses.size else 0f
        val passPercent = (passRatio * 100).toInt()

        // Carte récapitulative Bleu Marine (comme Maquette 2)
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(22))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(18)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0A2A7A"))
                cornerRadius = dp(18).toFloat()
            }
        }

        val ringContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110))
        }
        ringContainer.addView(RingProgressView(this, passRatio).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        })
        val ringTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ringTextCol.addView(TextView(this).apply {
            text = "$passedCount"
            setTextColor(Color.WHITE)
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        ringTextCol.addView(TextView(this).apply {
            text = "/${allCourses.size}"
            setTextColor(Color.parseColor("#BFDBFE"))
            textSize = 12f
            gravity = Gravity.CENTER
        })
        ringContainer.addView(ringTextCol)

        val statsCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(22)
            }
        }
        statsCol.addView(TextView(this).apply {
            text = "Moyenne générale"
            setTextColor(Color.parseColor("#BFDBFE"))
            textSize = 12f
        })
        statsCol.addView(TextView(this).apply {
            text = if (numericAvgs.isNotEmpty()) String.format(Locale.FRANCE, "%.2f / 20", globalAvg) else "—"
            setTextColor(Color.WHITE)
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(12))
        })
        statsCol.addView(TextView(this).apply {
            text = "Matières validées"
            setTextColor(Color.parseColor("#BFDBFE"))
            textSize = 12f
        })
        statsCol.addView(TextView(this).apply {
            text = "$passPercent%"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(2), 0, 0)
        })

        summaryCard.addView(ringContainer)
        summaryCard.addView(statsCol)
        notesList.addView(summaryCard)

        var any = false
        for (ue in ues) {
            val graded = ue.courses.filter { it.grades.isNotEmpty() }
            if (graded.isEmpty()) continue
            any = true

            // Pilule noire pour le titre d'UE (inspirée des onglets de Maquette 2)
            notesList.addView(TextView(this).apply {
                text = ue.title
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(10)
                }
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#18181B"))
                    cornerRadius = dp(20).toFloat()
                }
            })

            for (c in graded) {
                notesList.addView(courseGradeCard(c))
            }
        }

        if (!any) {
            notesList.addView(TextView(this).apply {
                text = "Aucune note disponible pour l'instant."
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(dp(8), dp(16), dp(8), dp(8))
            })
        }
    }

    private fun courseGradeCard(c: Course): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Badge carré bleu arrondi à gauche (comme 6,4 / 6,3 dans Maquette 2)
        val rawAvg = c.avg?.substringBefore("/")?.trim() ?: "—"
        val numVal = parseGrade(c.avg)
        val badgeColor = when {
            numVal == null -> Color.parseColor("#0284C7")
            numVal >= 10.0 -> Color.parseColor("#0284C7")
            else -> Color.parseColor("#DC2626")
        }

        val badge = TextView(this).apply {
            text = rawAvg
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(46)).apply {
                marginEnd = dp(14)
            }
            background = GradientDrawable().apply {
                setColor(badgeColor)
                cornerRadius = dp(11).toFloat()
            }
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(this).apply {
            text = c.name
            setTextColor(Color.parseColor("#111827"))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        infoCol.addView(TextView(this).apply {
            text = "${c.grades.size} évaluation${if (c.grades.size > 1) "s" else ""}"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 12f
            setPadding(0, dp(2), 0, 0)
        })

        val chevron = TextView(this).apply {
            text = "⌄"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 18f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F3F4F6"))
                shape = GradientDrawable.OVAL
            }
        }

        headerRow.addView(badge)
        headerRow.addView(infoCol)
        headerRow.addView(chevron)
        card.addView(headerRow)

        // Détails dépliables des sous-notes
        val detailsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(64), dp(10), dp(4), dp(2))
        }
        for (g in c.grades) {
            val gRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
            }
            gRow.addView(TextView(this).apply {
                text = g.label + if (g.weight.isNotEmpty()) " (coef ${g.weight})" else ""
                setTextColor(Color.parseColor("#4B5563"))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            gRow.addView(TextView(this).apply {
                text = g.note
                setTextColor(Color.parseColor("#111827"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            })
            detailsBox.addView(gRow)
        }
        card.addView(detailsBox)

        card.setOnClickListener {
            val expanded = detailsBox.visibility == View.VISIBLE
            detailsBox.visibility = if (expanded) View.GONE else View.VISIBLE
            chevron.text = if (expanded) "⌄" else "⌃"
        }

        return card
    }

    private fun askEmail() {
        val input = EditText(this).apply {
            hint = "prenom.nom@..."
            setText(prefs().getString("email", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Ton e-mail d'école")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ ->
                prefs().edit().putString("email", input.text.toString().trim()).apply()
                loginTried = false
                showPlanning()
            }
            .show()
    }

    private fun autoLoginJs(email: String): String = """
        (function() {
          var e = document.querySelector('input[type=email], input[name*=mail i], input[id*=mail i], input[type=text]');
          if (!e) return;
          e.value = ${JSONObject.quote(email)};
          e.dispatchEvent(new Event('input', {bubbles: true}));
          e.dispatchEvent(new Event('change', {bubbles: true}));
          var b = document.querySelector('button[type=submit], input[type=submit], button');
          if (b) b.click(); else if (e.form) e.form.submit();
        })();
    """.trimIndent()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.visibility == View.VISIBLE && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }
}
