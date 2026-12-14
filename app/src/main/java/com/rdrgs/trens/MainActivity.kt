package com.rdrgs.trens

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private const val BASE = "https://api.trensrj.com.br"

class MainActivity : Activity() {
    private class Station(val id: String, val name: String, val slug: String)
    private data class SavedTrajeto(var name: String, val origin: String, val dest: String)

    private var stations = emptyList<Station>()
    private var resumed = false
    private var isWatch = false
    private var nextSeq = 0
    private var planSeq = 0
    private val prefs by lazy { getSharedPreferences("trens", MODE_PRIVATE) }

    private lateinit var origin: AutoCompleteTextView
    private lateinit var dest: AutoCompleteTextView
    private lateinit var date: EditText
    private lateinit var time: EditText
    private lateinit var nextBox: LinearLayout
    private lateinit var planBox: LinearLayout
    private lateinit var savedTrajetosScroll: HorizontalScrollView
    private lateinit var savedChipsBox: LinearLayout
    private lateinit var btnManageTrajetos: Button

    private val savedTrajetos = mutableListOf<SavedTrajeto>()

    // ---------- UI helpers ----------
    private fun now(fmt: String) = SimpleDateFormat(fmt, Locale.US).format(Date())

    private fun label(
        s: String,
        color: Int = 0xFFEEEEEE.toInt(),
        size: Float = 14f,
        bold: Boolean = false,
        topPaddingDp: Int = 0
    ): TextView = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
        if (topPaddingDp > 0) setPadding(0, (topPaddingDp * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun labelSubheadBold(s: String): TextView = label(s, size = 15f, bold = true)
    private fun labelSubhead(s: String): TextView = label(s, color = 0xFFAAAAAA.toInt(), size = 15f)
    private fun labelEta(s: String): TextView = label(s, color = 0xFFFBBF24.toInt(), size = if (isWatch) 30f else 38f, bold = true, topPaddingDp = 4)
    private fun labelBodyItem(s: String): TextView = label(s, color = 0xFFAAAAAA.toInt(), topPaddingDp = 6)
    private fun labelLegItem(s: String): TextView = label(s, topPaddingDp = 4)
    private fun labelWarning(s: String): TextView = label(s, color = 0xFFFDE68A.toInt(), topPaddingDp = 4)
    private fun labelUnavailable(s: String): TextView = label(s, color = 0xFFF87171.toInt())
    private fun labelCaption(): TextView = label("Escolha estações válidas da lista.", color = 0xFFAAAAAA.toInt())

    private fun borderlessBtn(txt: String, onClick: () -> Unit): Button =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = txt
            setTextColor(0xFFAAAAAA.toInt())
            textSize = 12f
            minWidth = 0
            minHeight = 0
            val p8 = (8 * resources.displayMetrics.density).toInt()
            val p4 = (4 * resources.displayMetrics.density).toInt()
            setPadding(p8, p4, p8, p4)
            setOnClickListener { onClick() }
        }

    private fun setupStationField(field: AutoCompleteTextView, isOrigin: Boolean) {
        if (isWatch) {
            field.inputType = android.text.InputType.TYPE_NULL
            field.isFocusable = false
            field.isFocusableInTouchMode = false
            field.isCursorVisible = false
            field.setOnClickListener { openStationPicker(isOrigin) }
        } else {
            field.onItemClickListener = AdapterView.OnItemClickListener { _, _, _, _ ->
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(
                    field.windowToken,
                    0
                )
                field.clearFocus()
                refreshAll()
            }
        }
    }

    private fun openStationPicker(isOrigin: Boolean) {
        if (stations.isEmpty()) return
        val req = if (isOrigin) 1 else 2
        val field = if (isOrigin) origin else dest
        val title = if (isOrigin) "Origem" else "Destino"
        val i = android.content.Intent(this, StationPickerActivity::class.java)
            .putExtra("title", title)
            .putExtra("selected", field.text.toString())
            .putStringArrayListExtra("stations", ArrayList(stations.map { it.name }))
        @Suppress("DEPRECATION")
        startActivityForResult(i, req)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val name = data?.getStringExtra("station") ?: return
        when (requestCode) {
            1 -> origin.setText(name, false)
            2 -> dest.setText(name, false)
            else -> return
        }
        resumed = false
        refreshAll()
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).ifBlank { null }

    private fun color(hex: String?): Int? =
        hex?.let { runCatching { android.graphics.Color.parseColor("#$it") }.getOrNull() }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        origin = findViewById(R.id.origin)
        dest = findViewById(R.id.dest)
        date = findViewById(R.id.date)
        time = findViewById(R.id.time)
        nextBox = findViewById(R.id.nextBox)
        planBox = findViewById(R.id.planBox)
        savedTrajetosScroll = findViewById(R.id.savedTrajetosScroll)
        savedChipsBox = findViewById(R.id.savedChipsBox)
        btnManageTrajetos = findViewById(R.id.btnManageTrajetos)

        val btnInvert = findViewById<Button>(R.id.btnInvert)
        val btnRefresh = findViewById<Button>(R.id.btnRefresh)
        val btnPlan = findViewById<Button>(R.id.btnPlan)
        val btnSaveTrajeto = findViewById<Button>(R.id.btnSaveTrajeto)
        val root = findViewById<android.widget.ScrollView>(R.id.root)

        val cfg = resources.configuration
        isWatch = (cfg.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
            android.content.res.Configuration.UI_MODE_TYPE_WATCH
        val isRound = cfg.isScreenRound
        val dm = resources.displayMetrics
        val d = dm.density

        if (isWatch || isRound) {
            findViewById<TextView>(R.id.header).gravity = android.view.Gravity.CENTER_HORIZONTAL
            val p12 = (12 * d).toInt()
            for (id in intArrayOf(R.id.cardTrajeto, R.id.nextBox, R.id.cardPlan)) {
                findViewById<View>(id).setPadding(p12, p12, p12, p12)
            }
            findViewById<LinearLayout>(R.id.dateTimeRow).orientation = LinearLayout.VERTICAL
            val p8 = (8 * d).toInt()
            date.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = p8 }
            time.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            val invSize = (38 * d).toInt()
            btnInvert.layoutParams = (btnInvert.layoutParams as LinearLayout.LayoutParams).apply {
                width = invSize
                height = invSize
                marginStart = (6 * d).toInt()
            }
        }

        origin.setText(prefs.getString("o", "Queimados")!!, false)
        dest.setText(prefs.getString("d", "Edson Passos")!!, false)
        date.setText(now("yyyy-MM-dd"))
        time.setText(now("HH:mm"))

        setupStationField(origin, true)
        setupStationField(dest, false)

        btnInvert.setOnClickListener { invert(); refreshAll() }
        btnRefresh.setOnClickListener { refreshNext() }
        btnPlan.setOnClickListener { refreshPlan() }
        btnSaveTrajeto.setOnClickListener { saveCurrentTrajeto() }
        btnManageTrajetos.setOnClickListener { showManageDialog() }

        root.setOnGenericMotionListener { v, ev ->
            if (ev.action == android.view.MotionEvent.ACTION_SCROLL &&
                ev.isFromSource(android.view.InputDevice.SOURCE_ROTARY_ENCODER)
            ) {
                val delta = -ev.getAxisValue(android.view.MotionEvent.AXIS_SCROLL) * (48 * d)
                v.scrollBy(0, delta.toInt())
                true
            } else false
        }
        root.requestFocus()

        val baseH = if (isRound) (dm.widthPixels * 0.035f).toInt() else if (isWatch) (8 * d).toInt() else (12 * d).toInt()
        val baseTop = if (isRound) (dm.heightPixels * 0.08f).toInt() else if (isWatch) (8 * d).toInt() else (12 * d).toInt()
        val baseBot = if (isRound) (dm.heightPixels * 0.16f).toInt() else if (isWatch) (16 * d).toInt() else (12 * d).toInt()
        root.setPadding(baseH, baseTop, baseH, baseBot)

        if (isWatch || isRound) {
            val content = root.getChildAt(0) as android.view.ViewGroup
            fun scaleView(v: View, topInRoot: Float) {
                if (v.visibility != View.VISIBLE) return
                val vh = v.height.toFloat()
                val cy = root.height * 0.5f
                if (vh <= 0f || cy <= 0f) return
                val centerY = topInRoot + vh * 0.5f - root.scrollY
                val signed = ((centerY - cy) / cy).coerceIn(-1f, 1f)
                val t = kotlin.math.abs(signed)
                val scale = 1f - 0.28f * t * t
                v.pivotX = v.width * 0.5f
                v.pivotY = vh * (0.5f - 0.45f * signed)
                v.scaleX = scale
                v.scaleY = scale
                v.alpha = 1f - 0.45f * t * t
            }
            fun applyFisheye() {
                val base = content.top.toFloat()
                for (i in 0 until content.childCount) {
                    val child = content.getChildAt(i)
                    if (child === planBox) {
                        val pTop = base + child.top
                        for (j in 0 until planBox.childCount) {
                            val card = planBox.getChildAt(j)
                            scaleView(card, pTop + card.top)
                        }
                    } else {
                        scaleView(child, base + child.top)
                    }
                }
            }
            root.viewTreeObserver.addOnScrollChangedListener { applyFisheye() }
            content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyFisheye() }
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { v, wi ->
                val bars = wi.getInsets(android.view.WindowInsets.Type.systemBars())
                v.setPadding(baseH + bars.left, baseTop + bars.top, baseH + bars.right, baseBot + bars.bottom)
                wi
            }
        } else {
            @Suppress("DEPRECATION")
            root.setOnApplyWindowInsetsListener { v, wi ->
                v.setPadding(
                    baseH + wi.systemWindowInsetLeft,
                    baseTop + wi.systemWindowInsetTop,
                    baseH + wi.systemWindowInsetRight,
                    baseBot + wi.systemWindowInsetBottom
                )
                wi
            }
        }

