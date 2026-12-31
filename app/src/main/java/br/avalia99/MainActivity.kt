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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
        val dao = Db.get(this).offers()
        val flow = dao.all()
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) {
            val list by flow.collectAsState(emptyList())
            val scope = rememberCoroutineScope()
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            var since by remember { mutableLongStateOf(CaptureService.startedAt) }
            var ref by remember { mutableFloatStateOf(prefs.getFloat("min", 2.0f)) }
            var hour by remember { mutableStateOf(prefs.getBoolean("hour", true)) }
            LaunchedEffect(Unit) { while (true) {
                now = System.currentTimeMillis(); since = CaptureService.startedAt
                ref = prefs.getFloat("min", 2.0f); hour = prefs.getBoolean("hour", true)
                delay(1000)
            } }
            fun change(d: Float) {
                ref = (Math.round((ref + d) * 10) / 10f).coerceIn(1f, 8f)
                prefs.edit().putFloat("min", ref).apply()
            }
            val today = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
            }.timeInMillis
            val taken = list.filter { it.accepted }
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
                }
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text("Meu R$/km mínimo")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Button({ change(-0.1f) }) { Text("−") }
                        Text("R$ %.2f".format(BR, ref), style = MaterialTheme.typography.headlineSmall)
                        Button({ change(0.1f) }) { Text("+") }
                    }
                    TextButton({ hour = !hour; prefs.edit().putBoolean("hour", hour).apply() }) {
                        Text(if (hour) "Considerar R$/h: SIM" else "Considerar R$/h: NÃO") }
                } } }
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    var home by remember { mutableStateOf(prefs.getString("home", "") ?: "") }
                    var status by remember { mutableStateOf("") }
                    var on by remember { mutableStateOf(Radius.on(this@MainActivity)) }
                    var radius by remember { mutableIntStateOf(Radius.km(this@MainActivity)) }
                    fun move(d: Int) { radius = (radius + d).coerceIn(2, 100); prefs.edit().putInt("radius", radius).apply() }
                    Text("Raio a partir de casa", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(home, { home = it }, Modifier.fillMaxWidth(), label = { Text("Rua, número, bairro, cidade") })
                    Button({ status = "Procurando..."; Radius.saveHome(this@MainActivity, home) { status = it } }) { Text("Salvar endereço") }
                    Text(status)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Button({ move(-1) }) { Text("−") }
                        Text("$radius km", style = MaterialTheme.typography.headlineSmall)
                        Button({ move(1) }) { Text("+") }
                    }
                    TextButton({ on = !on; prefs.edit().putBoolean("radiusOn", on).apply() }) { Text(if (on) "Raio: LIGADO" else "Raio: DESLIGADO") }
                } } }
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text("Corridas aceitas", style = MaterialTheme.typography.titleMedium)
                    for ((name, group) in listOf("Hoje" to taken.filter { it.time >= today }, "Total" to taken))
                        Text("$name: ${group.size} • R$ %.2f • %.1f km • %d min".format(BR,
                            group.sumOf { it.value }, group.sumOf { it.km }, group.sumOf { it.minutes }))
                    Text("Valor bruto, sem descontar combustível e outros custos.", style = MaterialTheme.typography.bodySmall)
                } } }
                item { Text("Histórico de ofertas") }
                items(list) { Card(colors = CardDefaults.cardColors(containerColor = Color(COLORS[minOf(it.rank, 3)]), contentColor = Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(it.text())
                        TextButton({ scope.launch { dao.mark(it.id, !it.accepted) } }) {
                            Text(if (it.accepted) "✓ Aceita (toque para desfazer)" else "Marcar como aceita", color = Color.White) }
                    }
                } }
            }
        } } }
    }
}
