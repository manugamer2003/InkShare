package com.manuelperez.inkshare

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore

/** Añade cartas a la Wishlist de la cuenta. Firestore guarda la escritura aunque no haya conexión. */
object WishlistStore {
    fun add(uid: String, cardIds: Collection<Int>, onFailure: (Exception) -> Unit) {
        val db = FirebaseFirestore.getInstance()
        val wishlist = db.collection("users").document(uid).collection("wishlist")
        cardIds.distinct().chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { id -> batch.set(wishlist.document(id.toString()), mapOf("cardId" to id, "updatedAt" to FieldValue.serverTimestamp())) }
            batch.commit().addOnFailureListener(onFailure)
        }
    }
}
