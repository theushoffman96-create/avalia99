package br.avalia99
import android.content.Intent
import android.media.projection.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private val capture = registerForActivityResult(StartActivityForResult()) {
        val data = it.data
        if (it.resultCode == RESULT_OK && data != null) {
            prefs.edit().putBoolean("wanted", true).apply()
            startForegroundService(Intent(this, CaptureService::class.java).putExtra("data", data))
        }
    }
    private val notify = registerForActivityResult(RequestPermission()) { askCapture() }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else if (Build.VERSION.SDK_INT >= 33) notify.launch("android.permission.POST_NOTIFICATIONS")
        else askCapture()
    }
    private fun askCapture() {
        val m = getSystemService(MediaProjectionManager::class.java)
        capture.launch(if (Build.VERSION.SDK_INT >= 34)
            m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else m.createScreenCaptureIntent())
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val flow = Db.get(this).offers().all()
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) {
            val list by flow.collectAsState(emptyList())
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
            val since = CaptureService.startedAt
            LazyColumn(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    val s = (now - since) / 1000
                    Text(if (since > 0) "Monitorando há %02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
                        else if (prefs.getBoolean("wanted", false)) "Captura interrompida: autorize novamente" else "Parado",
                        style = MaterialTheme.typography.titleLarge)
                    Button(::start, Modifier.fillMaxWidth(), enabled = since == 0L) { Text("INICIAR MONITORAMENTO") }
                    OutlinedButton({
                        prefs.edit().putBoolean("wanted", false).apply()
                        stopService(Intent(this@MainActivity, CaptureService::class.java))
                    }, Modifier.fillMaxWidth()) { Text("PARAR MONITORAMENTO") }
                    TextButton({ startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }) { Text("Configurar bateria") }
                    if (list.isNotEmpty()) Text("${list.size} ofertas • médias: R$ %.2f/km, R$ %.2f/h".format(BR,
                        list.map { it.perKm }.average(), list.map { it.perHour }.average()))
                    Text("Histórico (a primeira é a última analisada)")
                }
                items(list) { Card(colors = CardDefaults.cardColors(containerColor = Color(COLORS[minOf(it.rank, 2)]), contentColor = Color.White)) {
                    Text(it.text(), Modifier.fillMaxWidth().padding(12.dp)) } }
            }
        } } }
    }
}
