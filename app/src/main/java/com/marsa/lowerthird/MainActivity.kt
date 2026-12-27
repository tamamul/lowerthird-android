package com.marsa.lowerthird

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val net = Executors.newSingleThreadExecutor()
    private lateinit var box: LinearLayout
    private var layers = JSONArray()
    private var onBack: (() -> Unit)? = null

    private val types = listOf(
        "lt" to "Lower third",
        "ticker" to "Ticker",
        "text" to "Teks",
        "clock" to "Jam",
        "html" to "HTML / skrip"
    )
    private val positions = listOf(
        "tl" to "Kiri atas", "tc" to "Tengah atas", "tr" to "Kanan atas",
        "ml" to "Kiri tengah", "mc" to "Tengah", "mr" to "Kanan tengah",
        "bl" to "Kiri bawah", "bc" to "Tengah bawah", "br" to "Kanan bawah"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val service = Intent(this, ServerService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)

        layers = JSONArray(prefs.getString("layers", "[]"))
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 64)
        }
        setContentView(ScrollView(this).apply { addView(box) })
        home()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        onBack?.invoke() ?: finish()
    }

    private fun home() {
        onBack = null
        box.removeAllViews()
        button("Tambah tampilan") {
            AlertDialog.Builder(this)
                .setItems(types.map { it.second }.toTypedArray()) { _, i ->
                    edit(-1, fresh(types[i].first))
                }.show()
        }
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            box.addView(Switch(this).apply {
                text = l.getString("name")
                textSize = 18f
                setPadding(0, 32, 0, 8)
                isChecked = l.getBoolean("show")
                setOnCheckedChangeListener { _, on ->
                    l.put("show", on)
                    commit()
                }
            })
            button("Ubah ${l.getString("name")}") { edit(i, JSONObject(l.toString())) }
        }
        button("Sembunyikan semua") {
            for (i in 0 until layers.length()) layers.getJSONObject(i).put("show", false)
            commit()
            home()
        }
        button("Kirim ulang ke OBS") { commit() }
        button("Ambil dari server") {
            AlertDialog.Builder(this).setMessage("Ganti daftar di HP dengan data server?")
                .setPositiveButton("Ambil") { _, _ ->
                    request("GET", null) {
                        layers = JSONArray(it)
                        store()
                        home()
                    }
                }
                .setNegativeButton("Batal", null).show()
        }
        button("Pengaturan server") { settings() }
    }

    private fun fresh(type: String) = JSONObject()
        .put("id", System.currentTimeMillis().toString())
        .put("type", type)
        .put("name", types.first { it.first == type }.second)
        .put("show", false)
        .put("pos", if (type == "clock") "tr" else "bl")
        .put("x", 4)
        .put("y", if (type == "ticker") 0 else 8)
        .put("text", "")
        .put("title", "")
        .put("bg", "#0a7d4f")
        .put("fg", "#ffffff")
        .put("size", 48)
        .put("speed", 120)
        .put("w", 40)
        .put("h", 30)
        .put("code", "")
        .put("dur", 0)
        .put("every", 0)

    private fun edit(index: Int, l: JSONObject) {
        onBack = { home() }
        box.removeAllViews()
        val type = l.getString("type")
        val readers = mutableListOf<() -> Unit>()

        fun input(label: String, k: String, number: Boolean = false, lines: Int = 1) {
            val e = EditText(this).apply {
                setText(l.optString(k))
                if (number) {
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                } else if (lines > 1) {
                    minLines = lines
                } else {
                    setSingleLine(true)
                }
            }
            label(label)
            box.addView(e)
            readers.add {
                if (number) l.put(k, e.text.toString().toIntOrNull() ?: 0)
                else l.put(k, e.text.toString())
            }
        }

        input("Nama di daftar", "name")
        if (type == "lt" || type == "ticker" || type == "text") input("Teks", "text")
        if (type == "lt") input("Jabatan / keterangan", "title")
        if (type == "html") {
            input("Kode HTML + JavaScript", "code", lines = 8)
            input("Lebar (% layar)", "w", true)
            input("Tinggi (% layar)", "h", true)
        } else {
            input("Warna latar (hex)", "bg")
            input("Warna huruf (hex)", "fg")
            input("Ukuran huruf", "size", true)
        }
        if (type == "ticker") input("Kecepatan", "speed", true)

        label("Posisi")
        val spin = Spinner(this)
        spin.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            positions.map { it.second }
        )
        spin.setSelection(positions.indexOfFirst { it.first == l.getString("pos") }.coerceAtLeast(0))
        box.addView(spin)
        readers.add { l.put("pos", positions[spin.selectedItemPosition].first) }

        input("Jarak samping (%)", "x", true)
        input("Jarak atas/bawah (%)", "y", true)
        input("Lama tampil, detik (0 = terus)", "dur", true)
        input("Muncul lagi setelah, detik (0 = sekali saja)", "every", true)

        fun done(show: Boolean?) {
            readers.forEach { it() }
            if (show != null) l.put("show", show)
            if (index < 0) layers.put(l) else layers.put(index, l)
            commit()
            home()
        }

        button("Simpan") { done(null) }
        button("Simpan dan tampilkan") { done(true) }
        if (index >= 0) {
            button("Duplikat") {
                readers.forEach { it() }
                layers.put(
                    JSONObject(l.toString())
                        .put("id", System.currentTimeMillis().toString())
                        .put("name", l.getString("name") + " (salinan)")
                        .put("show", false)
                )
                commit()
                home()
            }
            button("Hapus") {
                AlertDialog.Builder(this).setMessage("Hapus tampilan ini?")
                    .setPositiveButton("Hapus") { _, _ ->
                        layers.remove(index)
                        commit()
                        home()
                    }
                    .setNegativeButton("Batal", null).show()
            }
        }
    }

    private fun settings() {
        onBack = { home() }
        box.removeAllViews()
        label("Alamat server")
        val url = EditText(this).apply {
            setSingleLine(true)
            setText(prefs.getString("url", "https://lowerthird.marsa9.com"))
        }
        box.addView(url)
        label("Kunci")
        val key = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        box.addView(key)
        button("Simpan") {
            prefs.edit()
                .putString("url", url.text.toString().trim().trimEnd('/'))
                .putString("key", key.text.toString())
                .apply()
            home()
        }
    }

    private fun label(s: String) =
        box.addView(TextView(this).apply { text = s; setPadding(0, 24, 0, 0) })

    private fun button(s: String, action: () -> Unit) =
        box.addView(Button(this).apply {
            text = s
            isAllCaps = false
            setOnClickListener { action() }
        })

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun store() = prefs.edit().putString("layers", layers.toString()).apply()

    private fun commit() {
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            if (!l.getBoolean("show")) l.remove("since")
            else if (!l.has("since")) l.put("since", System.currentTimeMillis()) // awal hitungan timer
        }
        store()
        LocalServer.publish(layers.toString())
        if (!prefs.getString("key", "").isNullOrEmpty()) {
            request("PUT", layers.toString()) { toast("Terkirim ke server") }
        }
    }

    private fun request(method: String, body: String?, ok: (String) -> Unit) {
        val base = prefs.getString("url", "https://lowerthird.marsa9.com")
        val key = prefs.getString("key", "")
        net.execute {
            try {
                val c = URL("$base/api/layers").openConnection() as HttpURLConnection
                c.requestMethod = method
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("X-Key", key)
                if (body != null) {
                    c.doOutput = true
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                if (code != 200) throw Exception(if (code == 401) "kunci salah" else "server menjawab $code")
                val reply = c.inputStream.bufferedReader().readText()
                runOnUiThread { ok(reply) }
            } catch (e: Exception) {
                runOnUiThread { toast("Gagal: ${e.message}") }
            }
        }
    }
}
