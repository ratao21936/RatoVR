package com.rato.vr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker

/** 21 pontos normalizados (0..1) em relação à imagem da câmera. */
class Mao(val pontos: List<PointF>, val nome: String)

class HandTracker(context: Context, private val aoDetectar: (List<Mao>) -> Unit) {

    private val landmarker: HandLandmarker = HandLandmarker.createFromOptions(
        context,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { resultado, _ ->
                val maos = resultado.landmarks().mapIndexed { i, lista ->
                    // MediaPipe assume imagem espelhada (selfie); na traseira invertemos
                    val lado = resultado.handednesses().getOrNull(i)?.firstOrNull()?.categoryName()
                    Mao(
                        lista.map { PointF(it.x(), it.y()) },
                        if (lado == "Left") "DIREITA" else "ESQUERDA"
                    )
                }
                aoDetectar(maos)
            }
            .setErrorListener { Log.e("VrRato", "Erro no rastreio", it) }
            .build()
    )

    private var ultimoTempo = 0L

    fun processar(quadro: Bitmap) {
        // o timestamp precisa ser sempre crescente
        val agora = maxOf(SystemClock.uptimeMillis(), ultimoTempo + 1)
        ultimoTempo = agora
        landmarker.detectAsync(BitmapImageBuilder(quadro).build(), agora)
    }

    fun fechar() = landmarker.close()
}
