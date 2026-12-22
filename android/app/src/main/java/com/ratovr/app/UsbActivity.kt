package com.ratovr.app

import android.app.Activity
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.*
import android.widget.FrameLayout
import android.widget.TextView
import java.net.Socket
import kotlin.concurrent.thread

/** Mostra o headset do SteamVR recebido por cabo (H.264 via adb reverse) e envia a pose da cabeça. */
class UsbActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var status: TextView
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private var worker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val video = SurfaceView(this).apply { holder.addCallback(this@UsbActivity) }
        status = TextView(this).apply { setTextColor(-1); setPadding(32, 16, 32, 16); text = "Aguardando o PC..." }
        setContentView(FrameLayout(this).apply { addView(video); addView(status, FrameLayout.LayoutParams(-2, -2)) })
        Prefs(this).host = "127.0.0.1"
        val pose = Intent(this, PoseService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(pose) else startService(pose)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) Immersive.apply(this) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        worker = thread {
            while (running) {
                try { stream(holder.surface) } catch (e: Exception) { show("Sem conexão: confira o cabo e o ratovr_usb.py") }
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
            Socket("127.0.0.1", 9944).use { s ->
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
        startService(Intent(this, PoseService::class.java).setAction(PoseService.ACTION_STOP))
        super.onDestroy()
    }

    private companion object { const val Z: Byte = 0; const val ONE: Byte = 1 }
}
