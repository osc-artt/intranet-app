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
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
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

    // Cartes d'aperçu Planning (Prochain cours + Volume horaire)
    private lateinit var nextCourseTitleTv: TextView
    private lateinit var nextCourseMetaTv: TextView
    private lateinit var dayHoursValTv: TextView
    private lateinit var weekHoursValTv: TextView

    // Anti-boucle connexion auto (max 2 tentatives sur 15s)
    private var loginAttemptCount = 0
    private var loginAttemptWindowStart = 0L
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
        val dateKey: String,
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

        // ---- WebView (connexion automatique & SSO)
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
                if (onLogin) {
                    val email = prefs().getString("email", null)?.trim()
                    if (!email.isNullOrEmpty() && canAutoLoginNow()) {
                        recordAutoLoginAttempt()
                        view.evaluateJavascript(autoLoginJs(email), null)
                    }
                } else {
                    resetAutoLoginAttempts()
                    val f = afterLogin
                    if (f != null) {
                        afterLogin = null
                        f()
                    }
                }
            }
        }

        // ---- Vue Planning (Style Dark)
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

        // ---- Bandeau d'aperçu rapide (Prochain cours & Volume horaire)
        val infoStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, dp(2))
        }

        fun makeInfoPill(label: String, isFirst: Boolean): Triple<LinearLayout, TextView, TextView> {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (isFirst) marginEnd = dp(8)
                }
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#18181D"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.argb(18, 255, 255, 255))
                }
            }
            card.addView(TextView(this).apply {
                text = label.uppercase(Locale.FRENCH)
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
            })
            val mainTv = TextView(this).apply {
                text = "—"
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, dp(2))
            }
            val subTv = TextView(this).apply {
                text = "—"
                setTextColor(Color.parseColor("#22C55E"))
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            card.addView(mainTv)
            card.addView(subTv)
            return Triple(card, mainTv, subTv)
        }

        val (pillNext, nextTitle, nextMeta) = makeInfoPill("Prochain cours", true)
        nextCourseTitleTv = nextTitle
        nextCourseMetaTv = nextMeta

        val (pillHours, dayHrs, weekHrs) = makeInfoPill("Volume du jour", false)
        dayHoursValTv = dayHrs
        weekHoursValTv = weekHrs

        infoStrip.addView(pillNext)
        infoStrip.addView(pillHours)
        headerBox.addView(infoStrip)

        val monthNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(10))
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

        // ---- Vue Notes (Style Clair + Carte Bleu Marine)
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
        if (prefs().getString("email", null).isNullOrBlank()) askEmail() else showPlanning()
    }

    private fun canAutoLoginNow(): Boolean {
        val now = System.currentTimeMillis()
        if (now - loginAttemptWindowStart > 15_000L) return true
        return loginAttemptCount < 2
    }

    private fun recordAutoLoginAttempt() {
        val now = System.currentTimeMillis()
        if (now - loginAttemptWindowStart > 15_000L) {
            loginAttemptWindowStart = now
            loginAttemptCount = 1
        } else {
            loginAttemptCount++
        }
    }

    private fun resetAutoLoginAttempts() {
        loginAttemptCount = 0
        loginAttemptWindowStart = 0L
    }

    private fun triggerReconnect(onDone: () -> Unit) {
        afterLogin = onDone
        resetAutoLoginAttempts()
        planning.visibility = View.GONE
        notes.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.loadUrl("$base/login")
    }

    private fun defaultTodayIndex(): Int {
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val idx = (dow + 5) % 7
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

    private fun formatDuration(mins: Int): String {
        val h = mins / 60
        val m = mins % 60
        if (h == 0) return "$m min"
        return if (m == 0) "${h}h" else "${h}h${String.format(Locale.US, "%02d", m)}"
    }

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

        val weekDates = (0..5).map { i ->
            val d = monday.clone() as Calendar
            d.add(Calendar.DAY_OF_MONTH, i)
            d
        }
        renderDayStrip(weekDates.map { Pair(it, emptyList()) })

        nextCourseTitleTv.text = "Chargement..."
        nextCourseMetaTv.text = "—"
        dayHoursValTv.text = "—"
        weekHoursValTv.text = "Semaine : —"

        list.removeAllViews()
        list.addView(TextView(this).apply {
            text = "Chargement du planning…"
            setTextColor(Color.parseColor("#9CA3AF"))
            setPadding(dp(8), dp(24), dp(8), dp(8))
            gravity = Gravity.CENTER
        })

        Thread {
            try {
                // Requête large (dimanche -> lundi suivant) puis classement strict par date réelle (o.Debut.substring(0, 10))
                val fetchStart = monday.clone() as Calendar
                fetchStart.add(Calendar.DAY_OF_MONTH, -1)
                val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.US)
                utc.timeZone = TimeZone.getTimeZone("UTC")
                val rawEvents = fetchRange(utc.format(fetchStart.time), 8)

                // Dédoublonnage strict
                val seen = HashSet<String>()
                val uniqueEvents = rawEvents.filter { ev ->
                    val key = "${ev.debut}|${ev.fin}|${ev.titre}"
                    seen.add(key)
                }

                val localDateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val days = weekDates.map { cal ->
                    val dayKey = localDateFmt.format(cal.time)
                    val dayEvents = uniqueEvents
                        .filter { it.dateKey == dayKey }
                        .sortedBy { it.debut }
                    Pair(cal, dayEvents)
                }

                runOnUiThread {
                    currentDays = days
                    renderDayStrip(days)
                    renderSelectedDay()
                    updatePlanningInsights()
                }
            } catch (e: AuthException) {
                runOnUiThread {
                    triggerReconnect { showPlanning() }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Impossible de charger le planning (réseau de l'école ?)\n${e.message}"
                        setTextColor(Color.parseColor("#F87171"))
                        setPadding(dp(8), dp(16), dp(8), dp(8))
                    })
                }
            }
        }.start()
    }

    private fun updatePlanningInsights() {
        if (currentDays.isEmpty()) return
        val nowFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val nowStr = nowFmt.format(Calendar.getInstance().time)

        var nextCourse: Pair<Calendar, Event>? = null
        var weekTotalMins = 0

        for ((cal, events) in currentDays) {
            for (ev in events) {
                weekTotalMins += maxOf(0, diffMinutes(ev.debut, ev.fin))
                if (nextCourse == null && ev.debut > nowStr) {
                    nextCourse = Pair(cal, ev)
                }
            }
        }

        val idx = selectedDayIdx.coerceIn(0, currentDays.lastIndex)
        val dayEvents = currentDays[idx].second
        val dayMins = dayEvents.sumOf { maxOf(0, diffMinutes(it.debut, it.fin)) }

        dayHoursValTv.text = if (dayMins > 0) formatDuration(dayMins) else "0h (Libre)"
        weekHoursValTv.text = "Semaine : ${formatDuration(weekTotalMins)}"

        if (nextCourse != null) {
            val (cal, ev) = nextCourse
            val dayLbl = SimpleDateFormat("EEE d", Locale.FRENCH).format(cal.time).replace(".", "")
            val startStr = ev.debut.substring(11, 16)
            nextCourseTitleTv.text = ev.titre
            nextCourseMetaTv.text = "$dayLbl à $startStr" + if (ev.room.isNotEmpty()) " • ${ev.room}" else ""
        } else {
            nextCourseTitleTv.text = "Aucun cours à venir"
            nextCourseMetaTv.text = "Sur cette semaine"
        }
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
                    updatePlanningInsights()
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
            text = "${formatDuration(minutes)} pause"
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

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242429"))
                cornerRadius = dp(12).toFloat()
            }
            clipToOutline = true
        }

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
                    .setMessage("Horaire : $startStr – $endStr\n${e.details}")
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

    private fun fetchRange(startIso: String, durationDays: Int): List<Event> {
        val conn = URL("$base/Calendar/LoadEvents").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        conn.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
        CookieManager.getInstance().getCookie(base)?.let { conn.setRequestProperty("Cookie", it) }
        val body = "start=" + URLEncoder.encode(startIso, "UTF-8") + "&duration=$durationDays"
        conn.outputStream.use { it.write(body.toByteArray()) }
        val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
            .bufferedReader().use { it.readText() }.trim()
        if (!text.startsWith("[")) throw AuthException()
        val arr = JSONArray(text)
        val out = ArrayList<Event>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val debut = o.getString("Debut")
            val fin = o.getString("Fin")
            val lines = o.optString("Planification")
                .replace("\r", "")
                .replace(Regex("<br\\s*/?>"), "\n")
                .replace(Regex("<[^>]+>"), "")
                .split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            val titre = (lines.firstOrNull() ?: o.optString("Type")).replace(Regex("\\s*\\(\\)\\s*$"), "")
            val teacher = lines.getOrNull(1) ?: ""
            val room = lines.getOrNull(2)?.replace(Regex("\\s*\\(.*\\)"), "") ?: ""
            val details = lines.drop(1).joinToString("\n")
            val color = try { Color.parseColor(o.optString("BorderColor", "#E11D5A")) } catch (_: Exception) { Color.parseColor("#E11D5A") }
            out.add(Event(debut, fin, debut.substring(0, 10), titre, teacher, room, details, color))
        }
        return out
    }

    // ================= NOTES =================
    private class Grade(val note: String, val label: String, val weight: String)
    private class Course(val name: String, val avg: String?, val grades: List<Grade>)
    private class Ue(val title: String, val courses: List<Course>)

    private fun clean(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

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
                    triggerReconnect { showNotes() }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    notesList.removeAllViews()
                    notesList.addView(TextView(this).apply {
                        text = "Impossible de charger les notes (réseau de l'école ?)\n${e.message}"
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
                val name = clean(p.substring(0, close)).replace(Regex("^C\\d+-\\d+\\s*-\\s*"), "")
                val rest = p.substring(close)
                val avg = avgRe.find(rest.substringBefore("panel-body"))?.groupValues?.get(1)?.trim()
                val grades = gradeRe.findAll(rest).map { g ->
                    Grade(g.groupValues[1].trim(), clean(g.groupValues[2]), clean(g.groupValues[3]).substringAfter(":").trim())
                }.toList()
                courses.add(Course(name, avg, grades))
            }
            val title = clean(m.groupValues[1])
                .replace(Regex("^Unit.*?Enseignement\\s*"), "UE ")
                .replace(Regex("\\s*\\(\\d{2}/\\d{2}/\\d{4}.*\\)$"), "")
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

        val topNotesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        topNotesRow.addView(TextView(this).apply {
            text = "Notes"
            setTextColor(Color.parseColor("#111827"))
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topNotesRow.addView(TextView(this).apply {
            text = "Actualiser"
            setTextColor(Color.parseColor("#111827"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#E5E7EB"))
            }
            setOnClickListener { showNotes() }
        })
        notesList.addView(topNotesRow)

        val allCourses = ues.flatMap { it.courses }
        val gradedCourses = allCourses.filter { it.grades.isNotEmpty() }
        val numericPairs = gradedCourses.mapNotNull { c -> parseGrade(c.avg)?.let { Pair(c.name, it) } }
        val numericAvgs = numericPairs.map { it.second }
        val globalAvg = if (numericAvgs.isNotEmpty()) numericAvgs.average() else 0.0
        val passedCount = numericAvgs.count { it >= 10.0 }
        val passRatio = if (allCourses.isNotEmpty()) passedCount.toFloat() / allCourses.size else 0f
        val passPercent = (passRatio * 100).toInt()

        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(22))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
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

        // ---- 3 cartes d'analyse rapide (Point fort, À surveiller, Évaluations)
        val sortedByAvg = numericPairs.sortedByDescending { it.second }
        val bestStr = sortedByAvg.firstOrNull()?.let { String.format(Locale.FRANCE, "%.1f • %s", it.second, it.first) } ?: "—"
        val worstStr = sortedByAvg.lastOrNull()?.let { String.format(Locale.FRANCE, "%.1f • %s", it.second, it.first) } ?: "—"
        val totalEval = gradedCourses.sumOf { it.grades.size }
        val evalStr = "$totalEval note${if (totalEval > 1) "s" else ""}"

        val insightsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        fun makeInsightCard(label: String, value: String, marginRight: Int): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = marginRight
                }
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(12).toFloat()
                }
                addView(TextView(this@MainActivity).apply {
                    text = label
                    setTextColor(Color.parseColor("#6B7280"))
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = value
                    setTextColor(Color.parseColor("#111827"))
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(4), 0, 0)
                })
            }
        }
        insightsRow.addView(makeInsightCard("Point fort", bestStr, dp(6)))
        insightsRow.addView(makeInsightCard("À surveiller", worstStr, dp(6)))
        insightsRow.addView(makeInsightCard("Évaluations", evalStr, 0))
        notesList.addView(insightsRow)

        var any = false
        for (ue in ues) {
            val graded = ue.courses.filter { it.grades.isNotEmpty() }
            if (graded.isEmpty()) continue
            any = true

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
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        container.addView(TextView(this).apply {
            text = "Enregistré automatiquement. Dès que ta session expire, l'application se reconnecte toute seule avec cette adresse."
            textSize = 13f
            setTextColor(Color.parseColor("#4B5563"))
            setPadding(0, 0, 0, dp(12))
        })
        val input = EditText(this).apply {
            hint = "prenom.nom@..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setText(prefs().getString("email", ""))
        }
        container.addView(input)

        val existingEmail = prefs().getString("email", null)
        AlertDialog.Builder(this)
            .setTitle("Ton e-mail d'école")
            .setView(container)
            .setCancelable(!existingEmail.isNullOrBlank())
            .setPositiveButton("Enregistrer") { _, _ ->
                val mail = input.text.toString().trim()
                if (mail.isNotEmpty()) {
                    prefs().edit().putString("email", mail).apply()
                    resetAutoLoginAttempts()
                    // Si c'est un changement d'adresse ou qu'aucune session n'est active, on lance la connexion auto
                    if (existingEmail != mail) {
                        triggerReconnect { showPlanning() }
                    } else {
                        showPlanning()
                    }
                }
            }
            .setNeutralButton("Reconnecter") { _, _ ->
                val mail = input.text.toString().trim()
                if (mail.isNotEmpty()) {
                    prefs().edit().putString("email", mail).apply()
                    triggerReconnect { showPlanning() }
                }
            }
            .apply {
                if (!existingEmail.isNullOrBlank()) {
                    setNegativeButton("Fermer", null)
                }
            }
            .show()
    }

    private fun autoLoginJs(email: String): String = """
        (function() {
          var emailVal = ${JSONObject.quote(email)};
          var attempts = 0;
          function tryFill() {
            var e = document.querySelector('input[type=email], input[name*=mail i], input[id*=mail i], input[name*=login i], input[type=text]');
            if (!e) {
              if (++attempts < 25) setTimeout(tryFill, 200);
              return;
            }
            e.focus();
            e.value = emailVal;
            e.dispatchEvent(new Event('input', {bubbles: true}));
            e.dispatchEvent(new Event('change', {bubbles: true}));
            var b = document.querySelector('button[type=submit], input[type=submit], form button');
            setTimeout(function() {
              if (b) b.click(); else if (e.form) e.form.submit();
            }, 120);
          }
          tryFill();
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
