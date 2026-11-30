package com.manuelperez.inkshare

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

class Torneos : AppCompatActivity() {
    private val model: TournamentViewModel by viewModels()
    private var refreshJob: Job? = null

    override fun onStart() {
        super.onStart()
        refreshJob = lifecycleScope.launch {
            while (isActive) { delay(60000); model.trackedQuery?.let { model.search(it.first, it.second, it.third.first, it.third.second) } }
        }
    }
    override fun onStop() { refreshJob?.cancel(); super.onStop() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_torneos); applyInsets()
        val url = findViewById<EditText>(R.id.tournamentUrl)
        val user = findViewById<EditText>(R.id.tournamentUser)
        val prefs = getSharedPreferences("tournaments-${CollectionDisk.accountKey(Session.uid())}", MODE_PRIVATE)
        if (savedInstanceState == null) { url.setText(prefs.getString("url", "")); user.setText(prefs.getString("user", Session.username)) }
        val rounds = findViewById<EditText>(R.id.tournamentRounds)
        val cut = findViewById<Spinner>(R.id.tournamentCut)
        cut.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf(getString(R.string.torneos_corte_publicado_sugerido), "Top 4", "Top 8"))
        findViewById<Button>(R.id.tournamentSearch).setOnClickListener {
            val total = rounds.text.toString().trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (rounds.text.isNotBlank() && (total == null || total !in 1..15)) { rounds.error = getString(R.string.torneos_rounds_range); return@setOnClickListener }
            val top = when (cut.selectedItemPosition) { 1 -> 4; 2 -> 8; else -> null }
            model.trackedQuery = Triple(url.text.toString(), user.text.toString(), total to top)
            model.search(url.text.toString(), user.text.toString(), total, top)
            if (model.officialUrl != null) prefs.edit().putString("url", model.officialUrl).putString("user", user.text.toString().trim()).apply()
        }
        findViewById<Button>(R.id.tournamentOfficial).setOnClickListener {
            val link = model.officialUrl ?: return@setOnClickListener
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
            catch (_: android.content.ActivityNotFoundException) { Toast.makeText(this, getString(R.string.torneos_no_hay_navegador_disponible), Toast.LENGTH_SHORT).show() }
        }
        findViewById<Button>(R.id.tournamentBack).setOnClickListener { finish() }
        model.odds.observe(this) { findViewById<TextView>(R.id.tournamentOdds).text = it }
        model.status.observe(this) { findViewById<TextView>(R.id.tournamentStatus).text = it }
        model.results.observe(this) { findViewById<TextView>(R.id.tournamentResults).text = it.joinToString("\n\n") { player -> player.display() } }
        model.busy.observe(this) {
            findViewById<Button>(R.id.tournamentSearch).isEnabled = !it
            findViewById<Button>(R.id.tournamentOfficial).isEnabled = model.officialUrl != null
        }
    }
}
