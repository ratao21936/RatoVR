package com.ratovr.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.widget.*
import rikka.shizuku.Shizuku
import java.net.InetSocketAddress
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.*
import java.net.Socket
import kotlin.concurrent.thread

/** Mostra o headset do SteamVR recebido por cabo (H.264 via adb reverse) e envia a pose da cabeça. */
class UsbActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var status: TextView
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private var worker: Thread? = null

    private val ui = Handler(Looper.getMainLooper())
    private var host = "127.0.0.1"
    private var vr = true
    private var playing = false
    private var probe: Thread? = null
    @Volatile private var visible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        menu()
    }

    private fun text(t: String, size: Float = 16f) = TextView(this).apply { text = t; textSize = size; setTextColor(-1); setPadding(0, 18, 0, 8) }
    private fun choice(id1: String, id2: String, second: Boolean, changed: (Boolean) -> Unit) = RadioGroup(this).apply {
        orientation = RadioGroup.HORIZONTAL
        val a = RadioButton(context).apply { text = id1; setTextColor(-1); id = View.generateViewId() }
        val b = RadioButton(context).apply { text = id2; setTextColor(-1); id = View.generateViewId() }
        addView(a); addView(b); check(if (second) b.id else a.id)
        setOnCheckedChangeListener { _, checked -> changed(checked == b.id) }
    }

    private fun menu() {
        playing = false
        val store = getSharedPreferences("stream", MODE_PRIVATE)
        var usb = store.getBoolean("usb", true)
        vr = store.getBoolean("vr", true)
        val ip = EditText(this).apply { hint = "IP do PC"; setText(store.getString("ip", "")); setTextColor(-1); setHintTextColor(0xFF8899AA.toInt()); isSingleLine = true }
        ip.visibility = if (usb) View.GONE else View.VISIBLE
        val pc = text("")
        val shizuku = text("")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(64, 32, 64, 32)
            addView(text("RatoVR • Transmissão", 24f))
            addView(text("Conexão"))
            addView(choice("USB", "Wi-Fi", !usb) { wifi -> usb = !wifi; ip.visibility = if (wifi) View.VISIBLE else View.GONE; store.edit().putBoolean("usb", usb).apply() })
            addView(ip); addView(pc); addView(shizuku)
            addView(text("Tela"))
            addView(choice("VR (dois olhos)", "Normal (um olho)", !vr) { normal -> vr = !normal; store.edit().putBoolean("vr", vr).apply() })
            addView(text("Movimento: 3 sensores (6DoF ainda não funciona junto com o vídeo)", 13f))
            addView(Button(context).apply {
                text = "Iniciar transmissão"
                setOnClickListener {
                    val target = if (usb) "127.0.0.1" else ip.text.toString().trim()
                    if (target.isEmpty()) { ip.error = "Digite o IP" } else {
                        store.edit().putString("ip", ip.text.toString().trim()).apply()
                        player(target)
                    }
                }
            })
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF06080E.toInt()); addView(box) })
        probe?.interrupt()
        visible = true
        probe = thread {
            try {
                while (visible && !playing) {
                    val target = if (usb) "127.0.0.1" else ip.text.toString().trim()
                    val ok = target.isNotEmpty() && try {
                        Socket().use { s -> s.connect(InetSocketAddress(target, 9946), 800); s.soTimeout = 800; s.getInputStream().read() == 'O'.code }
                    } catch (e: Exception) { false }
                    ui.post {
                        dot(pc, if (ok) 0xFF33DD66 else 0xFFFF4444, "PC: " + if (ok) "Conectado" else "Desconectado")
                        shizukuState(shizuku)
                    }
                    Thread.sleep(1500)
                }
            } catch (e: InterruptedException) { }
        }
    }

    private fun dot(view: TextView, color: Long, label: String) {
        view.text = SpannableString("●  $label").apply { setSpan(ForegroundColorSpan(color.toInt()), 0, 1, 0) }
    }

    private fun shizukuState(view: TextView) {
        val running = try { Shizuku.pingBinder() } catch (e: Exception) { false }
        val allowed = running && try { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (e: Exception) { false }
        val installed = running || try { packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true } catch (e: Exception) { false }
        when {
            allowed -> dot(view, 0xFF33DD66, "Shizuku: conectado")
            installed -> dot(view, 0xFFFFCC00, "Shizuku: instalado, mas desligado ou sem permissão")
            else -> dot(view, 0xFFFF4444, "Shizuku: não instalado")
        }
    }

    private fun player(target: String) {
        host = target
        playing = true
        probe?.interrupt()
        val video = SurfaceView(this).apply { holder.addCallback(this@UsbActivity) }
        status = TextView(this).apply { setTextColor(-1); setPadding(32, 16, 32, 16); text = "Aguardando o PC..." }
        val width = resources.displayMetrics.widthPixels
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        setContentView(root)
        Immersive.apply(this)
        root.post {
            // Normal: vídeo com o dobro da largura, só o olho esquerdo fica visível
            val w = if (vr) -1 else (if (root.width > 0) root.width else width) * 2
            root.addView(video, FrameLayout.LayoutParams(w, -1, Gravity.START))
            root.addView(status, FrameLayout.LayoutParams(-2, -2))
        }
        stopService(Intent(this, PoseService::class.java))
        Prefs(this).host = target
        ui.postDelayed({
            val pose = Intent(this, PoseService::class.java)
            if (playing) { if (Build.VERSION.SDK_INT >= 26) startForegroundService(pose) else startService(pose) }
        }, 500)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (playing) { stopService(Intent(this, PoseService::class.java)); menu() } else super.onBackPressed()
    }

    override fun onStop() { visible = false; probe?.interrupt(); super.onStop() }
    override fun onRestart() { super.onRestart(); if (!playing) menu() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus && playing) Immersive.apply(this) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        worker = thread {
            while (running) {
                try { stream(holder.surface) } catch (e: Exception) { show("Sem vídeo: abra o RatoVR PC e toque em Iniciar") }
                if (running) Thread.sleep(700)
            }
        }
    }

    private fun show(t: String) = runOnUiThread { status.text = t }

    private fun stream(surface: Surface) {
        val codec = MediaCodec.createDecoderByType("video/avc")
        try {
            val format = MediaFormat.createVideoFormat("video/avc", 1920, 1080)
            if (Build.VERSION.SDK_INT >= 30) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            codec.configure(format, surface, null, 0)
            codec.start()
            Socket(host, 9944).use { s ->
                socket = s
                val input = s.getInputStream()
                var data = ByteArray(4 shl 20)
                var size = 0
                var scan = 4
                var frames = 0
                var since = System.currentTimeMillis()
                val info = MediaCodec.BufferInfo()
                while (running) {
                    if (size == data.size) size = 0.also { scan = 4 }
                    val n = input.read(data, size, data.size - size)
                    if (n < 0) throw java.io.EOFException()
                    size += n
                    // cada quadro começa com um AUD: 00 00 00 01 09
                    while (scan + 5 <= size) {
                        if (data[scan] == Z && data[scan + 1] == Z && data[scan + 2] == Z && data[scan + 3] == ONE && data[scan + 4].toInt() and 31 == 9) {
                            var index = -1
                            while (running && index < 0) {
                                index = codec.dequeueInputBuffer(5000)
                                frames += drain(codec, info)
                            }
                            if (index >= 0) {
                                codec.getInputBuffer(index)!!.put(data, 0, scan)
                                codec.queueInputBuffer(index, 0, scan, System.nanoTime() / 1000, 0)
                            }
                            data.copyInto(data, 0, scan, size)
                            size -= scan
                            scan = 4
                        } else scan++
                    }
                    frames += drain(codec, info)
                    val now = System.currentTimeMillis()
                    if (now - since >= 1000) { show("$frames FPS"); frames = 0; since = now }
                }
            }
        } finally {
            codec.release()
        }
    }

    private fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo): Int {
        var count = 0
        while (true) {
            val out = codec.dequeueOutputBuffer(info, 0)
            if (out >= 0) { codec.releaseOutputBuffer(out, true); count++ }
            else if (out == MediaCodec.INFO_TRY_AGAIN_LATER) return count
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        worker?.join(1000)
    }

    override fun onDestroy() {
        stopService(Intent(this, PoseService::class.java))
        super.onDestroy()
    }

    private companion object { const val Z: Byte = 0; const val ONE: Byte = 1 }
}
