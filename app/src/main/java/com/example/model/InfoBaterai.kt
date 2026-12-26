package com.example.model

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build

enum class JenisStatusPengisian {
    MENGISI,
    TIDAK_MENGISI,
    PENUH,
    TIDAK_DIKETAHUI
}

enum class SumberDaya {
    AC,
    USB,
    NIRKABEL,
    BATERAI
}

enum class JenisCharger {
    FAST_CHARGING,
    NORMAL_AC,
    USB,
    NIRKABEL,
    TIDAK_TERHUBUNG
}

enum class KesehatanBaterai {
    BAIK,
    TERLALU_PANAS,
    RUSAK,
    VOLTASE_TINGGI,
    DINGIN,
    NORMAL
}

enum class StatusAlarm {
    SIAGA,
    BERDERING_PENUH,
    BERDERING_LEMAH,
    BERDERING_PANAS,
    BERDERING_TES,
    DITUNDA
}

enum class KondisiSuara {
    PENUH,
    LEMAH,
    OVERHEAT,
    DICOLOK,
    DICABUT
}

enum class PolaGetar(val kunci: String) {
    PENDEK("pendek"),
    PANJANG("panjang"),
    DETAK_JANTUNG("detak_jantung"),
    BERULANG("berulang");

    companion object {
        fun dariKunci(kunci: String?): PolaGetar {
            return entries.firstOrNull { it.kunci == kunci } ?: BERULANG
        }
    }
}

enum class WarnaAksen(val kunci: String, val hexUtama: Int, val hexContainer: Int, val hexOnPrimary: Int) {
    MINT("mint", 0xFF57DDBF.toInt(), 0xFF0F4036.toInt(), 0xFF00332A.toInt()),
    BIRU_ES("biru_es", 0xFF67D3FF.toInt(), 0xFF103A4F.toInt(), 0xFF002F44.toInt()),
    UNGU("ungu", 0xFFB9A2FF.toInt(), 0xFF33265A.toInt(), 0xFF22134D.toInt()),
    ORANYE("oranye", 0xFFFFB169.toInt(), 0xFF4B2B0D.toInt(), 0xFF3D1D00.toInt());

    companion object {
        fun dariKunci(kunci: String?): WarnaAksen {
            return entries.firstOrNull { it.kunci == kunci } ?: MINT
        }
    }
}

enum class GayaIndikatorMelayang(val kunci: String) {
    KAPSUL("kapsul"),
    GARIS_TEPI("garis_tepi");

    companion object {
        fun dariKunci(kunci: String?): GayaIndikatorMelayang {
            return entries.firstOrNull { it.kunci == kunci } ?: KAPSUL
        }
    }
}

/**
 * Model data diagnostik baterai lengkap & mentah (untuk panel debug).
 */
data class InfoBaterai(
    val persentase: Int = 0,
    val sedangMengisi: Boolean = false,
    val statusPengisian: JenisStatusPengisian = JenisStatusPengisian.TIDAK_DIKETAHUI,
    val sumberDaya: SumberDaya = SumberDaya.BATERAI,
    val jenisCharger: JenisCharger = JenisCharger.TIDAK_TERHUBUNG,
    val suhuCelsius: Float = 0f,
    val suhuMentah: Int = 0,
    val voltaseMv: Int = 0,
    val arusMa: Int = 0,
    val arusMentah: Long = 0L,
    val dayaWatt: Float = 0f,
    val kabelLambat: Boolean = false,
    val estimasiMenitPenuh: Int = -1,
    val estimasiWearPersen: Int = -1,
    val kesehatan: KesehatanBaterai = KesehatanBaterai.NORMAL,
    val statusRawInt: Int = 0,
    val pluggedRawInt: Int = 0,
    val jumlahEventMasuk: Int = 0
) {
    val voltaseVolt: Float
        get() = voltaseMv / 1000f

    companion object {
        /**
         * Mengonversi Intent ACTION_BATTERY_CHANGED + properti BatteryManager menjadi InfoBaterai.
         */
        fun dariIntent(context: Context, intent: Intent?, jumlahEvent: Int = 0): InfoBaterai {
            if (intent == null) return InfoBaterai(jumlahEventMasuk = jumlahEvent)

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

            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val arusMentah = runCatching {
                bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0L
            }.getOrDefault(0L)

            // Normalisasi satuan arus: sebagian vendor melaporkan mikroampere (µA), sebagian miliampere (mA)
            val arusAbs = kotlin.math.abs(arusMentah)
            val arusMa = when {
                arusAbs == 0L || arusAbs == Long.MIN_VALUE -> 0
                arusAbs >= 10_000L -> (arusAbs / 1000L).toInt()
                else -> arusAbs.toInt()
            }

            val dayaWatt = if (voltaseMv > 0 && arusMa > 0) {
                (voltaseMv / 1000f) * (arusMa / 1000f)
            } else {
                0f
            }

            val jenisCharger = when {
                !sedangMengisi -> JenisCharger.TIDAK_TERHUBUNG
                pluggedRaw == BatteryManager.BATTERY_PLUGGED_WIRELESS -> JenisCharger.NIRKABEL
                pluggedRaw == BatteryManager.BATTERY_PLUGGED_USB -> JenisCharger.USB
                dayaWatt >= 14f || arusMa >= 2500 -> JenisCharger.FAST_CHARGING
                else -> JenisCharger.NORMAL_AC
            }

            val kabelLambat = sedangMengisi &&
                statusPengisian != JenisStatusPengisian.PENUH &&
                arusMa in 1..499

            val estimasiMenitPenuh = if (sedangMengisi && statusPengisian != JenisStatusPengisian.PENUH) {
                val sisaSistemMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { bm?.computeChargeTimeRemaining() ?: -1L }.getOrDefault(-1L)
                } else {
                    -1L
                }
                if (sisaSistemMs > 0L) {
                    (sisaSistemMs / 60_000L).toInt().coerceAtLeast(1)
                } else if (arusMa >= 200 && persentase < 100) {
                    // Estimasi fallback ringan berbasis kapasitas umum ~4500 mAh
                    val sisaMah = ((100 - persentase) / 100f) * 4500f
                    ((sisaMah / arusMa.toFloat()) * 60f).toInt().coerceIn(1, 600)
                } else {
                    -1
                }
            } else {
                -1
            }

            // Estimasi kasar kesehatan/wear berdasarkan status sistem atau charge counter
            val estimasiWearPersen = when (kesehatan) {
                KesehatanBaterai.RUSAK -> 45
                KesehatanBaterai.TERLALU_PANAS -> 15
                KesehatanBaterai.VOLTASE_TINGGI -> 20
                else -> -1
            }

            return InfoBaterai(
                persentase = persentase,
                sedangMengisi = sedangMengisi,
                statusPengisian = statusPengisian,
                sumberDaya = sumberDaya,
                jenisCharger = jenisCharger,
                suhuCelsius = suhuRaw / 10f,
                suhuMentah = suhuRaw,
                voltaseMv = voltaseMv,
                arusMa = arusMa,
                arusMentah = arusMentah,
                dayaWatt = dayaWatt,
                kabelLambat = kabelLambat,
                estimasiMenitPenuh = estimasiMenitPenuh,
                estimasiWearPersen = estimasiWearPersen,
                kesehatan = kesehatan,
                statusRawInt = statusRaw,
                pluggedRawInt = pluggedRaw,
                jumlahEventMasuk = jumlahEvent
            )
        }
    }
}