        loadSavedTrajetos()
        updateSavedChipsUI()
        loadStations()
    }

    override fun onResume() {
        super.onResume()
        // reopening the app refreshes the live departures (first launch is handled by loadStations)
        if (resumed && stations.isNotEmpty()) refreshNext()
        resumed = true
    }

    // ---------- saved trajetos ----------
    private fun loadSavedTrajetos() {
        savedTrajetos.clear()
        val jsonStr = prefs.getString("saved_trajetos_list", null) ?: return
        runCatching {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                savedTrajetos.add(
                    SavedTrajeto(
                        obj.getString("name"),
                        obj.getString("origin"),
                        obj.getString("dest")
                    )
                )
            }
        }
    }

    private fun saveSavedTrajetos() {
        val arr = JSONArray()
        for ((name, origin, dest) in savedTrajetos) {
            val obj = JSONObject()
                .put("name", name)
                .put("origin", origin)
                .put("dest", dest)
            arr.put(obj)
        }
        prefs.edit().putString("saved_trajetos_list", arr.toString()).apply()
    }

    private fun updateSavedChipsUI() {
        savedChipsBox.removeAllViews()
        if (savedTrajetos.isEmpty()) {
            savedTrajetosScroll.visibility = View.GONE
            btnManageTrajetos.visibility = View.GONE
            return
        }
        savedTrajetosScroll.visibility = View.VISIBLE
        btnManageTrajetos.visibility = View.VISIBLE

        for (item in savedTrajetos) {
            val chip = TextView(this).apply {
                text = item.name
                textSize = 13f
                setTextColor(0xFFEEEEEE.toInt())
                setBackgroundResource(R.drawable.bg_chip)
                val p12 = (12 * resources.displayMetrics.density).toInt()
                val p6 = (6 * resources.displayMetrics.density).toInt()
                setPadding(p12, p6, p12, p6)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = p6 }
                setOnClickListener {
                    origin.setText(item.origin, false)
                    dest.setText(item.dest, false)
                    refreshAll()
                }
                setOnLongClickListener {
                    showManageDialog()
                    true
                }
            }
            savedChipsBox.addView(chip)
        }
    }

    private fun saveCurrentTrajeto() {
        val o = origin.text.toString().trim()
        val d = dest.text.toString().trim()
        if (o.isEmpty() || d.isEmpty()) return

        val defaultName = "$o → $d"
        val existing = savedTrajetos.firstOrNull {
            it.origin.equals(o, ignoreCase = true) && it.dest.equals(d, ignoreCase = true)
        }
        if (existing != null) {
            Toast.makeText(this, "Trajeto salvo!", Toast.LENGTH_SHORT).show()
            return
        }

        savedTrajetos.add(SavedTrajeto(defaultName, o, d))
        saveSavedTrajetos()
        updateSavedChipsUI()
        Toast.makeText(this, "Trajeto salvo!", Toast.LENGTH_SHORT).show()
    }

    private fun showManageDialog() {
        if (savedTrajetos.isEmpty()) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(container) }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Organizar Trajetos")
            .setView(scroll)
            .setPositiveButton("Fechar", null)
            .create()

        fun rebuildDialogItems() {
            container.removeAllViews()
            if (savedTrajetos.isEmpty()) {
                dialog.dismiss()
                updateSavedChipsUI()
                return
            }
            for (i in savedTrajetos.indices) {
                val item = savedTrajetos[i]
                val row = LinearLayout(this).apply {
                    orientation = if (isWatch) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = if (isWatch) android.view.Gravity.START else android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, 8, 0, 8)
                }

                val titleTv = TextView(this).apply {
                    text = item.name
                    textSize = 14f
                    layoutParams = if (isWatch) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    } else {
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                }
                row.addView(titleTv)

                val btns = if (isWatch) LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }.also { row.addView(it) } else row

                if (i > 0) {
                    btns.addView(borderlessBtn("▲") {
                        val temp = savedTrajetos[i]
                        savedTrajetos[i] = savedTrajetos[i - 1]
                        savedTrajetos[i - 1] = temp
                        saveSavedTrajetos()
                        updateSavedChipsUI()
                        rebuildDialogItems()
                    })
                }

                if (i < savedTrajetos.lastIndex) {
                    btns.addView(borderlessBtn("▼") {
                        val temp = savedTrajetos[i]
                        savedTrajetos[i] = savedTrajetos[i + 1]
                        savedTrajetos[i + 1] = temp
                        saveSavedTrajetos()
                        updateSavedChipsUI()
                        rebuildDialogItems()
                    })
                }

                btns.addView(borderlessBtn("✏") {
                    val input = EditText(this@MainActivity).apply { setText(item.name) }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Nome do Trajeto")
                        .setView(input)
                        .setPositiveButton("Renomear") { _, _ ->
                            val newName = input.text.toString().trim()
                            if (newName.isNotEmpty()) {
                                item.name = newName
                                saveSavedTrajetos()
                                updateSavedChipsUI()
                                rebuildDialogItems()
                            }
                        }
                        .setNegativeButton("Fechar", null)
                        .show()
                })

                btns.addView(borderlessBtn("✕") {
                    savedTrajetos.removeAt(i)
                    saveSavedTrajetos()
                    updateSavedChipsUI()
                    rebuildDialogItems()
                })

                container.addView(row)
            }
        }

        rebuildDialogItems()
        dialog.show()
    }

    // ---------- networking ----------
    private fun <T> bg(work: () -> T, done: (Result<T>) -> Unit) {
        thread {
            val r = runCatching(work)
            runOnUiThread { done(r) }
        }
    }

    private fun http(url: String, body: String? = null): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("accept", "*/*")
            c.setRequestProperty("cache-control", "no-cache")
            c.setRequestProperty("origin", "https://trensrj.com.br")
            c.setRequestProperty("referer", "https://trensrj.com.br/")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("content-type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            return code to stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally {
            c.disconnect()
        }
    }

    private fun api(path: String, body: String? = null): JSONObject {
        val (code, txt) = http(BASE + path, body)
        return try {
            JSONObject(txt)
        } catch (_: Exception) {
            error("HTTP $code ${txt.take(120)}")
        }
    }

    private fun showError(box: LinearLayout, e: Throwable) {
        box.removeAllViews()
        box.addView(labelUnavailable("Erro: ${e.message.orEmpty()}"))
    }

    // ---------- stations (fetched once, cached forever) ----------
    private fun loadStations() {
        val cached = prefs.getString("stations", null)
        if (cached != null) {
            runCatching { applyStations(cached) }.onSuccess { return }
            prefs.edit().remove("stations").apply() // corrupted cache: fetch again
        }
        nextBox.addView(label("Carregando estações…"))
        bg({
            val (code, txt) = http("$BASE/stations")
            if (code !in 200..299) error("HTTP $code")
            JSONArray(txt) // validates before caching
            txt
        }) { r ->
            r.onSuccess {
                prefs.edit().putString("stations", it).apply()
                applyStations(it)
            }.onFailure { showError(nextBox, it) }
        }
    }

    private fun applyStations(json: String) {
        val arr = JSONArray(json)
        stations = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Station(o.getString("id"), o.getString("name"), o.getString("slug"))
        }
        if (!isWatch) {
            val names = stations.map { it.name }
            for (v in listOf(origin, dest)) {
                v.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names))
            }
        }
        refreshAll()
    }

    private fun slug(s: String): String {
        val norm = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(norm.length)
        var lastWasDash = true
        for (i in norm.indices) {
            val ch = norm[i]
            if (ch.code in 0x0300..0x036F) continue
            val c = ch.lowercaseChar()
            if (c in 'a'..'z' || c in '0'..'9') {
                sb.append(c)
                lastWasDash = false
            } else if (!lastWasDash) {
                sb.append('-')
                lastWasDash = true
            }
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == '-') sb.deleteCharAt(sb.length - 1)
        return sb.toString()
    }

    private fun station(text: String): Station? {
        val s = slug(text)
        return stations.firstOrNull { it.slug == s || slug(it.name) == s }
    }

    // ---------- actions ----------
    private fun invert() {
        val t = origin.text.toString()
        origin.setText(dest.text.toString(), false)
        dest.setText(t, false)
    }

    private fun refreshAll() {
        date.setText(now("yyyy-MM-dd"))
        time.setText(now("HH:mm"))
        refreshNext()
        refreshPlan()
    }

    private fun refreshNext() {
        val my = ++nextSeq
        val o = station(origin.text.toString())
        val d = station(dest.text.toString())
        nextBox.removeAllViews()
        if (o == null || d == null) {
            nextBox.addView(labelCaption())
            return
        }
        prefs.edit().putString("o", o.name).putString("d", d.name).apply()
        nextBox.addView(label("Buscando…"))
        bg({ api("/trips/next?originId=${o.id}&destinationId=${d.id}") }) { r ->
            if (my != nextSeq) return@bg
            r.onSuccess { renderNext(it) }.onFailure { showError(nextBox, it) }
        }
    }

    private fun refreshPlan() {
        val my = ++planSeq
        val o = station(origin.text.toString())
        val d = station(dest.text.toString())
        planBox.removeAllViews()
        if (o == null || d == null) return
        planBox.addView(label("Buscando…"))
        val body = JSONObject()
            .put("originSlug", o.slug)
            .put("destinationSlug", d.slug)
            .put("date", date.text.toString().trim())
            .put("time", time.text.toString().trim())
            .toString()
        bg({ api("/trips/plan", body) }) { r ->
            if (my != planSeq) return@bg
            r.onSuccess { renderPlan(it) }.onFailure { showError(planBox, it) }
        }
    }

    // ---------- rendering ----------
    private fun renderNext(j: JSONObject) {
        nextBox.removeAllViews()
        if (j.has("error")) { // e.g. NO_SERVICE
            nextBox.addView(labelUnavailable(j.str("message") ?: "Sem dados em tempo real no momento."))
            return
        }
        val deps = j.optJSONArray("departures")
        if (j.optBoolean("noService") || deps == null || deps.length() == 0) {
            nextBox.addView(labelUnavailable("Sem trens previstos no momento."))
            return
        }
        val lineHeader = labelSubheadBold("${j.str("lineName")} → ${j.str("directionLabel")}").apply {
            color(j.str("lineColor"))?.let { setTextColor(it) }
        }
        nextBox.addView(lineHeader)

        for (i in 0 until deps.length()) {
            val d = deps.getJSONObject(i)
            val m = d.optInt("minutesUntil", -1)
            val eta = when {
                m < 0 -> ""
                m == 0 -> "agora"
                else -> "em $m min"
            }
            val conf = d.str("confidence")
            val p1 = d.str("departureTime")
            val p2 = d.str("trainCode")
            val p3 = d.str("trainType")
            val p4 = d.str("platformLabel")?.let { "plataforma $it" }
            val p5 = if (conf == "live") "ao vivo" else conf
            val parts = buildString {
                for (p in arrayOf(p1, p2, p3, p4, p5)) {
                    if (!p.isNullOrEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append(p)
                    }
                }
            }
            if (i == 0) {
                nextBox.addView(labelEta(eta))
                nextBox.addView(labelSubhead(parts))
            } else {
                nextBox.addView(labelBodyItem("$eta · $parts"))
            }
        }
        val t = j.opt("transferStation")
        if (t != null && t != JSONObject.NULL) {
            val name = if (t is JSONObject) t.optString("name", t.toString()) else t.toString()
            val next = j.str("nextLineName")?.let { " → linha $it" }.orEmpty()
            val p10 = (10 * resources.displayMetrics.density).toInt()
            val transferBox = TextView(this).apply {
                text = "Baldeação em $name$next"
                textSize = 14f
                setTextColor(0xFFEEEEEE.toInt())
                setTypeface(null, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_transfer_box)
                setPadding(p10, p10, p10, p10)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = p10 }
            }
            nextBox.addView(transferBox)
        }
    }

    private fun renderPlan(j: JSONObject) {
        planBox.removeAllViews()
        if (j.has("error")) {
            planBox.addView(labelUnavailable(j.str("message") ?: j.optString("error")))
            return
        }
        val opts = j.optJSONArray("options")
        if (opts == null || opts.length() == 0) {
            planBox.addView(label("Nenhuma viagem encontrada."))
            return
        }
        for (i in 0 until opts.length()) {
            val x = opts.getJSONObject(i)
            val card = layoutInflater.inflate(R.layout.item_plan_card, planBox, false)
            if (isWatch) {
                val p12 = (12 * resources.displayMetrics.density).toInt()
                card.setPadding(p12, p12, p12, p12)
            }
            val tvCardTitle = card.findViewById<TextView>(R.id.tvCardTitle)
            if (isWatch) tvCardTitle.textSize = 16f
            val legsBox = card.findViewById<LinearLayout>(R.id.legsBox)
            val tvLastTrip = card.findViewById<TextView>(R.id.tvLastTrip)
            val warningsBox = card.findViewById<LinearLayout>(R.id.warningsBox)

            tvCardTitle.text = "${x.getString("departureTime")} → ${x.getString("arrivalTime")}   ${x.getInt("totalDurationMin")} min"

            val legs = x.getJSONArray("legs")
            for (k in 0 until legs.length()) {
                val l = legs.getJSONObject(k)
                val line = l.getJSONObject("line")
                val txt = "${line.getString("shortName")}: " +
                        "${l.getJSONObject("fromStation").getString("name")} ${l.getString("departureTime")} → " +
                        "${l.getJSONObject("toStation").getString("name")} ${l.getString("arrivalTime")} · " +
                        "${l.getInt("stopsCount")} paradas"
                legsBox.addView(labelLegItem(txt).apply {
                    color(line.getString("color"))?.let { setTextColor(it) }
                })
            }
            if (x.optBoolean("isLastTripOfDay")) {
                tvLastTrip.visibility = View.VISIBLE
            }
            x.optJSONArray("warnings")?.let { w ->
                for (n in 0 until w.length()) {
                    warningsBox.addView(labelWarning("⚠ " + w.optString(n)))
                }
            }
            planBox.addView(card)
        }
    }
}
