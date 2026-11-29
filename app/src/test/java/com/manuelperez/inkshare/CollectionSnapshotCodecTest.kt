package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CollectionSnapshotCodecTest {
    @Test fun `restart recovers complete collection and pending batch identifiers`() {
        val original = OfflineCollectionState(base = mapOf("12_normal" to 8), initialized = true)
            .enqueue(CollectionMutation("batch_abc", mapOf("12_normal" to -2, "44_foil" to 3)))
        val restored = CollectionSnapshotCodec.decode("alice", CollectionSnapshotCodec.encode("alice", original))
        assertEquals(original, restored)
        assertEquals(mapOf("12_normal" to 6, "44_foil" to 3), restored.counts())
        assertEquals(restored, restored.enqueue(original.pending.first()))
    }
    @Test fun `acknowledged batch stays deduplicated after restart`() {
        val batch = CollectionMutation("batch", mapOf("12_normal" to 4))
        val saved = OfflineCollectionState().enqueue(batch).acknowledge("batch", mapOf("12_normal" to 4))
        val restored = CollectionSnapshotCodec.decode("alice", CollectionSnapshotCodec.encode("alice", saved))
        assertEquals(saved, restored.enqueue(batch))
    }
    @Test fun `cannot load another accounts file`() {
        val json = CollectionSnapshotCodec.encode("alice", OfflineCollectionState())
        assertThrows(IllegalArgumentException::class.java) { CollectionSnapshotCodec.decode("bob", json) }
    }
    @Test fun `damaged file is an error not an empty collection`() {
        assertThrows(Exception::class.java) { CollectionSnapshotCodec.decode("alice", "{broken") }
    }
}