/**
 * Model preferensi lengkap aplikasi.
 */
data class PengaturanAlarm(
    val autoAktifSaatDicas: Boolean = true,
    val layananAktif: Boolean = true,
    val autoHentiSaatDicabut: Boolean = true,
    val alarmSuaraAktif: Boolean = true,
    val targetPersen: Int = 85,
    val batasLemahAktif: Boolean = true,
    val batasLemahPersen: Int = 20,
    val peringatanSuhuAktif: Boolean = true,
    val batasSuhu: Int = 42,
    val volumeAlarm: Int = 85,
    val bypassModeSenyap: Boolean = true,
    val fadeInAktif: Boolean = true,
    val menitSnooze: Int = 2,
    val getarAktif: Boolean = true,
    val polaGetar: PolaGetar = PolaGetar.BERULANG,
    val senterAktif: Boolean = false,
    val quietHoursAktif: Boolean = false,
    val quietMulaiMenit: Int = 22 * 60, // 22:00
    val quietSelesaiMenit: Int = 6 * 60, // 06:00
    val ttsAktif: Boolean = false,
    val teksTts: String = "Perhatian, baterai Anda sudah {persen} persen.",
    val kecepatanTts: Float = 1.0f,
    val nadaTts: Float = 1.0f,
    val warnaAksen: WarnaAksen = WarnaAksen.MINT,
    val transparansiKartu: Int = 88, // 40..100 (% opasitas kartu glass)
    val indikatorMelayangAktif: Boolean = false,
    val gayaIndikatorMelayang: GayaIndikatorMelayang = GayaIndikatorMelayang.KAPSUL,
    val modeRinganGo: Boolean = true,
    val slotSuara: Map<KondisiSuara, SlotAudio> = emptyMap()
)

data class SlotAudio(
    val uri: String? = null,
    val nama: String? = null
)

data class EntriRiwayat(
    val id: Long = 0,
    val waktuMs: Long,
    val persen: Int,
    val suhuCelsius: Float,
    val voltaseMv: Int,
    val arusMa: Int,
    val sedangMengisi: Boolean
)

data class SesiPengisian(
    val id: Long = 0,
    val mulaiMs: Long,
    val selesaiMs: Long,
    val persenAwal: Int,
    val persenAkhir: Int,
    val suhuPuncak: Float
) {
    val durasiMenit: Int
        get() = ((selesaiMs - mulaiMs).coerceAtLeast(0L) / 60_000L).toInt().coerceAtLeast(1)
}

data class ItemRekaman(
    val nama: String,
    val path: String,
    val ukuranByte: Long,
    val waktuMs: Long
)

data class StatusLayananUI(
    val infoBaterai: InfoBaterai = InfoBaterai(),
    val statusAlarm: StatusAlarm = StatusAlarm.SIAGA,
    val layananBerjalan: Boolean = false,
    val sisaMenitSnooze: Int = 0
)
