package com.manuelperez.inkshare

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class Cuenta : AppCompatActivity() {
    private val model: CloudViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge()
        setContentView(R.layout.activity_cuenta)
        applyInsets()
        findViewById<TextView>(R.id.account).text = getString(R.string.cuenta_account_info, Session.username, model.email.value, Session.uid())
        findViewById<Button>(R.id.backup).setOnClickListener {
            confirm(getString(R.string.cuenta_backup), getString(R.string.cuenta_primero_se_enviaran_los_cambios)) { model.backup() }
        }
        findViewById<Button>(R.id.restore).setOnClickListener {
            confirm(getString(R.string.cuenta_importar_copia), getString(R.string.cuenta_se_combinara_la_copia_con)) { model.restore() }
        }
        findViewById<Button>(R.id.importLegacy).apply {
            visibility = if (model.hasPrevious) View.VISIBLE else View.GONE
            setOnClickListener { confirm(getString(R.string.cuenta_importlegacy), getString(R.string.cuenta_se_subiran_las_cartas_antiguas, Session.username)) { model.importLegacy() } }
        }
        findViewById<Button>(R.id.language).apply {
            val labels = AppLanguage.available.map { languageName(it) }
            text = getString(R.string.cuenta_language, languageName(AppLanguage.current()))
            setOnClickListener {
                val selected = AppLanguage.available.indexOf(AppLanguage.current()).coerceAtLeast(0)
                AlertDialog.Builder(this@Cuenta).setTitle(getString(R.string.cuenta_language_title))
                    .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, index ->
                        dialog.dismiss()
                        // La app se vuelve a dibujar sola con el idioma nuevo.
                        if (index != selected) AppLanguage.set(AppLanguage.available[index])
                    }.setNegativeButton(getString(R.string.common_cancelar), null).show()
            }
        }
        findViewById<Button>(R.id.logout).setOnClickListener {
            if (model.busy.value == true) return@setOnClickListener
            model.logout()
            lifecycleScope.launch {
                try { CredentialManager.create(this@Cuenta).clearCredentialState(ClearCredentialStateRequest()) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
                finally {
                    if (!isDestroyed) {
                        startActivity(Intent(this@Cuenta, InicioSesion::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        finish()
                    }
                }
            }
        }
        findViewById<Button>(R.id.checkNotifications).setOnClickListener {
            val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.cuenta_notificaciones))
                .setMessage(getString(R.string.cuenta_comprobando_permisos_y_registro_del))
                .setPositiveButton(getString(R.string.common_cerrar), null)
                .setNegativeButton(getString(R.string.cuenta_probar_aviso)) { _, _ ->
                    PushNotifications.localTest(applicationContext)
                    android.widget.Toast.makeText(this, getString(R.string.cuenta_revisa_la_bandeja_de_notificaciones), android.widget.Toast.LENGTH_LONG).show()
                }
                .setNeutralButton(getString(R.string.cuenta_ajustes)) { _, _ ->
                    val settings = if (android.os.Build.VERSION.SDK_INT >= 26)
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                    else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName"))
                    startActivity(settings)
                }.show()
            PushNotifications.diagnose(applicationContext) { message ->
                if (!isDestroyed && !isFinishing && dialog.isShowing) dialog.setMessage(message)
            }
        }
        findViewById<Button>(R.id.adminCatalogs).apply {
            visibility = if (CatalogUpdates.isAdmin()) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(this@Cuenta, CatalogAdmin::class.java)) }
        }
        findViewById<Button>(R.id.updateCatalogs).setOnClickListener {
            lifecycleScope.launch {
                val button = findViewById<Button>(R.id.updateCatalogs)
                button.isEnabled = false
                try { findViewById<TextView>(R.id.catalogStatus).text = CatalogUpdates.refresh(applicationContext, true) }
                finally { button.isEnabled = true }
            }
        }
        findViewById<Button>(R.id.checkAppUpdate).setOnClickListener { startActivity(Intent(this, AppUpdateActivity::class.java)) }
        findViewById<Button>(R.id.adminSql).apply {
            visibility = if (CatalogUpdates.isAdmin()) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(this@Cuenta, Consultas::class.java)) }
        }
        findViewById<Button>(R.id.adminRules).apply {
            visibility = if (CatalogUpdates.isAdmin()) View.VISIBLE else View.GONE
            setOnClickListener { RulesAnswersSheet().show(supportFragmentManager, "rulesAnswers") }
        }
        val collectionUid = Session.uid()
        lifecycleScope.launch {
            CollectionSync.account(collectionUid).load()
            CollectionSync.account(collectionUid).updates.collect {
                findViewById<TextView>(R.id.collectionSyncStatus).text = it.text
                findViewById<Button>(R.id.resolveCollectionConflict).visibility = if (it.conflictId == null) View.GONE else View.VISIBLE
            }
        }
        findViewById<Button>(R.id.retryCollectionSync).setOnClickListener {
            CollectionSync.activate(collectionUid)
        }
        findViewById<Button>(R.id.resolveCollectionConflict).setOnClickListener {
            val store = CollectionSync.account(collectionUid)
            val pending = store.updates.value
            val conflictId = pending.conflictId ?: return@setOnClickListener
            confirm(getString(R.string.cuenta_resolver_cambio_pendiente), pending.text + getString(R.string.cuenta_descartar_solo_este_cambio_o)) {
                lifecycleScope.launch {
                    try { store.synchronize(discardConflictId = conflictId) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { store.report(getString(R.string.cuenta_no_se_pudo_resolver_los, e.localizedMessage), conflictId) }
                }
            }
        }
        model.status.observe(this) { findViewById<TextView>(R.id.cloudStatus).text = it }
        model.busy.observe(this) { busy ->
            for (id in listOf(R.id.backup, R.id.restore, R.id.logout, R.id.importLegacy)) findViewById<View>(id).isEnabled = !busy
            findViewById<View>(R.id.cloudProgress).visibility = if (busy) View.VISIBLE else View.GONE
        }
    }
    private fun confirm(title: String, text: String, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton(getString(R.string.common_continuar)) { _, _ -> action() }.setNegativeButton(getString(R.string.common_cancelar), null).show()
    }
    private fun languageName(tag: String) = when (tag) {
        "es" -> getString(R.string.language_spanish)
        "en" -> getString(R.string.language_english)
        else -> getString(R.string.language_system)
    }
}
