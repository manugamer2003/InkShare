package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel

/** Atajos para leer textos de strings.xml (traducibles) desde ViewModels y otras clases. */
fun AndroidViewModel.str(@StringRes id: Int, vararg args: Any?): String = getApplication<Application>().getString(id, *args)
fun Context.str(@StringRes id: Int, vararg args: Any?): String = getString(id, *args)

/** Textos para código sin Context a mano (descargas, sincronización...). Se inicializa en InkShareApplication. */
object Texts {
    private var app: Context? = null
    fun init(context: Context) { app = context.applicationContext }
    /** En los tests de JVM no hay app: se devuelve el identificador para que los errores sigan funcionando. */
    fun get(@StringRes id: Int, vararg args: Any?): String = app?.getString(id, *args) ?: "string:$id"
}
