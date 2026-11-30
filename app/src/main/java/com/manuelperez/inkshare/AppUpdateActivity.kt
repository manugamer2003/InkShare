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
    val status = MutableLiveData(str(R.string.app_update_activity_comprobando_actualizaciones))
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
                status.value = str(R.string.app_update_activity_comprobando_actualizaciones)
                val next = AppUpdates.latest()
                release.value = next?.takeIf { it.code > AppUpdates.version(AppUpdates.installed(getApplication())) }
                status.value = when {
                    next == null -> str(R.string.app_update_activity_todavia_no_hay_una_actualizacion)
                    release.value == null -> str(R.string.app_update_activity_tienes_la_ultima_version_disponible)
                    else -> str(R.string.app_update_activity_inkshare_disponible_mb, next.name, next.size / 1024 / 1024, next.notes)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.app_update_activity_no_se_pudo_comprobar, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    fun download() {
        val next = release.value ?: return
        if (busy.value == true) return
        busy.value = true; progress.value = 0; downloaded.value = null
        job = viewModelScope.launch {
            try {
                status.value = str(R.string.app_update_activity_descargando_actualizacion_puedes_cancela)
                downloaded.value = AppUpdates.download(getApplication(), next) { progress.postValue(it) }
                status.value = str(R.string.app_update_activity_descarga_comprobada_pulsa_instalar_actua)
            } catch (e: CancellationException) { status.value = str(R.string.app_update_activity_descarga_cancelada_puedes_volver_a); throw e }
            catch (e: Exception) { status.value = str(R.string.app_update_activity_no_se_pudo_descargar, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    fun cancel() { job?.cancel() }
}

class AppUpdateActivity : AppCompatActivity() {
    private val model: AppUpdateModel by viewModels()
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install()
        else model.status.value = str(R.string.app_update_activity_no_se_ha_autorizado_la)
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
        label(str(R.string.app_update_activity_actualizar_inkshare), 26f)
        label(str(R.string.app_update_activity_version_instalada_android_te_pedira, AppUpdates.installed(this).versionName))
        val status = label("")
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; box.addView(this) }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text; setOnClickListener { action() }
            box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12; bottomMargin = 12 })
        }
        val check = button(str(R.string.app_update_activity_comprobar_de_nuevo)) { model.check() }
        val download = button(str(R.string.app_update_activity_descargar_actualizacion)) { model.download() }
        val install = button(str(R.string.app_update_activity_instalar_actualizacion)) { requestInstall() }
        val cancel = button(str(R.string.app_update_activity_cancelar_descarga)) { model.cancel() }
        button(str(R.string.common_volver)) { finish() }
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
            AlertDialog.Builder(this).setTitle(str(R.string.app_update_activity_permitir_la_actualizacion))
                .setMessage(str(R.string.app_update_activity_android_necesita_que_autorices_a))
                .setPositiveButton(str(R.string.app_update_activity_abrir_ajustes)) { _, _ ->
                    try { permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                    catch (_: Exception) { model.status.value = str(R.string.app_update_activity_no_se_pudieron_abrir_los) }
                }.setNegativeButton(str(R.string.common_cancelar), null).show()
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
                model.status.value = str(R.string.app_update_activity_confirma_la_actualizacion_en_el)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { model.status.value = str(R.string.app_update_activity_no_se_pudo_abrir_el, e.localizedMessage) }
        }
    }
}
