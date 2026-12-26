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
    @Volatile private var busy = false
    @Volatile private var alive = true
    private var scale = 1f
    private var lastHash = 0
    private val seen = HashMap<String, Long>()
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { show(emptyList()); lastHash = 0 }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!alive) return
            if (!busy && power.isInteractive) runCatching { analyze() }.onFailure { busy = false }
            bg.postDelayed(this, 600)
        }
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
            val w = minOf(1080, size.width()); scale = w.toFloat() / size.width()
            val h = (size.height() * scale).toInt()
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3); reader = r
            r.setOnImageAvailableListener({
                it.acquireLatestImage()?.let { img -> held?.close(); held = img }
            }, bg)
            display = p.createVirtualDisplay("avalia", w, h, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            overlay = Overlay(this) { show(last) }
            ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            startedAt = System.currentTimeMillis()
            bg.post(tick)
        } catch (e: Exception) { lost() }
        return START_NOT_STICKY
    }

    private fun analyze() {
        val img = held ?: return
        held = null
        val bmp = img.use {
            val plane = it.planes[0]
            val stride = plane.rowStride / plane.pixelStride
            val b = bitmap?.takeIf { old -> old.width == stride && old.height == it.height }
                ?: Bitmap.createBitmap(stride, it.height, Bitmap.Config.ARGB_8888).also { n -> bitmap = n }
            b.copyPixelsFromBuffer(plane.buffer); b
        }
        // apaga a própria janela para o OCR não ler os nossos valores
        val paint = Paint().apply { color = Color.BLACK }
        val canvas = Canvas(bmp)
        overlay?.masks()?.forEach { r ->
            canvas.drawRect(r.left * scale, r.top * scale, r.right * scale, r.bottom * scale, paint)
        }
        var hash = 1
        for (y in bmp.height / 5 until bmp.height step 12)
            for (x in 0 until bmp.width step 12) hash = 31 * hash + bmp.getPixel(x, y)
        if (hash == lastHash) return
        lastHash = hash
        busy = true
        ocr.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { if (alive && power.isInteractive) show(Parser.parse(it.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                l.boundingBox?.let { r -> Parser.Line(l.text, r.top, r.height()) } })) }
            .addOnFailureListener { lastHash = 0 }
            .addOnCompleteListener { busy = false }
    }

    private fun show(offers: List<Offer>) {
        val v = overlay ?: return
        last = offers
        val rated = offers.map { it.copy(rank = Parser.rankFor(it.perKm, it.perHour, v.ref, v.useHour)) }
        v.render(rated)
        val now = System.currentTimeMillis()
        for (o in rated) {
            val key = "${o.value}|${o.km}|${o.minutes}"
            if (now - (seen[key] ?: 0L) > 600_000) scope.launch { Db.get(this@CaptureService).offers().add(o) }
            seen[key] = now
        }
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
