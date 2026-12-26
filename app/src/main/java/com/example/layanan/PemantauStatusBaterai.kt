package com.example.layanan

import com.example.model.StatusLayananUI
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Hub ringan dalam proses untuk membagikan perubahan status baterai & alarm ke MainActivity
 * tanpa ketergantungan library Kotlin Coroutines atau LiveData tambahan.
 */
object PemantauStatusBaterai {

    @Volatile
    var statusSaatIni: StatusLayananUI = StatusLayananUI()
        private set

    private val daftarPendengar = CopyOnWriteArraySet<(StatusLayananUI) -> Unit>()

    fun daftar(pendengar: (StatusLayananUI) -> Unit) {
        daftarPendengar.add(pendengar)
        pendengar(statusSaatIni)
    }

    fun lepas(pendengar: (StatusLayananUI) -> Unit) {
        daftarPendengar.remove(pendengar)
    }

    fun perbarui(statusBaru: StatusLayananUI) {
        statusSaatIni = statusBaru
        for (pendengar in daftarPendengar) {
            pendengar(statusBaru)
        }
    }
}
