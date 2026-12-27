package com.marsa.lowerthird

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val net = Executors.newSingleThreadExecutor()
    private lateinit var box: LinearLayout
    private var layers = JSONArray()
    private var onBack: (() -> Unit)? = null
    private val cloud get() = prefs.getBoolean("cloud", false)
    private val address get() = prefs.getString("url", "https://lowerthird.marsa9.com")!!

    private val types = listOf("lt" to "Lower third", "ticker" to "Ticker", "text" to "Teks", "clock" to "Jam", "html" to "HTML (lanjutan)")
    private val positions = listOf("tl" to "Bebas / kiri atas", "tc" to "Tengah atas", "tr" to "Kanan atas",
        "ml" to "Kiri tengah", "mc" to "Tengah", "mr" to "Kanan tengah",
        "bl" to "Kiri bawah", "bc" to "Tengah bawah", "br" to "Kanan bawah")
    private val colors = listOf("#0a7d4f", "#c62828", "#1565c0", "#f9a825", "#6a1b9a", "#000000", "#ffffff", "#37474f")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 64) }
        setContentView(ScrollView(this).apply { addView(box) })
        server()
        home()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { onBack?.invoke() ?: finish() }

    // Mode lokal menyalakan server di HP, mode cloud mematikannya
    private fun server() {
        val intent = Intent(this, ServerService::class.java)
        if (cloud) stopService(intent)
        else if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun home() {
        onBack = null
        box.removeAllViews()
        box.addView(Switch(this).apply {
            text = if (cloud) "Mode: CLOUD" else "Mode: LOKAL (HP jadi server)"; textSize = 18f
            isChecked = cloud
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("cloud", on).apply()
                server(); commit(); home()
            }
        })
        if (cloud) {
            label("URL untuk OBS:\n$address").setTextIsSelectable(true)
            button("Pengaturan cloud") { settings() }
        } else {
            val port = prefs.getInt("port", 8080)
            val ips = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
                .filter { !it.isLoopbackAddress && it.address.size == 4 }
            label("URL untuk OBS:\n" + ips.joinToString("\n") { "http://${it.hostAddress}:$port" }
                .ifEmpty { "HP belum tersambung Wi-Fi / hotspot" }).setTextIsSelectable(true)
            val info = label("Server: memeriksa...")
            info.postDelayed({ info.text = "Server: ${LocalServer.status}" }, 700)
            val input = number(port.toString())
            button("Ganti port") {
                val p = input.text.toString().toIntOrNull()
                if (p == null || p !in 1024..65535) toast("Port harus 1024 sampai 65535")
                else { prefs.edit().putInt("port", p).apply(); server(); home() }
            }
        }
        button("+ Tambah tampilan") {
            AlertDialog.Builder(this).setItems(types.map { it.second }.toTypedArray()) { _, i -> edit(-1, fresh(types[i].first)) }.show()
        }
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            box.addView(Switch(this).apply {
                text = l.getString("name"); textSize = 18f; setPadding(0, 32, 0, 8)
                isChecked = l.getBoolean("show")
                setOnCheckedChangeListener { _, on -> l.put("show", on); commit() }
            })
            button("Desain ${l.getString("name")}") { edit(i, JSONObject(l.toString())) }
        }
        button("Sembunyikan semua") {
            for (i in 0 until layers.length()) layers.getJSONObject(i).put("show", false)
            commit(); home()
        }
    }

    private fun fresh(type: String) = JSONObject()
        .put("id", System.currentTimeMillis().toString()).put("type", type)
        .put("name", types.first { it.first == type }.second).put("show", false)
        .put("pos", if (type == "clock") "tr" else "bl").put("x", 4).put("y", if (type == "ticker") 0 else 8)
        .put("text", "").put("title", "").put("bg", "#0a7d4f").put("fg", "#ffffff").put("size", 48)
        .put("speed", 120).put("w", 40).put("h", 30).put("code", "").put("dur", 0).put("every", 0)

    private fun edit(index: Int, l: JSONObject) {
        onBack = { home() }
        box.removeAllViews()
        val type = l.getString("type")
        val spin = Spinner(this)
        label("Geser kotak di layar ini untuk mengatur posisi")
        val preview = Preview(this, l) { spin.setSelection(0) }
        box.addView(preview)

        fun input(title: String, k: String, lines: Int = 1) {
            label(title)
            box.addView(EditText(this).apply {
                setText(l.optString(k))
                if (lines > 1) minLines = lines else setSingleLine(true)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { l.put(k, s.toString()); preview.invalidate() }
                    override fun afterTextChanged(s: Editable?) {}
                })
            })
        }
        fun slider(title: String, k: String, min: Int, max: Int) {
            val t = label("$title: ${l.optInt(k)}")
            box.addView(SeekBar(this).apply {
                this.max = max - min
                progress = l.optInt(k) - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                        if (!user) return
                        l.put(k, p + min); t.text = "$title: ${p + min}"; preview.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        fun palette(title: String, k: String) {
            label(title)
            val row = LinearLayout(this)
            for (c in colors) row.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(c))
                setOnClickListener { l.put(k, c); preview.invalidate() }
            }, LinearLayout.LayoutParams(0, 96, 1f).apply { setMargins(4, 4, 4, 4) })
            box.addView(row)
        }

        input("Nama di daftar", "name")
        if (type == "lt" || type == "ticker" || type == "text") input("Teks", "text")
        if (type == "lt") input("Jabatan / keterangan", "title")
        if (type == "html") {
            input("Kode HTML", "code", 8)
            slider("Lebar (%)", "w", 5, 100); slider("Tinggi (%)", "h", 5, 100)
        } else {
            palette("Warna latar", "bg"); palette("Warna huruf", "fg"); slider("Ukuran huruf", "size", 16, 160)
        }
        if (type == "ticker") slider("Kecepatan", "speed", 20, 500)

        label("Posisi cepat")
        spin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, positions.map { it.second })
        spin.setSelection(positions.indexOfFirst { it.first == l.getString("pos") }.coerceAtLeast(0))
        spin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) { l.put("pos", positions[i].first); preview.invalidate() }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        box.addView(spin)
        slider("Lama tampil, detik (0 = terus)", "dur", 0, 120)
        slider("Muncul lagi setelah, detik (0 = sekali)", "every", 0, 600)

        fun done() { if (index < 0) layers.put(l) else layers.put(index, l); commit(); home() }
        button("Simpan") { done() }
        button("Simpan dan tampilkan") { l.put("show", true); done() }
        if (index >= 0) button("Hapus") {
            AlertDialog.Builder(this).setMessage("Hapus tampilan ini?")
                .setPositiveButton("Hapus") { _, _ -> layers.remove(index); commit(); home() }
                .setNegativeButton("Batal", null).show()
        }
    }

    private fun settings() {
        onBack = { home() }
        box.removeAllViews()
        label("Alamat server")
        val url = EditText(this).apply { setSingleLine(true); setText(address) }
        box.addView(url)
        label("Kunci")
        val key = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        box.addView(key)
        button("Simpan") {
            prefs.edit().putString("url", url.text.toString().trim().trimEnd('/')).putString("key", key.text.toString()).apply()
            commit(); home()
        }
    }

    private fun label(s: String): TextView = TextView(this).apply { text = s; setPadding(0, 24, 0, 0) }.also { box.addView(it) }
    private fun number(s: String): EditText = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(s) }.also { box.addView(it) }
    private fun button(s: String, action: () -> Unit) {
        box.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { action() } })
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun commit() {
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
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

// Pratinjau layar 16:9, posisi dihitung sama dengan overlay di OBS
class Preview(context: Context, private val l: JSONObject, private val onDrag: () -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var dx = 0f
    private var dy = 0f

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, width * 9 / 16)
    }

    private fun color(k: String) = runCatching { Color.parseColor(l.optString(k)) }.getOrDefault(Color.GRAY)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.DKGRAY)
        val type = l.getString("type")
        val text = when (type) { "clock" -> "12:00"; "html" -> "HTML"; else -> l.optString("text").ifEmpty { "Contoh teks" } }
        paint.textSize = l.optInt("size", 48) * width / 1920f
        val line = paint.textSize * 1.8f
        val w = when (type) { "ticker" -> width.toFloat(); "html" -> width * l.optInt("w") / 100f; else -> paint.measureText(text) + paint.textSize * 2 }
        val h = if (type == "html") height * l.optInt("h") / 100f else line
        val pos = l.getString("pos")
        val mx = width * l.optInt("x") / 100f
        val my = height * l.optInt("y") / 100f
        val x = if (type == "ticker") 0f else when (pos[1]) { 'l' -> mx; 'r' -> width - mx - w; else -> width / 2f + mx - w / 2 }
        val y = when (pos[0]) { 't' -> my; 'b' -> height - my - h; else -> height / 2f + my - h / 2 }
        rect.set(x, y, x + w, y + h)
        paint.color = color("bg")
        canvas.drawRect(rect, paint)
        paint.color = color("fg")
        canvas.drawText(text, x + paint.textSize, y + paint.textSize * 1.25f, paint)
        if (type == "lt" && l.optString("title").isNotEmpty()) {
            paint.textSize *= 0.6f
            paint.color = Color.WHITE
            canvas.drawRect(x, y + h, x + paint.measureText(l.optString("title")) + paint.textSize * 3, y + h + paint.textSize * 2, paint)
            paint.color = Color.BLACK
            canvas.drawText(l.optString("title"), x + paint.textSize * 1.5f, y + h + paint.textSize * 1.4f, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        if (e.action == MotionEvent.ACTION_DOWN) { dx = e.x - rect.left; dy = e.y - rect.top }
        if (e.action == MotionEvent.ACTION_MOVE) {
            l.put("pos", "tl")
            l.put("x", ((e.x - dx) * 100 / width).toInt().coerceIn(0, 100))
            l.put("y", ((e.y - dy) * 100 / height).toInt().coerceIn(0, 100))
            onDrag()
            invalidate()
        }
        return true
    }
}
