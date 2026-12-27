package com.marsa.lowerthird

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.ActivityInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors

private val BG = Color.parseColor("#101216")
private val PANEL = Color.parseColor("#1b1f27")
private val ACCENT = Color.parseColor("#2f6fed")
private val LIVE = Color.parseColor("#e5383b")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val net = Executors.newSingleThreadExecutor()
    private var layers = JSONArray()
    private lateinit var box: LinearLayout
    private lateinit var root: LinearLayout
    private var onBack: (() -> Unit)? = null
    private val cloud get() = prefs.getBoolean("cloud", false)
    private val address get() = prefs.getString("url", "https://lowerthird.marsa9.com")!!

    private val types = listOf("lt" to "Lower third", "ticker" to "Ticker", "text" to "Teks", "clock" to "Jam", "html" to "HTML (lanjutan)")
    private val swatches = listOf("#0a7d4f", "#c62828", "#1565c0", "#f9a825", "#6a1b9a", "#000000", "#ffffff")

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            prefs.edit().putString("crash", e.stackTraceToString()).commit()
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        prefs.getString("crash", null)?.let { error ->
            prefs.edit().remove("crash").commit()
            setContentView(ScrollView(this).apply {
                addView(TextView(context).apply { text = error; setTextIsSelectable(true); setPadding(32, 96, 32, 32) })
            })
            return
        }
        layers = JSONArray(prefs.getString("layers", "[]"))
        server()
        home()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { onBack?.invoke() ?: finish() }

    private fun server() {
        val intent = Intent(this, ServerService::class.java)
        if (cloud) stopService(intent)
        else if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun all() = (0 until layers.length()).map { layers.getJSONObject(it) }

    // ---------- komponen UI ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(8).toFloat() }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row(parent: LinearLayout = box) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }.also { parent.addView(it) }

    private fun button(s: String, parent: LinearLayout = box, color: Int = PANEL, action: () -> Unit): Button {
        val b = Button(this).apply {
            text = s; isAllCaps = false; setTextColor(Color.WHITE); background = shape(color); stateListAnimator = null
            minWidth = 0; minimumWidth = 0
            setOnClickListener { action() }
        }
        val horizontal = parent.orientation == LinearLayout.HORIZONTAL
        parent.addView(b, LinearLayout.LayoutParams(if (horizontal) 0 else -1, dp(46), if (horizontal) 1f else 0f)
            .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        return b
    }

    private fun label(s: String, parent: LinearLayout = box): TextView = TextView(this).apply {
        text = s; setTextColor(Color.LTGRAY); setPadding(dp(4), dp(10), dp(4), dp(2))
    }.also { parent.addView(it) }

    private fun field(value: String, parent: LinearLayout = box, lines: Int = 1, changed: (String) -> Unit = {}): EditText {
        val e = EditText(this).apply {
            setText(value); setTextColor(Color.WHITE)
            if (lines > 1) minLines = lines else setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { changed(s.toString()) }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        parent.addView(e, LinearLayout.LayoutParams(-1, -2))
        return e
    }

    // Susunan layar: judul, monitor tetap di atas, isi yang bisa digulir, bar bawah
    private fun screen(title: String, preview: Preview?): LinearLayout {
        root = column().apply { setBackgroundColor(BG); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        label(title, root).apply { textSize = 18f; setTextColor(Color.WHITE) }
        if (preview != null) root.addView(preview)
        val tabs = column(); tabs.tag = "tabs"; root.addView(tabs)
        box = column()
        root.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = LinearLayout(this); root.addView(footer)
        setContentView(root)
        return footer
    }

    // ---------- dashboard ----------
    private fun home() {
        onBack = null
        val monitor = Preview(this, { all().filter { it.optBoolean("show") } })
        val footer = screen(if (cloud) "● CONSOLE  |  CLOUD" else "● CONSOLE  |  LOKAL", monitor)
        val urls = if (cloud) listOf(address) else NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }.filter { !it.isLoopbackAddress && it.address.size == 4 }
            .map { "http://${it.hostAddress}:${prefs.getInt("port", 8080)}" }
        val url = urls.joinToString("\n").ifEmpty { "Belum tersambung Wi-Fi / hotspot" }
        label("URL OBS (ketuk untuk salin)\n$url").setOnClickListener {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", urls.firstOrNull() ?: ""))
            toast("Disalin")
        }
        if (!cloud) label("Server: memeriksa...").let { t -> t.postDelayed({ t.text = "Server: ${LocalServer.status}" }, 700) }
        label("LAYER (yang paling bawah tampil paling depan)")
        all().forEachIndexed { i, l ->
            val r = row()
            button(l.getString("name"), r) { edit(i, JSONObject(l.toString())) }
            val on = l.getBoolean("show")
            button(if (on) "ON AIR" else "OFF", r, if (on) LIVE else Color.DKGRAY) { l.put("show", !on); commit(); home() }
                .layoutParams = LinearLayout.LayoutParams(dp(90), dp(46))
        }
        button("+ Layer", footer, ACCENT) {
            AlertDialog.Builder(this).setItems(types.map { it.second }.toTypedArray()) { _, i -> edit(-1, fresh(types[i].first)) }.show()
        }
        button("Clear", footer, LIVE) { all().forEach { it.put("show", false) }; commit(); home() }
        button("Setting", footer) { settings() }
    }

    private fun fresh(type: String) = JSONObject()
        .put("id", System.currentTimeMillis().toString()).put("type", type)
        .put("name", types.first { it.first == type }.second).put("show", false)
        .put("pos", if (type == "clock") "tr" else "bl").put("x", 4).put("y", if (type == "ticker") 0 else 8)
        .put("text", "").put("title", "").put("bg", "#0a7d4f").put("fg", "#ffffff").put("size", 48)
        .put("speed", 120).put("w", 40).put("h", 30).put("code", "").put("dur", 0).put("every", 0)

    // ---------- editor desain ----------
    private fun edit(index: Int, l: JSONObject) {
        onBack = { home() }
        val type = l.getString("type")
        val preview = Preview(this, { listOf(l) }, l)
        val footer = screen("Desain: ${l.getString("name")}  (seret di monitor)", preview)
        val tabBar = row(root.findViewWithTag("tabs"))
        val buttons = mutableListOf<Button>()
        var tab = 0
        var render: () -> Unit = {}

        fun set(k: String, v: Any) { l.put(k, v); preview.invalidate() }
        fun input(title: String, k: String, lines: Int = 1) { label(title); field(l.optString(k), box, lines) { set(k, it) } }
        fun slider(title: String, k: String, min: Int, max: Int, def: Int = 0) {
            val t = label("$title: ${l.optInt(k, def)}")
            box.addView(SeekBar(this).apply {
                this.max = max - min; progress = l.optInt(k, def) - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                        if (user) { set(k, p + min); t.text = "$title: ${p + min}" }
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        fun palette(title: String, k: String) {
            label(title)
            val r = row()
            for (c in swatches) button("", r, Color.parseColor(c)) { set(k, c) }
            button("#", r) {
                val input = EditText(this).apply { setText(l.optString(k).ifEmpty { "#" }) }
                AlertDialog.Builder(this).setTitle("Kode warna, contoh #ff8800").setView(input)
                    .setPositiveButton("Pakai") { _, _ ->
                        val c = input.text.toString().trim()
                        if (c.matches(Regex("#[0-9a-fA-F]{6}"))) set(k, c) else toast("Kode warna tidak valid")
                    }.show()
            }
        }
        fun choice(title: String, k: String, def: String, options: List<Pair<String, String>>) {
            label(title)
            val r = row()
            for ((value, name) in options) button(name, r, if (l.optString(k, def) == value) ACCENT else PANEL) { set(k, value); render() }
        }
        fun toggle(title: String, k: String, def: Boolean) = box.addView(Switch(this).apply {
            text = title; setTextColor(Color.WHITE); isChecked = l.optBoolean(k, def)
            setOnCheckedChangeListener { _, on -> set(k, on) }
        })

        render = {
            box.removeAllViews()
            buttons.forEachIndexed { i, b -> b.background = shape(if (i == tab) ACCENT else PANEL) }
            when (tab) {
                0 -> {
                    input("Nama layer", "name")
                    if (type == "lt" || type == "ticker" || type == "text") input("Teks", "text")
                    if (type == "lt") input("Jabatan / keterangan", "title")
                    if (type == "html") input("Kode HTML", "code", 8)
                }
                1 -> if (type == "html") {
                    slider("Lebar (%)", "w", 5, 100); slider("Tinggi (%)", "h", 5, 100)
                } else {
                    choice("Font", "font", "sans", listOf("sans" to "Sans", "serif" to "Serif", "mono" to "Mono", "cond" to "Ramping"))
                    slider("Ukuran huruf", "size", 16, 200)
                    toggle("Huruf tebal", "bold", type == "lt")
                    toggle("Bayangan huruf", "shadow", false)
                    palette("Warna latar", "bg")
                    slider("Kepekatan latar (%)", "alpha", 0, 100, 100)
                    palette("Warna huruf", "fg")
                    if (type != "ticker") {
                        slider("Sudut membulat", "radius", 0, 80)
                        palette("Garis aksen kiri", "accent")
                        button("Hapus garis aksen") { set("accent", "") }
                    }
                    if (type == "lt") { palette("Latar keterangan", "subbg"); palette("Huruf keterangan", "subfg") }
                    if (type == "ticker") slider("Kecepatan", "speed", 20, 500)
                }
                2 -> {
                    label("Posisi cepat")
                    for (keys in listOf(listOf("tl" to "↖", "tc" to "↑", "tr" to "↗"), listOf("ml" to "←", "mc" to "●", "mr" to "→"), listOf("bl" to "↙", "bc" to "↓", "br" to "↘"))) {
                        val r = row()
                        for ((p, icon) in keys) button(icon, r, if (l.getString("pos") == p) ACCENT else PANEL) {
                            set("pos", p); set("x", if (p[1] == 'c') 0 else 4); set("y", if (p[0] == 'm') 0 else 8); render()
                        }
                    }
                    slider("Geser samping (%)", "x", 0, 100); slider("Geser atas/bawah (%)", "y", 0, 100)
                }
                else -> {
                    choice("Animasi masuk", "anim", "slide", listOf("slide" to "Geser", "up" to "Naik", "fade" to "Pudar", "zoom" to "Zoom"))
                    slider("Lama tampil, detik (0 = terus)", "dur", 0, 120)
                    slider("Muncul lagi setelah, detik (0 = sekali)", "every", 0, 600)
                }
            }
            Unit
        }
        listOf("Isi", "Gaya", "Posisi", "Gerak").forEachIndexed { i, name -> buttons.add(button(name, tabBar) { tab = i; render() }) }
        render()

        fun done() { if (index < 0) layers.put(l) else layers.put(index, l); commit(); home() }
        button("Simpan", footer) { done() }
        button("Tayangkan", footer, LIVE) { l.put("show", true); done() }
        if (index >= 0) button("Lainnya", footer) {
            AlertDialog.Builder(this).setItems(arrayOf("Duplikat", "Bawa ke depan", "Hapus")) { _, which ->
                when (which) {
                    0 -> layers.put(JSONObject(l.toString()).put("id", System.currentTimeMillis().toString())
                        .put("name", l.getString("name") + " (salinan)").put("show", false))
                    1 -> { layers.remove(index); layers.put(l) }
                    else -> layers.remove(index)
                }
                commit(); home()
            }.show()
        }
    }

    // ---------- pengaturan ----------
    private fun settings() {
        onBack = { home() }
        val footer = screen("Pengaturan", null)
        box.addView(Switch(this).apply {
            text = "Mode cloud"; setTextColor(Color.WHITE); isChecked = cloud
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("cloud", on).apply(); server(); commit(); settings() }
        })
        if (cloud) {
            label("Alamat server"); val url = field(address)
            label("Kunci"); val key = field(prefs.getString("key", "")!!)
            key.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            button("Simpan", footer, ACCENT) {
                prefs.edit().putString("url", url.text.toString().trim().trimEnd('/')).putString("key", key.text.toString()).apply()
                commit(); home()
            }
        } else {
            label("Port server HP"); val port = field(prefs.getInt("port", 8080).toString())
            button("Simpan", footer, ACCENT) {
                val p = port.text.toString().toIntOrNull()
                if (p == null || p !in 1024..65535) toast("Port harus 1024 sampai 65535")
                else { prefs.edit().putInt("port", p).apply(); server(); home() }
            }
        }
        button("Kembali", footer) { home() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun commit() {
        all().forEach { l ->
            if (!l.getBoolean("show")) l.remove("since")
            else if (!l.has("since")) l.put("since", System.currentTimeMillis())
        }
        val json = layers.toString()
        prefs.edit().putString("layers", json).apply()
        if (!cloud) { LocalServer.publish(json); return }
        val base = address
        val key = prefs.getString("key", "")
        net.execute {
            val msg = try {
                val c = URL("$base/api/layers").openConnection() as HttpURLConnection
                c.requestMethod = "PUT"; c.connectTimeout = 8000; c.readTimeout = 8000; c.doOutput = true
                c.setRequestProperty("X-Key", key)
                c.outputStream.use { it.write(json.toByteArray()) }
                when (c.responseCode) { 200 -> "Terkirim ke cloud"; 401 -> "Kunci salah"; else -> "Server menjawab ${c.responseCode}" }
            } catch (e: Exception) { "Gagal: ${e.message}" }
            runOnUiThread { toast(msg) }
        }
    }
}

// Monitor 16:9. Jika "drag" diisi, layer itu bisa digeser dengan jari
class Preview(context: Context, private val items: () -> List<JSONObject>, private val drag: JSONObject? = null) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var dx = 0f
    private var dy = 0f

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, width * 9 / 16)
    }

    private fun color(s: String, def: String, alpha: Int = 100): Int {
        val c = runCatching { Color.parseColor(s) }.getOrElse { Color.parseColor(def) }
        return (c and 0xFFFFFF) or ((alpha * 255 / 100) shl 24)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.parseColor("#2a2e36"))
        paint.style = Paint.Style.STROKE
        paint.color = Color.GRAY
        canvas.drawRect(width * .05f, height * .05f, width * .95f, height * .95f, paint) // batas aman
        canvas.drawLine(width / 2f, 0f, width / 2f, height.toFloat(), paint)
        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, paint)
        paint.style = Paint.Style.FILL
        items().forEach { draw(canvas, it) }
    }

    private fun draw(canvas: Canvas, l: JSONObject) {
        val type = l.getString("type")
        val text = when (type) { "clock" -> "12:00"; "html" -> "HTML"; else -> l.optString("text").ifEmpty { "Contoh teks" } }
        val family = when (l.optString("font")) { "serif" -> "serif"; "mono" -> "monospace"; "cond" -> "sans-serif-condensed"; else -> "sans-serif" }
        paint.typeface = Typeface.create(family, if (l.optBoolean("bold", type == "lt")) Typeface.BOLD else Typeface.NORMAL)
        val size = l.optInt("size", 48) * width / 1920f
        paint.textSize = size
        val w = when (type) { "ticker" -> width.toFloat(); "html" -> width * l.optInt("w") / 100f; else -> paint.measureText(text) + size * 2 }
        val h = if (type == "html") height * l.optInt("h") / 100f else size * 2.1f
        val pos = l.getString("pos")
        val mx = width * l.optInt("x") / 100f
        val my = height * l.optInt("y") / 100f
        val x = if (type == "ticker") 0f else when (pos[1]) { 'l' -> mx; 'r' -> width - mx - w; else -> width / 2f + mx - w / 2 }
        val y = when (pos[0]) { 't' -> my; 'b' -> height - my - h; else -> height / 2f + my - h / 2 }
        rect.set(x, y, x + w, y + h)
        val radius = if (type == "ticker") 0f else l.optInt("radius") * width / 1920f
        paint.color = color(l.optString("bg"), "#0a7d4f", l.optInt("alpha", 100))
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (type != "ticker" && l.optString("accent").isNotEmpty()) {
            paint.color = color(l.optString("accent"), "#ffffff")
            canvas.drawRect(x, y, x + size * .25f, y + h, paint)
        }
        paint.color = color(l.optString("fg"), "#ffffff")
        if (l.optBoolean("shadow")) paint.setShadowLayer(size * .15f, 0f, size * .08f, Color.BLACK)
        canvas.drawText(text, x + size, y + size * 1.4f, paint)
        paint.clearShadowLayer()
        val title = l.optString("title")
        if (type == "lt" && title.isNotEmpty()) {
            paint.textSize = size * .6f
            paint.color = color(l.optString("subbg"), "#ffffff")
            canvas.drawRoundRect(x, y + h, x + paint.measureText(title) + size * 2, y + h + size * 1.2f, radius, radius, paint)
            paint.color = color(l.optString("subfg"), "#14211c")
            canvas.drawText(title, x + size, y + h + size * .8f, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = drag ?: return false
        if (e.action == MotionEvent.ACTION_DOWN) { dx = e.x - rect.left; dy = e.y - rect.top }
        if (e.action == MotionEvent.ACTION_MOVE) {
            l.put("pos", "tl")
            l.put("x", ((e.x - dx) * 100 / width).toInt().coerceIn(0, 100))
            l.put("y", ((e.y - dy) * 100 / height).toInt().coerceIn(0, 100))
            invalidate()
        }
        return true
    }
}
