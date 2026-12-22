package com.rato.vr

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

class Botao(val texto: String, val acao: () -> Unit)

/** Desenha a cena uma vez e mostra para os dois olhos. */
class VrView(context: Context) : View(context) {

    @Volatile var quadro: Bitmap? = null
    @Volatile private var maos: List<Mao> = emptyList()

    var botoes: List<Botao> = emptyList()
    var titulo = "VR RATO"
    var menuAberto = true
    var lente = true
    var luva = true
    /** true = uma imagem só, sem dividir (para quem não tem VR box). */
    var mono = false
    var aoRecentralizar: () -> Unit = {}

    // deslocamento do menu causado pelo giro da cabeça (radianos)
    var giroX = 0f
    var giroY = 0f

    // controle Bluetooth (-1..1)
    var stickX = 0f
    var stickY = 0f

    private val cursor = PointF()
    private var cursorVisivel = false
    private var apertando = false
    private var sobre: Botao? = null
    private val areas = mutableListOf<Pair<RectF, Botao>>()
    private var ultimoFrame = 0L

    private var cena: Bitmap? = null
    private var telaCena: Canvas? = null
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val quadroRect = RectF()

    private val ossos = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20
    )

    fun atualizarMaos(novas: List<Mao>) {
        post { maos = novas; tratarGesto(); invalidate() }
    }

    fun alternarMenu() {
        menuAberto = !menuAberto
        if (menuAberto) aoRecentralizar()
        invalidate()
    }

    fun clicar() {
        areas.firstOrNull { it.first.contains(cursor.x, cursor.y) }?.second?.acao?.invoke()
        invalidate()
    }

    /** Converte ponto da câmera (0..1) para coordenada da cena. */
    private fun naCena(p: PointF) = PointF(
        quadroRect.left + p.x * quadroRect.width(),
        quadroRect.top + p.y * quadroRect.height()
    )

    private fun dist(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)

    private fun tratarGesto() {
        val mao = maos.firstOrNull()
        if (mao == null) { apertando = false; return }
        val p = mao.pontos.map { naCena(it) }
        val palma = dist(p[0], p[9]).coerceAtLeast(1f)
        val pinca = dist(p[4], p[8]) / palma   // polegar x indicador

        // quando os dedos começam a fechar, o cursor trava para não escapar do botão
        if (pinca > 0.6f) {
            if (!cursorVisivel) cursor.set(p[8].x, p[8].y)
            cursor.x += (p[8].x - cursor.x) * 0.5f
            cursor.y += (p[8].y - cursor.y) * 0.5f
        }
        cursorVisivel = true

        if (!apertando && pinca < 0.3f) { apertando = true; clicar() }
        else if (apertando && pinca > 0.5f) apertando = false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // o botão do Cardboard toca na tela
        if (e.action == MotionEvent.ACTION_DOWN) {
            val c = cena
            // em tela única o toque clica onde o dedo encostou
            if (mono && c != null) {
                cursor.set(e.x * c.width / width, e.y * c.height / height)
                cursorVisivel = true
            }
            clicar()
        }
        return true
    }

    private fun moverComControle() {
        val agora = System.nanoTime()
        val dt = ((agora - ultimoFrame) / 1e9f).coerceAtMost(0.05f)
        ultimoFrame = agora
        val c = cena ?: return
        if (abs(stickX) > 0.15f || abs(stickY) > 0.15f) {
            cursorVisivel = true
            cursor.x = (cursor.x + stickX * c.width * dt).coerceIn(0f, c.width.toFloat())
            cursor.y = (cursor.y + stickY * c.width * dt).coerceIn(0f, c.height.toFloat())
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val olhos = if (mono) 1 else 2
        val olho = width.toFloat() / olhos
        val w = if (mono) 1200 else 720
        val h = (w * height / olho).toInt()
        if (cena?.width != w || cena?.height != h) {
            cena = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            telaCena = Canvas(cena!!)
            cursor.set(w / 2f, h / 2f)
        }
        moverComControle()
        desenharCena(telaCena!!, w.toFloat(), h.toFloat())

        canvas.drawColor(Color.BLACK)
        for (i in 0 until olhos) {
            canvas.save()
            canvas.translate(i * olho, 0f)
            canvas.clipRect(0f, 0f, olho, height.toFloat())
            if (lente && !mono) desenharComLente(canvas, olho, height.toFloat())
            else canvas.drawBitmap(cena!!, null, RectF(0f, 0f, olho, height.toFloat()), tinta)
            canvas.restore()
        }
        if (!mono) {
            tinta.style = Paint.Style.FILL
            tinta.color = Color.DKGRAY
            canvas.drawRect(olho - 2, 0f, olho + 2, height.toFloat(), tinta)
        }
    }

    /** Distorção em barril para compensar as lentes. Ajuste K se precisar. */
    private fun desenharComLente(canvas: Canvas, w: Float, h: Float) {
        val n = 20
        val k = 0.18f
        val v = FloatArray((n + 1) * (n + 1) * 2)
        var i = 0
        for (y in 0..n) for (x in 0..n) {
            val nx = x * 2f / n - 1
            val ny = y * 2f / n - 1
            val f = 1.08f / (1 + k * (nx * nx + ny * ny))
            v[i++] = w / 2 * (1 + nx * f)
            v[i++] = h / 2 * (1 + ny * f)
        }
        canvas.drawBitmapMesh(cena!!, n, n, v, 0, null, 0, tinta)
    }

    private fun desenharCena(c: Canvas, w: Float, h: Float) {
        c.drawColor(Color.BLACK)
        quadro?.let {
            val escala = maxOf(w / it.width, h / it.height)
            val lw = it.width * escala
            val lh = it.height * escala
            quadroRect.set((w - lw) / 2, (h - lh) / 2, (w + lw) / 2, (h + lh) / 2)
            c.drawBitmap(it, null, quadroRect, tinta)
        }
        areas.clear()
        if (menuAberto) desenharMenu(c, w, h)
        desenharBotao(c, RectF(w / 2 - 70, h - 66, w / 2 + 70, h - 14),
            Botao(if (menuAberto) "FECHAR" else "MENU") { alternarMenu() })
        maos.forEach { desenharMao(c, it) }
        if (cursorVisivel) {
            tinta.style = Paint.Style.FILL
            tinta.color = if (apertando) Color.GREEN else Color.WHITE
            c.drawCircle(cursor.x, cursor.y, if (apertando) 7f else 10f, tinta)
        }
    }

    private fun desenharMenu(c: Canvas, w: Float, h: Float) {
        val f = w * 0.8f   // pixels por radiano
        val cx = w / 2 - giroX * f
        val cy = h / 2 + giroY * f
        val colunas = 3
        val bw = 170f
        val bh = 74f
        val esp = 12f
        val linhas = (botoes.size + colunas - 1) / colunas
        val pw = colunas * bw + (colunas + 1) * esp
        val ph = 50f + linhas * (bh + esp) + esp
        val esq = cx - pw / 2
        val topo = cy - ph / 2

        tinta.style = Paint.Style.FILL
        tinta.color = Color.argb(190, 20, 20, 30)
        c.drawRoundRect(RectF(esq, topo, esq + pw, topo + ph), 28f, 28f, tinta)
        texto(c, titulo, cx, topo + 34, 26f)

        botoes.forEachIndexed { i, b ->
            val x = esq + esp + (i % colunas) * (bw + esp)
            val y = topo + 50 + (i / colunas) * (bh + esp)
            desenharBotao(c, RectF(x, y, x + bw, y + bh), b)
        }
    }

    private fun desenharBotao(c: Canvas, r: RectF, b: Botao) {
        areas.add(r to b)
        val foco = cursorVisivel && r.contains(cursor.x, cursor.y)
        tinta.style = Paint.Style.FILL
        tinta.color = if (foco) Color.rgb(90, 120, 255) else Color.argb(220, 55, 55, 70)
        c.drawRoundRect(r, 18f, 18f, tinta)
        val rotulo = if (b.texto.length > 16) b.texto.take(15) + "…" else b.texto
        texto(c, rotulo, r.centerX(), r.centerY() + 7, 20f)
    }

    private fun texto(c: Canvas, s: String, x: Float, y: Float, tam: Float) {
        tinta.style = Paint.Style.FILL
        tinta.color = Color.WHITE
        tinta.textSize = tam
        tinta.textAlign = Paint.Align.CENTER
        c.drawText(s, x, y, tinta)
    }

    private fun desenharMao(c: Canvas, mao: Mao) {
        val p = mao.pontos.map { naCena(it) }
        val grossura = dist(p[0], p[9]) * 0.28f

        if (luva) {
            tinta.style = Paint.Style.FILL
            tinta.color = Color.rgb(225, 45, 55)
            val palma = Path().apply {
                moveTo(p[0].x, p[0].y)
                listOf(1, 5, 9, 13, 17).forEach { lineTo(p[it].x, p[it].y) }
                close()
            }
            c.drawPath(palma, tinta)
            tinta.style = Paint.Style.STROKE
            tinta.strokeCap = Paint.Cap.ROUND
            tinta.strokeWidth = grossura
            ossos.forEach { (a, b) -> c.drawLine(p[a].x, p[a].y, p[b].x, p[b].y, tinta) }
            // punho branco
            tinta.color = Color.WHITE
            tinta.strokeWidth = grossura * 1.5f
            c.drawLine(p[0].x - grossura, p[0].y, p[0].x + grossura, p[0].y, tinta)
        }

        // esqueleto: os ossos detectados
        tinta.style = Paint.Style.STROKE
        tinta.strokeWidth = 2f
        tinta.color = Color.CYAN
        ossos.forEach { (a, b) -> c.drawLine(p[a].x, p[a].y, p[b].x, p[b].y, tinta) }
        tinta.style = Paint.Style.FILL
        p.forEach { c.drawCircle(it.x, it.y, 3f, tinta) }

        // caixa mostrando onde a mão foi detectada
        val caixa = RectF(
            p.minOf { it.x } - grossura, p.minOf { it.y } - grossura,
            p.maxOf { it.x } + grossura, p.maxOf { it.y } + grossura
        )
        tinta.style = Paint.Style.STROKE
        tinta.strokeWidth = 2f
        tinta.color = Color.GREEN
        c.drawRoundRect(caixa, 12f, 12f, tinta)
        texto(c, "MÃO ${mao.nome}", caixa.centerX(), caixa.top - 8, 18f)
    }
}
