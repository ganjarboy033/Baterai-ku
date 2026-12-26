package com.example.layanan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.PengelolaPreferensi

/**
 * Penerima siaran koneksi daya:
 * - ACTION_POWER_CONNECTED: otomatis menyalakan BatteryService jika Auto-Aktif Saat Dicas aktif.
 * - ACTION_POWER_DISCONNECTED: otomatis menghentikan alarm dan layanan jika Auto-Henti aktif
 *   agar hemat RAM dan baterai (khususnya di perangkat Android Go).
 */
class PowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val aksi = intent?.action ?: return
        val pengaturan = PengelolaPreferensi(context).bacaPengaturan()

        when (aksi) {
            Intent.ACTION_POWER_CONNECTED -> {
                if (pengaturan.autoAktifSaatDicas && pengaturan.layananAktif) {
                    BatteryService.kirimPerintah(context, BatteryService.AKSI_MULAI_LAYANAN)
                }
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                if (pengaturan.autoHentiSaatDicabut) {
                    BatteryService.kirimPerintah(context, BatteryService.AKSI_CAS_DICABUT)
                }
            }
        }
    }
}
