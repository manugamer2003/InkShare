package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class OfflineCollectionStateTest {
    @Test fun `edits and foil are kept separately until acknowledged`() {
        val state = OfflineCollectionState(base = mapOf("1_normal" to 3))
            .enqueue(CollectionMutation("a", mapOf("1_normal" to -1, "1_foil" to 2)))
        assertEquals(mapOf("1_normal" to 2, "1_foil" to 2), state.counts())
        assertEquals(1, state.pending.size)
    }
    @Test fun `retrying a saved batch never doubles it even after acknowledgement`() {
        val batch = CollectionMutation("batch", mapOf("1_normal" to 4))
        val state = OfflineCollectionState().enqueue(batch)
        assertEquals(state, state.enqueue(batch))
        val saved = state.acknowledge("batch", mapOf("1_normal" to 4))
        assertEquals(saved, saved.enqueue(batch))
    }
    @Test fun `concurrent server additions and newer local edits survive acknowledgement`() {
        val state = OfflineCollectionState(base = mapOf("1_normal" to 3))
            .enqueue(CollectionMutation("a", mapOf("1_normal" to 1)))
            .enqueue(CollectionMutation("b", mapOf("1_normal" to 2)))
        val acknowledged = state.acknowledge("a", mapOf("1_normal" to 6))
        assertEquals(8, acknowledged.counts()["1_normal"])
        assertEquals(listOf("b"), acknowledged.pending.map { it.id })
    }
    @Test fun `a batch over the limit is rejected atomically`() {
        val state = OfflineCollectionState(base = mapOf("1_normal" to 9999))
        assertThrows(IllegalArgumentException::class.java) {
            state.enqueue(CollectionMutation("a", mapOf("2_foil" to 3, "1_normal" to 1)))
        }
        assertEquals(mapOf("1_normal" to 9999), state.counts())
        assertTrue(state.pending.isEmpty())
    }
    @Test fun `zero quantity disappears and remote snapshot cannot erase pending work`() {
        val state = OfflineCollectionState(base = mapOf("1_normal" to 1))
            .enqueue(CollectionMutation("a", mapOf("1_normal" to -1)))
        assertTrue(state.counts().isEmpty())
        assertThrows(IllegalStateException::class.java) { state.refresh(emptyMap()) }
        assertTrue(state.acknowledge("a", mapOf("1_normal" to 0)).base.isEmpty())
    }
    @Test fun `accounts have independent queues`() {
        val first = OfflineCollectionState().enqueue(CollectionMutation("a", mapOf("1_normal" to 2)))
        val second = OfflineCollectionState()
        assertEquals(2, first.counts()["1_normal"])
        assertTrue(second.counts().isEmpty())
    }
}
