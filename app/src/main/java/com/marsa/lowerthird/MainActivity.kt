package com.marsa.lowerthird

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 64) }
        setContentView(ScrollView(this).apply { addView(box) })

        head("Server")
        val url = field("Alamat server", "url", "https://lowerthird.marsa9.com")
        val key = field("Kunci", "key")
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        head("Lower third")
        val name = field("Nama", "name")
        val title = field("Jabatan / keterangan", "title")
        val color = field("Warna (hex)", "color", "#0a7d4f")
        fun lt(show: Boolean) = send("lt", JSONObject().put("show", show).put("name", name.text.toString())
            .put("title", title.text.toString()).put("color", color.text.toString()))
        button("Tampilkan lower third") { lt(true) }
        button("Sembunyikan lower third") { lt(false) }
        button("Simpan ke daftar") {
            val list = presets().put(JSONObject().put("n", name.text.toString()).put("t", title.text.toString()))
            prefs.edit().putString("presets", list.toString()).apply()
            toast("Tersimpan")
        }
        button("Pilih dari daftar") { pick("Pilih nama") { i ->
            val p = presets().getJSONObject(i); name.setText(p.getString("n")); title.setText(p.getString("t"))
        } }
        button("Hapus dari daftar") { pick("Hapus nama") { i ->
            val list = presets(); list.remove(i); prefs.edit().putString("presets", list.toString()).apply()
        } }

        head("Ticker")
        val text = field("Teks berjalan", "ticker")
        val speed = field("Kecepatan (piksel per detik)", "speed", "100")
        speed.inputType = InputType.TYPE_CLASS_NUMBER
        fun tk(show: Boolean) = send("tk", JSONObject().put("show", show).put("text", text.text.toString())
            .put("speed", speed.text.toString().toIntOrNull()?.coerceIn(20, 1000) ?: 100))
        button("Tampilkan ticker") { tk(true) }
        button("Sembunyikan ticker") { tk(false) }

        head("HTML sendiri")
        val code = field("Kode HTML", "code", "<h1 style=\"color:white\">Selamat datang</h1>")
        code.setSingleLine(false); code.minLines = 6
        fun html(show: Boolean) = send("html", JSONObject().put("show", show).put("code", code.text.toString()))
        button("Tampilkan HTML") { html(true) }
        button("Sembunyikan HTML") { html(false) }
    }

    private fun head(s: String) = box.addView(TextView(this).apply { text = s; textSize = 20f; setPadding(0, 40, 0, 8) })

    private fun field(label: String, pref: String, def: String = ""): EditText {
        val e = EditText(this).apply { hint = label; setSingleLine(true); setText(prefs.getString(pref, def)); tag = pref }
        box.addView(TextView(this).apply { text = label })
        box.addView(e)
        return e
    }

    private fun button(label: String, action: () -> Unit) =
        box.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } })

    private fun save() {
        val edit = prefs.edit()
        for (i in 0 until box.childCount) (box.getChildAt(i) as? EditText)?.let { edit.putString(it.tag as String, it.text.toString()) }
        edit.apply()
    }

    override fun onPause() { super.onPause(); save() }

    private fun presets() = JSONArray(prefs.getString("presets", "[]"))

    private fun pick(title: String, action: (Int) -> Unit) {
        val list = presets()
        if (list.length() == 0) return toast("Daftar masih kosong")
        val names = Array(list.length()) { list.getJSONObject(it).let { p -> "${p.getString("n")} - ${p.getString("t")}" } }
        AlertDialog.Builder(this).setTitle(title).setItems(names) { _, i -> action(i) }.show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun send(part: String, value: JSONObject) {
        save()
        val base = prefs.getString("url", "")!!.trim().trimEnd('/')
        val key = prefs.getString("key", "")!!
        thread {
            val msg = try {
                val c = URL("$base/api/state").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 8000; c.readTimeout = 8000; c.doOutput = true
                c.setRequestProperty("X-Key", key)
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put(part, value).toString().toByteArray()) }
                when (c.responseCode) { 200 -> "Terkirim"; 401 -> "Kunci salah"; else -> "Server menolak: ${c.responseCode}" }
            } catch (e: Exception) { "Gagal terhubung: ${e.message}" }
            runOnUiThread { toast(msg) }
        }
    }
}
