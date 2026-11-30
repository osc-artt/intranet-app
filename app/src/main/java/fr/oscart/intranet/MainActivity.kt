package fr.oscart.intranet

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Html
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
    private lateinit var weekLabel: TextView
    private lateinit var list: LinearLayout

    private var loginTried = false
    private var afterLogin: (() -> Unit)? = null
    private lateinit var notes: LinearLayout
    private lateinit var notesList: LinearLayout
    private var weekOffset = 0

    private class Event(val debut: String, val fin: String, val titre: String, val details: String, val color: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // ---- WebView (connexion + notes)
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

        // ---- Vue planning native
        planning = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#f4f5f7"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(36), dp(8), dp(8))
            setBackgroundColor(Color.parseColor("#1b1f23"))
        }
        fun navBtn(t: String, delta: Int) = Button(this).apply {
            text = t
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { weekOffset = if (delta == 0) 0 else weekOffset + delta; loadWeek() }
        }
        weekLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { weekOffset = 0; loadWeek() }
        }
        nav.addView(navBtn("‹", -1))
        nav.addView(weekLabel)
        nav.addView(navBtn("›", 1))
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(list) }
        planning.addView(nav)
        planning.addView(scroll)

        // ---- Vue notes native
        notes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#f4f5f7"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val notesBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(12))
            setBackgroundColor(Color.parseColor("#1b1f23"))
        }
        notesBar.addView(TextView(this).apply {
            text = "Mes notes"
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })
        notesList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        notes.addView(notesBar)
        notes.addView(ScrollView(this).apply { addView(notesList) })

        content.addView(planning)
        content.addView(notes)
        content.addView(web)

        // ---- Barre du bas
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#1b1f23"))
        }
        fun tab(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { action() }
        }
        bar.addView(tab("Planning") { showPlanning() })
        bar.addView(tab("Notes") { showNotes() })
        bar.addView(tab("Mon mail") { askEmail() })

        root.addView(content)
        root.addView(bar)
        setContentView(root)

        if (prefs().getString("email", null) == null) askEmail() else showPlanning()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun prefs() = getSharedPreferences("intranet", MODE_PRIVATE)

    private fun showWeb(path: String) {
        planning.visibility = View.GONE
        notes.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.loadUrl(base + path)
    }

    private fun showPlanning() {
        web.visibility = View.GONE
        notes.visibility = View.GONE
        planning.visibility = View.VISIBLE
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
        val labelFmt = SimpleDateFormat("d MMM", Locale.FRENCH)
        val end = monday.clone() as Calendar
        end.add(Calendar.DAY_OF_MONTH, 5)
        weekLabel.text = "${labelFmt.format(monday.time)} – ${labelFmt.format(end.time)}"
        list.removeAllViews()
        list.addView(TextView(this).apply { text = "Chargement…"; setPadding(dp(8), dp(8), dp(8), dp(8)) })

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
                runOnUiThread { renderWeek(days) }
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
                        text = "Impossible de charger le planning (réseau de l'école ?)\n${e.message}"
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    })
                }
            }
        }.start()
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
                .replace("\r", "")
                .replace(Regex("<br\\s*/?>"), "\n")
                .replace(Regex("<[^>]+>"), "")
                .split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            val titre = (lines.firstOrNull() ?: o.optString("Type")).replace(Regex("\\s*\\(\\)\\s*$"), "")
            val details = lines.drop(1).joinToString("\n")
            val color = try { Color.parseColor(o.optString("BorderColor", "#FF4000")) } catch (e: Exception) { Color.parseColor("#FF4000") }
            out.add(Event(o.getString("Debut"), o.getString("Fin"), titre, details, color))
        }
        return out.sortedBy { it.debut }
    }

    private fun renderWeek(days: List<Pair<Calendar, List<Event>>>) {
        list.removeAllViews()
        val dayFmt = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH)
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
        for ((cal, events) in days) {
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            list.addView(TextView(this).apply {
                text = dayFmt.format(cal.time).replaceFirstChar { it.uppercase() } + if (key == todayKey) "  • aujourd'hui" else ""
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (key == todayKey) Color.parseColor("#FF4000") else Color.parseColor("#1b1f23"))
                setPadding(dp(4), dp(14), dp(4), dp(6))
            })
            if (events.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "Pas de cours"
                    setTextColor(Color.GRAY)
                    setPadding(dp(4), 0, dp(4), dp(4))
                })
            }
            for (e in events) list.addView(card(e))
        }
    }

    private fun card(e: Event): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), e.color)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
        }
        box.addView(TextView(this).apply {
            text = "${e.debut.substring(11, 16)} – ${e.fin.substring(11, 16)}"
            setTextColor(e.color)
            setTypeface(null, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = e.titre
            textSize = 16f
            setTextColor(Color.parseColor("#1b1f23"))
            setTypeface(null, Typeface.BOLD)
        })
        if (e.details.isNotEmpty()) box.addView(TextView(this).apply {
            text = e.details
            setTextColor(Color.DKGRAY)
        })
        return box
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
        notesList.removeAllViews()
        notesList.addView(TextView(this).apply { text = "Chargement…"; setPadding(dp(8), dp(8), dp(8), dp(8)) })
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
                        text = "Impossible de charger les notes (réseau de l'école ?)\n${e.message}"
                        setPadding(dp(8), dp(8), dp(8), dp(8))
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

    private fun gradeColor(note: String): Int {
        val v = note.substringBefore("/").replace(',', '.').toDoubleOrNull() ?: return Color.parseColor("#1b1f23")
        return when {
            v >= 14 -> Color.parseColor("#2e7d32")
            v >= 10 -> Color.parseColor("#1b1f23")
            else -> Color.parseColor("#c62828")
        }
    }

    private fun renderNotes(ues: List<Ue>) {
        notesList.removeAllViews()
        var any = false
        for (ue in ues) {
            val graded = ue.courses.filter { it.grades.isNotEmpty() }
            if (graded.isEmpty()) continue
            any = true
            notesList.addView(TextView(this).apply {
                text = ue.title
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#FF4000"))
                setPadding(dp(4), dp(14), dp(4), dp(6))
            })
            for (c in graded) {
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(1), Color.parseColor("#dddddd"))
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(8) }
                }
                val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                head.addView(TextView(this).apply {
                    text = c.name
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#1b1f23"))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (c.avg != null) head.addView(TextView(this).apply {
                    text = c.avg
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(gradeColor(c.avg))
                })
                box.addView(head)
                for (g in c.grades) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(4), 0, 0)
                    }
                    row.addView(TextView(this).apply {
                        text = g.label + if (g.weight.isNotEmpty()) "  (coef ${g.weight})" else ""
                        setTextColor(Color.DKGRAY)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    row.addView(TextView(this).apply {
                        text = g.note
                        setTextColor(gradeColor(g.note))
                    })
                    box.addView(row)
                }
                notesList.addView(box)
            }
            val empty = ue.courses.filter { it.grades.isEmpty() }.map { it.name }
            if (empty.isNotEmpty()) notesList.addView(TextView(this).apply {
                text = "Pas encore de note : " + empty.joinToString(", ")
                textSize = 12f
                setTextColor(Color.GRAY)
                setPadding(dp(4), 0, dp(4), dp(4))
            })
        }
        if (!any) notesList.addView(TextView(this).apply {
            text = "Aucune note pour l'instant."
            setPadding(dp(8), dp(8), dp(8), dp(8))
        })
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
