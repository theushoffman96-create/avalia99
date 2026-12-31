package br.avalia99
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.*
import android.media.*
import android.media.projection.*
import android.os.*
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.view.*
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*

class CaptureService : Service() {
    companion object { @Volatile var startedAt = 0L }
    private val thread = HandlerThread("capture").apply { start() }
    private val bg by lazy { Handler(thread.looper) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var held: Image? = null
    private var bitmap: Bitmap? = null
    private var overlay: Overlay? = null
    private var last = emptyList<Offer>()
    private var fullAt = 0L
    private var offerHigh: Boolean? = null
    @Volatile private var busy = false
    @Volatile private var alive = true
    private var scale = 1f
    private var lastHash = 0
    @Volatile private var gap = 300L // economia: mais rápido só com oferta na tela
    private val accepted = HashSet<String>()
    private val seen = HashMap<String, Long>()
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    private var scheduled = false
    private var lastRun = 0L
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                Parser.badges = emptyList()
                show(emptyList())
                bg.post { display?.surface = null; held?.close(); held = null } // para de capturar
            } else bg.post { lastHash = 0; display?.surface = reader?.surface }
        }
    }
    private val work = Runnable {
        scheduled = false
        if (alive && !busy && power.isInteractive) {
            lastRun = SystemClock.uptimeMillis()
            runCatching { analyze() }.onFailure { busy = false }
        }
    }
    // só acorda quando chega imagem nova; no mínimo 250 ms entre leituras
    private fun schedule() {
        if (scheduled || busy || held == null || !alive) return
        scheduled = true
        bg.postDelayed(work, (lastRun + gap - SystemClock.uptimeMillis()).coerceAtLeast(40))
    }

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { prefs().edit().putBoolean("wanted", false).apply(); stopSelf(); return START_NOT_STICKY }
        if (projection != null) return START_NOT_STICKY
        val data = intent?.getParcelableExtra<Intent>("data") ?: run { stopSelf(); return START_NOT_STICKY }
        try {
            nm.createNotificationChannel(NotificationChannel("m", "Monitoramento", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("a", "Avisos", NotificationManager.IMPORTANCE_HIGH))
            val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
            val note = Notification.Builder(this, "m").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Avalia 99 está monitorando").setOngoing(true)
                .addAction(Notification.Action.Builder(null, "PARAR", stop).build()).build()
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data)!!
            projection = p
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { lost() }
            }, Handler(mainLooper))
            val size = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val w = minOf(720, size.width()); scale = w.toFloat() / size.width()
            val h = (size.height() * scale).toInt()
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3); reader = r
            r.setOnImageAvailableListener({
                it.acquireLatestImage()?.let { img -> held?.close(); held = img; schedule() }
            }, bg)
            display = p.createVirtualDisplay("avalia", w, h, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            overlay = Overlay(this, { show(last) }, { o ->
                accepted += o.key
                scope.launch { Db.get(this@CaptureService).offers().accept(o.value, o.km, o.minutes) }
                show(last)
            }, { prefs().edit().putBoolean("wanted", false).apply(); stopSelf() })
            ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }, ContextCompat.RECEIVER_NOT_EXPORTED)
            startedAt = System.currentTimeMillis()
        } catch (e: Exception) { lost() }
        return START_NOT_STICKY
    }

    private fun analyze() {
        val img = held ?: return
        held = null
        val blocked = overlay?.masks().orEmpty().filter { !it.isEmpty }.map { r ->
            Rect((r.left * scale).toInt() - 4, (r.top * scale).toInt() - 4, (r.right * scale).toInt() + 4, (r.bottom * scale).toInt() + 4)
        }
        val bmp = img.use {
            val plane = it.planes[0]
            val buf = plane.buffer
            // compara antes de copiar: tela igual não gasta OCR nem memória
            var hash = 1
            for (y in it.height / 10 until it.height * 9 / 10 step 8)
                for (x in 0 until it.width step 8)
                    if (blocked.none { r -> r.contains(x, y) })
                        hash = 31 * hash + buf.getInt(y * plane.rowStride + x * plane.pixelStride)
            if (hash == lastHash) return
            lastHash = hash
            val stride = plane.rowStride / plane.pixelStride
            val b = bitmap?.takeIf { old -> old.width == stride && old.height == it.height }
                ?: Bitmap.createBitmap(stride, it.height, Bitmap.Config.ARGB_8888).also { n -> bitmap = n }
            buf.rewind()
            b.copyPixelsFromBuffer(buf); b
        }
        val paint = Paint().apply { color = Color.BLACK }
        val canvas = Canvas(bmp)
        blocked.forEach { canvas.drawRect(it, paint) }
        busy = true
        ocr.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { result ->
                if (alive && power.isInteractive) gap = if (show(keep(Parser.parse(result.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                    l.boundingBox?.takeIf { box -> blocked.none { Rect.intersects(it, box) && it.left < box.left + box.height() * 21 / 2 } }
                        ?.let { r -> Parser.Line(l.text, r.top, r.height(), r.left) } }))) > 0) 300L else 300L
            }
            .addOnFailureListener { lastHash = 0 }
            .addOnCompleteListener { busy = false; bg.post { schedule() } }
    }

    private fun keep(read: List<Offer>): List<Offer> {
        val now = SystemClock.uptimeMillis()
        val hidden = read.isNotEmpty() && read.size < last.size && now - fullAt < 2_000 &&
            read.all { o -> last.any { it.key == o.key } }
        if (hidden) return last
        fullAt = now
        offerHigh = if (Parser.priceTop < 0) null else Parser.priceTop < (bitmap?.height ?: 0) * 0.45
        return read
    }

    private fun show(offers: List<Offer>): Int {
        val v = overlay ?: return 0
        last = offers
        v.showBadges(Parser.badges, scale)
        val rated = offers.map { val r = Parser.rankFor(it.perKm, it.perHour, v.ref, v.useHour && it.key !in Parser.noTime)
            Radius.rate(this, it.copy(rank = if (it.partial && r > 0) 3 else r)) { bg.post { show(last) } } }
        v.offerHigh = offerHigh
        v.render(rated, accepted, Parser.detailOpen || Parser.lalamove, Parser.lalamove)
        val now = System.currentTimeMillis()
        for (o in rated) {
            if (Radius.pending(this, o)) continue
            val key = "${o.value}|${o.km}|${o.minutes}"
            if (now - (seen[key] ?: 0L) > 600_000) scope.launch { Db.get(this@CaptureService).offers().add(o) }
            seen[key] = now
        }
        return Parser.badges.size + rated.size
    }

    private fun prefs() = getSharedPreferences("s", MODE_PRIVATE)

    private fun lost() {
        if (!alive) return
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(2, Notification.Builder(this, "a").setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Captura encerrada").setContentText("Toque para reautorizar.")
            .setContentIntent(open).setAutoCancel(true).build())
        stopSelf()
    }

    override fun onDestroy() {
        alive = false; startedAt = 0
        overlay?.remove()
        runCatching { unregisterReceiver(screen) }
        bg.post { held?.close(); display?.release(); reader?.close(); projection?.stop(); thread.quitSafely() }
        super.onDestroy()
    }
}
