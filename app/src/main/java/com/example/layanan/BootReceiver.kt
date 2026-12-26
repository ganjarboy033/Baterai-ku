package com.example.layanan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.example.data.PengelolaPreferensi

/**
 * Mengaktifkan kembali pemantauan baterai secara otomatis setelah ponsel selesai reboot
 * jika layanan aktif dan (sedang mengisi daya atau mode selalu aktif dipilih).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pengaturan = PengelolaPreferensi(context).bacaPengaturan()
        if (!pengaturan.layananAktif) return

        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val sedangDicas = plugged != 0

        if (!pengaturan.autoAktifSaatDicas || sedangDicas) {
            BatteryService.kirimPerintah(context, BatteryService.AKSI_MULAI_LAYANAN)
        }
    }
}
