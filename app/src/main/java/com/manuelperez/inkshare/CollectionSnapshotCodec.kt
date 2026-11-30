package com.manuelperez.inkshare

import org.json.JSONArray
import org.json.JSONObject

object CollectionSnapshotCodec {
    fun decode(uid: String, text: String): OfflineCollectionState {
        val json = JSONObject(text)
        require(json.getInt("version") == 1 && json.getString("uid") == uid) { Texts.get(R.string.collection_snapshot_codec_archivo_local_no_valido) }
        fun counts(obj: JSONObject): Map<String, Int> = obj.keys().asSequence().associateWith { obj.getInt(it) }
        val base = counts(json.getJSONObject("base"))
        base.forEach { (key, count) -> CollectionEntry.fromKey(key, count) }
        val pending = json.getJSONArray("pending").let { array -> (0 until array.length()).map { index ->
            val op = array.getJSONObject(index)
            CollectionMutation(op.getString("id"), counts(op.getJSONObject("deltas"))).also {
                require(it.deltas.isNotEmpty() && it.deltas.size <= 100)
                it.deltas.forEach { (key, delta) -> CollectionEntry.fromKey(key, 0); require(delta != 0 && delta in -9999..9999) }
            }
        } }
        val ids = json.getJSONArray("acceptedIds").let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }
        require(pending.all { it.id in ids } && pending.map { it.id }.distinct().size == pending.size)
        return OfflineCollectionState(base, pending, ids, json.getBoolean("initialized"))
    }

    fun encode(uid: String, state: OfflineCollectionState): String {
        val json = JSONObject().put("version", 1).put("uid", uid)
            .put("initialized", state.initialized).put("base", JSONObject(state.base))
            .put("counts", JSONObject(state.counts()))
            .put("acceptedIds", JSONArray(state.acceptedIds.toList()))
            .put("pending", JSONArray().apply { state.pending.forEach {
                put(JSONObject().put("id", it.id).put("deltas", JSONObject(it.deltas)))
            } })
        return json.toString()
    }
}
