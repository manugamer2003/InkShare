package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel

/** Atajos para leer textos de strings.xml (traducibles) desde ViewModels y otras clases. */
fun AndroidViewModel.str(@StringRes id: Int, vararg args: Any?): String = getApplication<Application>().getString(id, *args)
fun Context.str(@StringRes id: Int, vararg args: Any?): String = getString(id, *args)
