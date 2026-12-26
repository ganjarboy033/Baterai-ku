package com.example.model

import android.content.Intent
import android.os.BatteryManager

/**
 * Jenis status pengisian daya baterai saat ini.
 */
enum class JenisStatusPengisian {
    MENGISI,
    TIDAK_MENGISI,
    PENUH,
    TIDAK_DIKETAHUI
}

/**
 * Jenis sumber daya yang terhubung ke perangkat.
 */
enum class SumberDaya {
    AC,
    USB,
    NIRKABEL,
    BATERAI
}

/**
 * Jenis kondisi kesehatan baterai perangkat.
 */
enum class KesehatanBaterai {
    BAIK,
    TERLALU_PANAS,
    RUSAK,
    VOLTASE_TINGGI,
    DINGIN,
    NORMAL
}

/**
 * Status aktif alarm saat ini.
 */
enum class StatusAlarm {
    SIAGA,
    BERDERING_PENUH,
    BERDERING_PANAS,
    BERDERING_TES,
    DITUNDA
}

/**
 * Model data ringkas untuk informasi baterai real-time.
 */
data class InfoBaterai(
    val persentase: Int = 0,
    val sedangMengisi: Boolean = false,
    val statusPengisian: JenisStatusPengisian = JenisStatusPengisian.TIDAK_DIKETAHUI,
    val sumberDaya: SumberDaya = SumberDaya.BATERAI,
    val suhuCelsius: Float = 0f,
    val voltaseMv: Int = 0,
    val kesehatan: KesehatanBaterai = KesehatanBaterai.NORMAL
) {
    val voltaseVolt: Float
        get() = voltaseMv / 1000f

    companion object {
        /**
         * Mengonversi Intent ACTION_BATTERY_CHANGED menjadi objek InfoBaterai.
         */
        fun dariIntent(intent: Intent?): InfoBaterai {
            if (intent == null) return InfoBaterai()

            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val skala = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val persentase = if (level >= 0) ((level * 100f) / skala).toInt().coerceIn(0, 100) else 0

            val statusRaw = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            val pluggedRaw = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val suhuRaw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val voltaseMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val healthRaw = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)

            val statusPengisian = when (statusRaw) {
                BatteryManager.BATTERY_STATUS_CHARGING -> JenisStatusPengisian.MENGISI
                BatteryManager.BATTERY_STATUS_FULL -> JenisStatusPengisian.PENUH
                BatteryManager.BATTERY_STATUS_DISCHARGING,
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> JenisStatusPengisian.TIDAK_MENGISI
                else -> JenisStatusPengisian.TIDAK_DIKETAHUI
            }

            val sumberDaya = when (pluggedRaw) {
                BatteryManager.BATTERY_PLUGGED_AC -> SumberDaya.AC
                BatteryManager.BATTERY_PLUGGED_USB -> SumberDaya.USB
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> SumberDaya.NIRKABEL
                else -> SumberDaya.BATERAI
            }

            val kesehatan = when (healthRaw) {
                BatteryManager.BATTERY_HEALTH_GOOD -> KesehatanBaterai.BAIK
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> KesehatanBaterai.TERLALU_PANAS
                BatteryManager.BATTERY_HEALTH_DEAD,
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> KesehatanBaterai.RUSAK
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> KesehatanBaterai.VOLTASE_TINGGI
                BatteryManager.BATTERY_HEALTH_COLD -> KesehatanBaterai.DINGIN
                else -> KesehatanBaterai.NORMAL
            }

            val sedangMengisi = pluggedRaw != 0 ||
                statusPengisian == JenisStatusPengisian.MENGISI ||
                statusPengisian == JenisStatusPengisian.PENUH

            return InfoBaterai(
                persentase = persentase,
                sedangMengisi = sedangMengisi,
                statusPengisian = statusPengisian,
                sumberDaya = sumberDaya,
                suhuCelsius = suhuRaw / 10f,
                voltaseMv = voltaseMv,
                kesehatan = kesehatan
            )
        }
    }
}

/**
 * Model preferensi pengaturan alarm yang disimpan di perangkat.
 */
data class PengaturanAlarm(
    val autoAktifSaatDicas: Boolean = true,
    val layananAktif: Boolean = true,
    val alarmSuaraAktif: Boolean = true,
    val targetPersen: Int = 85, // Default sesuai konfirmasi pengguna: 85%
    val volumeAlarm: Int = 85,
    val bypassModeSenyap: Boolean = true,
    val autoHentiSaatDicabut: Boolean = true,
    val menitSnooze: Int = 2, // Default baru: 2 menit
    val getarAktif: Boolean = true,
    val senterAktif: Boolean = false,
    val peringatanSuhuAktif: Boolean = true,
    val batasSuhu: Int = 42, // Rentang 38°C - 50°C
    val modeRinganGo: Boolean = true, // Optimasi RAM & matikan animasi berlebih
    val uriNadaDering: String? = null,
    val namaNadaDering: String? = null
)

/**
 * Snapshot state gabungan antara informasi baterai dan status alarm untuk UI.
 */
data class StatusLayananUI(
    val infoBaterai: InfoBaterai = InfoBaterai(),
    val statusAlarm: StatusAlarm = StatusAlarm.SIAGA,
    val layananBerjalan: Boolean = false,
    val sisaMenitSnooze: Int = 0
)
