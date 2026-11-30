package com.manuelperez.inkshare

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.google.android.material.tabs.TabLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class Amigos : AppCompatActivity() {
    private val model: FriendsViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge()
        setContentView(R.layout.activity_amigos)
        applyInsets()
        if (savedInstanceState == null && intent.hasExtra("pushTab")) {
            model.tab = intent.getIntExtra("pushTab", 0).coerceIn(0, 2)
            intent.getStringExtra("pushBody")?.let { body ->
                AlertDialog.Builder(this).setTitle("InkShare").setMessage(body).setPositiveButton(getString(R.string.amigos_ver), null).show()
            }
        }
        val adapter = ArrayAdapter<String>(
            this,
            R.layout.item_friend,
            R.id.friendName,
            mutableListOf()
        )
        findViewById<ListView>(R.id.friendsList).apply {
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ ->
                if (model.busy.value == true) return@setOnItemClickListener
                if (model.tab != 0) {
                    val rows = if (model.tab == 1) model.incoming.value.orEmpty() else model.outgoing.value.orEmpty()
                    val request = rows.getOrNull(position) ?: return@setOnItemClickListener
                    val title = if (model.tab == 1) getString(R.string.amigos_solicitud_de, request.senderName) else getString(R.string.amigos_solicitud_a, request.receiverName)
                    val dialog = AlertDialog.Builder(this@Amigos).setTitle(title)
                    if (model.tab == 1) {
                        dialog.setMessage(getString(R.string.amigos_al_aceptar_ambos_podreis_consultar))
                            .setPositiveButton(getString(R.string.common_aceptar)) { _, _ -> model.accept(request) }
                            .setNegativeButton(getString(R.string.common_rechazar)) { _, _ -> model.dismiss(request) }
                            .setNeutralButton(getString(R.string.common_volver), null)
                    } else dialog.setMessage(getString(R.string.amigos_esta_pendiente_de_que_la))
                        .setPositiveButton(getString(R.string.amigos_cancelar_solicitud)) { _, _ -> model.dismiss(request) }
                        .setNegativeButton(getString(R.string.common_volver), null)
                    dialog.show()
                    return@setOnItemClickListener
                }
                val friend = model.friends.value.orEmpty().getOrNull(position) ?: return@setOnItemClickListener
                AlertDialog.Builder(this@Amigos).setTitle("@${friend.username}")
                    .setItems(arrayOf(getString(R.string.amigos_ver_coleccion), getString(R.string.amigos_ver_wishlist), getString(R.string.amigos_ver_cartas_a_la_venta), getString(R.string.amigos_eliminar_amigo))) { _, option ->
                        if (option == 0) {
                            startActivity(android.content.Intent(this@Amigos, Coleccion::class.java)
                                .putExtra("collectionOwnerUid", friend.uid)
                                .putExtra("collectionOwnerName", friend.username))
                        } else if (option == 1) {
                            startActivity(android.content.Intent(this@Amigos, Wishlist::class.java)
                                .putExtra("wishlistOwnerUid", friend.uid).putExtra("wishlistOwnerName", friend.username))
                        } else if (option == 2) {
                            startActivity(android.content.Intent(this@Amigos, Sales::class.java)
                                .putExtra("salesOwnerUid", friend.uid).putExtra("salesOwnerName", friend.username))
                        } else {
                            AlertDialog.Builder(this@Amigos).setTitle(getString(R.string.amigos_eliminar_a, friend.username))
                                .setMessage(getString(R.string.amigos_dejareis_de_poder_consultar_vuestras))
                                .setPositiveButton(getString(R.string.common_eliminar)) { _, _ -> model.remove(friend) }
                                .setNegativeButton(getString(R.string.common_cancelar), null).show()
                        }
                    }.setNegativeButton(getString(R.string.common_volver), null).show()
            }
        }
        findViewById<TextView>(R.id.myUsername).text = getString(R.string.amigos_tu_nombre, Session.username)
        findViewById<Button>(R.id.addFriend).setOnClickListener { model.add(findViewById<EditText>(R.id.friendUsername).text.toString()) }
        val tabs = findViewById<TabLayout>(R.id.friendTabs)
        tabs.addTab(tabs.newTab().setText(getString(R.string.amigos_amigos)))
        tabs.addTab(tabs.newTab().setText(getString(R.string.amigos_recibidas)))
        tabs.addTab(tabs.newTab().setText(getString(R.string.amigos_enviadas)))
        tabs.getTabAt(model.tab)?.select()
        fun refresh() {
            tabs.getTabAt(0)?.text = getString(R.string.amigos_tab_friends, model.friends.value.orEmpty().size)
            tabs.getTabAt(1)?.text = getString(R.string.amigos_tab_received, model.incoming.value.orEmpty().size)
            tabs.getTabAt(2)?.text = getString(R.string.amigos_tab_sent, model.outgoing.value.orEmpty().size)
            val rows = when (model.tab) {
                1 -> model.incoming.value.orEmpty().map { getString(R.string.amigos_toca_para_responder, it.senderName) }
                2 -> model.outgoing.value.orEmpty().map { getString(R.string.amigos_pendiente, it.receiverName) }
                else -> model.friends.value.orEmpty().map { "@${it.username}" }
            }
            adapter.clear(); adapter.addAll(rows)
            findViewById<TextView>(R.id.emptyFriends).apply {
                visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                text = when (model.tab) { 1 -> getString(R.string.amigos_no_hay_solicitudes_recibidas); 2 -> getString(R.string.amigos_no_hay_solicitudes_enviadas); else -> getString(R.string.amigos_todavia_no_tienes_amigos_en) }
            }
        }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { model.tab = tab.position; refresh() }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        model.friends.observe(this) { refresh() }
        model.incoming.observe(this) { refresh() }
        model.outgoing.observe(this) { refresh() }
        model.status.observe(this) { findViewById<TextView>(R.id.friendsStatus).text = it }
        model.busy.observe(this) { busy ->
            findViewById<View>(R.id.friendsProgress).visibility = if (busy) View.VISIBLE else View.GONE
            findViewById<View>(R.id.addFriend).isEnabled = !busy
        }
    }
}
