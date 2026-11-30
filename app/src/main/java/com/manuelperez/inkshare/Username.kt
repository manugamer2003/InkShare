package com.manuelperez.inkshare

import java.util.Locale

object Username {
    fun canonical(value: String) = value.trim().lowercase(Locale.ROOT)
    fun valid(value: String) = Regex("[a-z0-9_]{3,20}").matches(value)
    fun parse(value: String): String = canonical(value).also {
        require(valid(it)) { Texts.get(R.string.username_usa_entre_3_y_20) }
    }
}
