package com.rato.vr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var view: VrView
    private lateinit var tracker: HandTracker
    private val execCamera = Executors.newSingleThreadExecutor()
    private lateinit var sensores: SensorManager
    private var yawBase: Float? = null
    private var pitchBase = 0f

    private val pedirCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) ligarCamera() else {
                Toast.makeText(this, "Sem câmera não tem VR", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = VrView(this)
        view.isFocusable = true
        setContentView(view)

        view.aoRecentralizar = { yawBase = null }
        view.mono = getPreferences(MODE_PRIVATE).getBoolean("mono", false)
        menuInicial()
        tracker = HandTracker(this) { view.atualizarMaos(it) }
        sensores = getSystemService(SENSOR_SERVICE) as SensorManager

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ligarCamera()
        else pedirCamera.launch(Manifest.permission.CAMERA)
    }

    // ---------- Menu ----------

    private fun menuInicial() {
        view.titulo = "VR RATO"
        view.botoes = listOf(
            Botao("YouTube") { abrirYoutube() },
            Botao("Apps") { menuApps(0) },
            Botao("Ajustes") { startActivity(Intent(Settings.ACTION_SETTINGS)) },
            Botao("Lente on/off") { view.lente = !view.lente },
            Botao("Luva on/off") { view.luva = !view.luva },
            Botao(if (view.mono) "Modo VR box" else "Tela única") { alternarMono() },
            Botao("Sair") { finish() }
        )
    }

    private fun alternarMono() {
        view.mono = !view.mono
        getPreferences(MODE_PRIVATE).edit().putBoolean("mono", view.mono).apply()
        menuInicial()
        view.invalidate()
    }

    private fun menuApps(pagina: Int) {
        val busca = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(busca, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .sortedBy { it.first.lowercase() }
        val paginas = ((apps.size + 5) / 6).coerceAtLeast(1)
        val atual = (pagina + paginas) % paginas

        view.titulo = "APPS ${atual + 1}/$paginas"
        view.botoes = apps.drop(atual * 6).take(6).map { (nome, pacote) ->
            Botao(nome) { packageManager.getLaunchIntentForPackage(pacote)?.let { startActivity(it) } }
        } + listOf(
            Botao("< Anterior") { menuApps(atual - 1) },
            Botao("Voltar") { menuInicial() },
            Botao("Próxima >") { menuApps(atual + 1) }
        )
    }

    private fun abrirYoutube() {
        val i = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com"))
        startActivity(i)
    }

    // ---------- Câmera ----------

    private fun ligarCamera() {
        val futuro = ProcessCameraProvider.getInstance(this)
        futuro.addListener({
            val analise = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analise.setAnalyzer(execCamera) { processar(it) }
            val provider = futuro.get()
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, analise)
        }, mainExecutor)
    }

    private fun processar(imagem: ImageProxy) {
        val original = imagem.toBitmap()
        val graus = imagem.imageInfo.rotationDegrees
        imagem.close()
        val quadro = if (graus == 0) original else Bitmap.createBitmap(
            original, 0, 0, original.width, original.height,
            Matrix().apply { postRotate(graus.toFloat()) }, true
        )
        view.quadro = quadro
        view.postInvalidate()
        tracker.processar(quadro)
    }

    // ---------- Giro da cabeça ----------

    override fun onResume() {
        super.onResume()
        yawBase = null
        sensores.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let {
            sensores.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        sensores.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(e: SensorEvent) {
        val r = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(r, e.values)
        // direção para onde a câmera traseira aponta
        val yaw = atan2(-r[2], -r[5])
        val pitch = asin((-r[8]).coerceIn(-1f, 1f))
        val base = yawBase ?: yaw.also { yawBase = it; pitchBase = pitch }
        var d = yaw - base
        if (d > PI) d -= (2 * PI).toFloat()
        if (d < -PI) d += (2 * PI).toFloat()
        view.giroX = d
        view.giroY = pitch - pitchBase
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---------- Controle Bluetooth ----------

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val acao: (() -> Unit)? = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> ({ view.clicar() })
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_VOLUME_DOWN -> ({ view.alternarMenu() })
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_VOLUME_UP -> ({ yawBase = null })
            else -> null
        }
        if (acao == null) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) acao()
        return true
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK)
            return super.dispatchGenericMotionEvent(e)
        view.stickX = e.getAxisValue(MotionEvent.AXIS_X) + e.getAxisValue(MotionEvent.AXIS_HAT_X)
        view.stickY = e.getAxisValue(MotionEvent.AXIS_Y) + e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        view.invalidate()
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        @Suppress("DEPRECATION")
        if (hasFocus) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }

    override fun onDestroy() {
        execCamera.shutdown()
        // espera o último quadro terminar antes de fechar o rastreador
        execCamera.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS)
        tracker.fechar()
        super.onDestroy()
    }
}
