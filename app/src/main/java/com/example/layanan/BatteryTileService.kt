package com.example.layanan

import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.data.PengelolaPreferensi
import com.example.model.InfoBaterai

/**
 * Quick Settings Tile di panel notifikasi Android (API 24+)
 * untuk menyalakan/mematikan pemantauan baterai dengan satu ketukan.
 */
@RequiresApi(Build.VERSION_CODES.N)
class BatteryTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        segarkanTampilanTile()
    }

    override fun onClick() {
        super.onClick()
        val preferensi = PengelolaPreferensi(this)
        val pengaturan = preferensi.bacaPengaturan()
        val statusBaru = !pengaturan.layananAktif

        preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_LAYANAN_AKTIF, statusBaru)
        if (statusBaru) {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
        } else {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_HENTIKAN_LAYANAN)
        }
        segarkanTampilanTile()
    }

    private fun segarkanTampilanTile() {
        val tile = qsTile ?: return
        val pengaturan = PengelolaPreferensi(this).bacaPengaturan()
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val info = InfoBaterai.dariIntent(this, sticky)

        tile.state = if (pengaturan.layananAktif) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (pengaturan.layananAktif) {
            "Alarm ${pengaturan.targetPersen}%"
        } else {
            "Alarm Mati"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = "${info.persentase}% • ${if (info.sedangMengisi) "Mengisi" else "Siaga"}"
        }
        tile.updateTile()
    }
}
