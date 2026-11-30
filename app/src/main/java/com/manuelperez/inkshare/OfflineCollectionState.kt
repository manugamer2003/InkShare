package com.manuelperez.inkshare

data class CollectionMutation(val id: String, val deltas: Map<String, Int>)

/** Immutable snapshots: the file is replaced successfully before publishing a new state. */
data class OfflineCollectionState(
    val base: Map<String, Int> = emptyMap(),
    val pending: List<CollectionMutation> = emptyList(),
    val acceptedIds: Set<String> = emptySet(),
    val initialized: Boolean = false
) {
    fun counts(): Map<String, Int> {
        val result = base.toMutableMap()
        pending.forEach { op -> op.deltas.forEach { (key, delta) ->
            result[key] = (result[key] ?: 0) + delta
        } }
        return result.filterValues { it > 0 }
    }

    fun enqueue(op: CollectionMutation): OfflineCollectionState {
        if (op.id in acceptedIds) return this
        require(op.id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        require(op.deltas.isNotEmpty() && op.deltas.size <= 100)
        val current = counts()
        op.deltas.forEach { (key, delta) ->
            CollectionEntry.fromKey(key, 0)
            require(delta != 0 && delta in -9999..9999)
            require((current[key] ?: 0) + delta in 0..9999) { Texts.get(R.string.offline_collection_state_cantidad_fuera_de_0_9999, key) }
        }
        return copy(pending = pending + op.copy(deltas = op.deltas.toMap()), acceptedIds = acceptedIds + op.id)
    }

    fun acknowledge(id: String, confirmed: Map<String, Int>): OfflineCollectionState {
        check(pending.firstOrNull()?.id == id)
        check(confirmed.keys == pending.first().deltas.keys)
        confirmed.forEach { (key, count) -> CollectionEntry.fromKey(key, count) }
        return copy(base = (base + confirmed).filterValues { it > 0 }, pending = pending.drop(1))
    }

    fun refresh(server: Map<String, Int>): OfflineCollectionState {
        check(pending.isEmpty()) { Texts.get(R.string.offline_collection_state_primero_hay_que_enviar_los) }
        server.forEach { (key, count) -> CollectionEntry.fromKey(key, count) }
        return copy(base = server.filterValues { it > 0 }, initialized = true)
    }
}
