package com.manuelperez.inkshare

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

data class UserProfile(val uid: String, val username: String)
class UsernameTakenException : IllegalArgumentException(Texts.get(R.string.profile_repository_ese_nombre_ya_esta_ocupado))

class ProfileRepository(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {
    suspend fun get(uid: String): UserProfile? {
        val document = db.collection("users").document(uid).get(Source.SERVER).await()
        if (!document.exists()) return null
        val name = document.getString("username") ?: error(Texts.get(R.string.profile_repository_el_perfil_no_tiene_nombre))
        require(document.getString("uid") == uid && Username.valid(name)) { Texts.get(R.string.profile_repository_el_perfil_no_es_valido) }
        val reservation = db.collection("usernames").document(name).get(Source.SERVER).await()
        require(reservation.getString("uid") == uid) { Texts.get(R.string.profile_repository_el_nombre_no_esta_reservado) }
        return UserProfile(uid, name)
    }
    suspend fun create(uid: String, requested: String): UserProfile {
        val name = Username.parse(requested)
        val profileRef = db.collection("users").document(uid)
        val nameRef = db.collection("usernames").document(name)
        return db.runTransaction { tx ->
            val existingProfile = tx.get(profileRef)
            if (existingProfile.exists()) {
                val existingName = existingProfile.getString("username") ?: error(Texts.get(R.string.profile_repository_perfil_no_valido))
                require(existingProfile.getString("uid") == uid && Username.valid(existingName)) { Texts.get(R.string.profile_repository_perfil_no_valido) }
                require(tx.get(db.collection("usernames").document(existingName)).getString("uid") == uid) { Texts.get(R.string.profile_repository_la_reserva_del_nombre_no) }
                UserProfile(uid, existingName)
            } else {
                if (tx.get(nameRef).exists()) throw UsernameTakenException()
                tx.set(nameRef, mapOf("uid" to uid))
                tx.set(profileRef, mapOf("uid" to uid, "username" to name, "createdAt" to FieldValue.serverTimestamp()))
                UserProfile(uid, name)
            }
        }.await()
    }
}
