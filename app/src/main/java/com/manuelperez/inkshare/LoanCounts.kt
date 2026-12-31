package com.manuelperez.inkshare

import com.google.firebase.firestore.DocumentSnapshot

/** Copias que tienes prestadas ahora (préstamos activos en los que prestas tú), por clave de colección ("123_normal"). */
object LoanCounts {
    fun fromDocs(uid: String, docs: List<DocumentSnapshot>): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        docs.filter { it.getString("lenderUid") == uid && it.getString("status") != "closed" }.forEach { doc ->
            val items = doc.get("items") as? List<*> ?: return@forEach
            val remaining = doc.get("remaining") as? List<*>
            items.forEachIndexed { index, raw ->
                val item = raw as? Map<*, *> ?: return@forEachIndexed
                val id = (item["cardId"] as? Number)?.toInt() ?: return@forEachIndexed
                val count = (remaining?.getOrNull(index) as? Number)?.toInt() ?: (item["quantity"] as? Number)?.toInt() ?: 0
                if (count > 0) result.merge(CollectionStore.key(id, item["foil"] == true), count, Int::plus)
            }
        }
        return result
    }
}
