package com.manuelperez.inkshare

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.io.File

class AppUpdateModel(app: Application) : AndroidViewModel(app) {
    val status = MutableLiveData("Comprobando actualizaciones…")
    val release = MutableLiveData<AppRelease?>(null)
    val progress = MutableLiveData(0)
    val busy = MutableLiveData(false)
    val downloaded = MutableLiveData<File?>(null)
    private var job: Job? = null
    init { check() }
    fun check() {
        if (busy.value == true) return
        busy.value = true
        job = viewModelScope.launch {
            try {
                status.value = "Comprobando actualizaciones…"
                val next = AppUpdates.latest()
                release.value = next?.takeIf { it.code > AppUpdates.version(AppUpdates.installed(getApplication())) }
                status.value = when {
                    next == null -> "Todavía no hay una actualización publicada en GitHub."
                    release.value == null -> "Tienes la última versión disponible."
                    else -> "InkShare ${next.name} disponible · ${next.size / 1024 / 1024} MB\n\n${next.notes}"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = "No se pudo comprobar: ${e.localizedMessage}" }
            finally { busy.value = false }
        }
    }
    fun download() {
        val next = release.value ?: return
        if (busy.value == true) return
        busy.value = true; progress.value = 0; downloaded.value = null
        job = viewModelScope.launch {
            try {
                status.value = "Descargando actualización… Puedes cancelar."
                downloaded.value = AppUpdates.download(getApplication(), next) { progress.postValue(it) }
                status.value = "Descarga comprobada. Pulsa Instalar actualización para continuar."
            } catch (e: CancellationException) { status.value = "Descarga cancelada. Puedes volver a intentarlo."; throw e }
            catch (e: Exception) { status.value = "No se pudo descargar: ${e.localizedMessage}" }
            finally { busy.value = false }
        }
    }
    fun cancel() { job?.cancel() }
}

class AppUpdateActivity : AppCompatActivity() {
    private val model: AppUpdateModel by viewModels()
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install()
        else model.status.value = "No se ha autorizado la instalación. Puedes volver a pulsar Instalar actualización."
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 24, 32, 24) }
        setContentView(ScrollView(this).apply { id = R.id.main; setBackgroundResource(R.drawable.home_background); addView(box) })
        applyInsets()
        fun label(value: String, size: Float = 16f) = TextView(this).apply {
            text = value; textSize = size; setTextColor(android.graphics.Color.WHITE); setPadding(0, 12, 0, 12); box.addView(this)
        }
        label("Actualizar InkShare", 26f)
        label("Versión instalada: ${AppUpdates.installed(this).versionName}\nAndroid te pedirá confirmar la instalación. No necesitas desinstalar InkShare.")
        val status = label("")
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; box.addView(this) }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text; setOnClickListener { action() }
            box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12; bottomMargin = 12 })
        }
        val check = button("Comprobar de nuevo") { model.check() }
        val download = button("Descargar actualización") { model.download() }
        val install = button("Instalar actualización") { requestInstall() }
        val cancel = button("Cancelar descarga") { model.cancel() }
        button("Volver") { finish() }
        fun updateButtons() {
            check.isEnabled = model.busy.value != true
            download.isEnabled = model.busy.value != true && model.release.value != null
            install.isEnabled = model.busy.value != true && model.downloaded.value?.exists() == true
            cancel.isEnabled = model.busy.value == true
        }
        model.status.observe(this) { status.text = it }
        model.progress.observe(this) { progress.progress = it }
        model.busy.observe(this) { updateButtons() }
        model.release.observe(this) { updateButtons() }
        model.downloaded.observe(this) { updateButtons() }
    }
    private fun requestInstall() {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this).setTitle("Permitir la actualización")
                .setMessage("Android necesita que autorices a InkShare para instalar esta actualización. Activa el permiso y vuelve aquí.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    try { permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                    catch (_: Exception) { model.status.value = "No se pudieron abrir los ajustes de instalación de Android." }
                }.setNegativeButton("Cancelar", null).show()
        } else install()
    }
    private fun install() {
        val file = model.downloaded.value ?: return
        val release = model.release.value ?: return
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { AppUpdates.validateApk(this@AppUpdateActivity, file, release) }
                val uri = FileProvider.getUriForFile(this@AppUpdateActivity, "$packageName.files", file)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                model.status.value = "Confirma la actualización en el instalador de Android. Si la cancelas, puedes volver a intentarlo."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { model.status.value = "No se pudo abrir el instalador: ${e.localizedMessage}" }
        }
    }
}
