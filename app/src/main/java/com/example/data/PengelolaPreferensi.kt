package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.GayaIndikatorMelayang
import com.example.model.KondisiSuara
import com.example.model.PengaturanAlarm
import com.example.model.PolaGetar
import com.example.model.SlotAudio
import com.example.model.WarnaAksen

/**
 * Pengelola SharedPreferences lokal yang ringan dan aman tipe untuk seluruh pengaturan alarm,
 * rekaman suara multi-kondisi, TTS, mode malam, serta kustomisasi Glass UI.
 */
class PengelolaPreferensi(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAMA_PREFS, Context.MODE_PRIVATE)

    fun bacaPengaturan(): PengaturanAlarm {
        val slotMap = mutableMapOf<KondisiSuara, SlotAudio>()
        for (kondisi in KondisiSuara.entries) {
            val uri = prefs.getString(kunciUri(kondisi), null)
            val nama = prefs.getString(kunciNama(kondisi), null)
            if (!uri.isNullOrBlank() || !nama.isNullOrBlank()) {
                slotMap[kondisi] = SlotAudio(uri = uri, nama = nama)
            }
        }

        // Migrasi halus dari format nada tunggal versi sebelumnya bila slot PENUH belum diisi
        if (!slotMap.containsKey(KondisiSuara.PENUH)) {
            val uriLama = prefs.getString(KUNCI_URI_NADA_LAMA, null)
            val namaLama = prefs.getString(KUNCI_NAMA_NADA_LAMA, null)
            if (!uriLama.isNullOrBlank() || !namaLama.isNullOrBlank()) {
                slotMap[KondisiSuara.PENUH] = SlotAudio(uri = uriLama, nama = namaLama)
            }
        }

        return PengaturanAlarm(
            autoAktifSaatDicas = prefs.getBoolean(KUNCI_AUTO_AKTIF, true),
            layananAktif = prefs.getBoolean(KUNCI_LAYANAN_AKTIF, true),
            autoHentiSaatDicabut = prefs.getBoolean(KUNCI_AUTO_HENTI, true),
            alarmSuaraAktif = prefs.getBoolean(KUNCI_ALARM_SUARA, true),
            targetPersen = prefs.getInt(KUNCI_TARGET_PERSEN, DEFAULT_TARGET_PERSEN).coerceIn(50, 100),
            batasLemahAktif = prefs.getBoolean(KUNCI_LEMAH_AKTIF, true),
            batasLemahPersen = prefs.getInt(KUNCI_LEMAH_PERSEN, DEFAULT_LEMAH_PERSEN).coerceIn(5, 40),
            peringatanSuhuAktif = prefs.getBoolean(KUNCI_PERINGATAN_SUHU, true),
            batasSuhu = prefs.getInt(KUNCI_BATAS_SUHU, DEFAULT_BATAS_SUHU).coerceIn(MIN_BATAS_SUHU, MAX_BATAS_SUHU),
            volumeAlarm = prefs.getInt(KUNCI_VOLUME, DEFAULT_VOLUME).coerceIn(0, 100),
            bypassModeSenyap = prefs.getBoolean(KUNCI_BYPASS_SENYAP, true),
            fadeInAktif = prefs.getBoolean(KUNCI_FADE_IN, true),
            menitSnooze = prefs.getInt(KUNCI_SNOOZE, DEFAULT_SNOOZE_MENIT).coerceIn(1, 15),
            getarAktif = prefs.getBoolean(KUNCI_GETAR, true),
            polaGetar = PolaGetar.dariKunci(prefs.getString(KUNCI_POLA_GETAR, PolaGetar.BERULANG.kunci)),
            senterAktif = prefs.getBoolean(KUNCI_SENTER, false),
            quietHoursAktif = prefs.getBoolean(KUNCI_QUIET_AKTIF, false),
            quietMulaiMenit = prefs.getInt(KUNCI_QUIET_MULAI, 22 * 60).coerceIn(0, 1439),
            quietSelesaiMenit = prefs.getInt(KUNCI_QUIET_SELESAI, 6 * 60).coerceIn(0, 1439),
            ttsAktif = prefs.getBoolean(KUNCI_TTS_AKTIF, false),
            teksTts = prefs.getString(KUNCI_TTS_TEKS, DEFAULT_TEKS_TTS) ?: DEFAULT_TEKS_TTS,
            kecepatanTts = prefs.getFloat(KUNCI_TTS_RATE, 1.0f).coerceIn(0.5f, 2.0f),
            nadaTts = prefs.getFloat(KUNCI_TTS_PITCH, 1.0f).coerceIn(0.5f, 2.0f),
            warnaAksen = WarnaAksen.dariKunci(prefs.getString(KUNCI_WARNA_AKSEN, WarnaAksen.MINT.kunci)),
            transparansiKartu = prefs.getInt(KUNCI_TRANSPARANSI, 88).coerceIn(40, 100),
            indikatorMelayangAktif = prefs.getBoolean(KUNCI_OVERLAY_AKTIF, false),
            gayaIndikatorMelayang = GayaIndikatorMelayang.dariKunci(
                prefs.getString(KUNCI_OVERLAY_GAYA, GayaIndikatorMelayang.KAPSUL.kunci)
            ),
            modeRinganGo = prefs.getBoolean(KUNCI_MODE_RINGAN, true),
            slotSuara = slotMap
        )
    }

    fun simpanBoolean(kunci: String, nilai: Boolean) {
        prefs.edit().putBoolean(kunci, nilai).apply()
    }

    fun simpanInt(kunci: String, nilai: Int) {
        prefs.edit().putInt(kunci, nilai).apply()
    }

    fun simpanFloat(kunci: String, nilai: Float) {
        prefs.edit().putFloat(kunci, nilai).apply()
    }

    fun simpanString(kunci: String, nilai: String?) {
        prefs.edit().putString(kunci, nilai).apply()
    }

    fun simpanSlotAudio(kondisi: KondisiSuara, uri: String?, nama: String?) {
        prefs.edit()
            .putString(kunciUri(kondisi), uri)
            .putString(kunciNama(kondisi), nama)
            .apply()
    }

    fun simpanSesiBerjalan(mulaiMs: Long, persenAwal: Int, suhuPuncak: Float) {
        prefs.edit()
            .putLong(KUNCI_SESI_MULAI, mulaiMs)
            .putInt(KUNCI_SESI_AWAL, persenAwal)
            .putFloat(KUNCI_SESI_SUHU_PUNCAK, suhuPuncak)
            .apply()
    }

    fun hapusSesiBerjalan() {
        prefs.edit()
            .remove(KUNCI_SESI_MULAI)
            .remove(KUNCI_SESI_AWAL)
            .remove(KUNCI_SESI_SUHU_PUNCAK)
            .apply()
    }

    fun bacaSesiBerjalan(): Triple<Long, Int, Float>? {
        val mulai = prefs.getLong(KUNCI_SESI_MULAI, 0L)
        if (mulai <= 0L) return null
        val awal = prefs.getInt(KUNCI_SESI_AWAL, 0)
        val suhu = prefs.getFloat(KUNCI_SESI_SUHU_PUNCAK, 0f)
        return Triple(mulai, awal, suhu)
    }

    private fun kunciUri(kondisi: KondisiSuara) = "slot_uri_${kondisi.name.lowercase()}"
    private fun kunciNama(kondisi: KondisiSuara) = "slot_nama_${kondisi.name.lowercase()}"

    companion object {
        const val DEFAULT_TARGET_PERSEN = 85
        const val DEFAULT_LEMAH_PERSEN = 20
        const val DEFAULT_VOLUME = 85
        const val DEFAULT_SNOOZE_MENIT = 2
        const val DEFAULT_BATAS_SUHU = 42
        const val MIN_BATAS_SUHU = 38
        const val MAX_BATAS_SUHU = 50
        const val DEFAULT_TEKS_TTS = "Perhatian, baterai Anda sudah {persen} persen."

        private const val NAMA_PREFS = "preferensi_alarm_baterai"

        const val KUNCI_AUTO_AKTIF = "auto_aktif_saat_dicas"
        const val KUNCI_LAYANAN_AKTIF = "layanan_aktif"
        const val KUNCI_AUTO_HENTI = "auto_henti_saat_dicabut"
        const val KUNCI_ALARM_SUARA = "alarm_suara_aktif"
        const val KUNCI_TARGET_PERSEN = "target_persen"
        const val KUNCI_LEMAH_AKTIF = "lemah_aktif"
        const val KUNCI_LEMAH_PERSEN = "lemah_persen"
        const val KUNCI_PERINGATAN_SUHU = "peringatan_suhu"
        const val KUNCI_BATAS_SUHU = "batas_suhu"
        const val KUNCI_VOLUME = "volume_alarm"
        const val KUNCI_BYPASS_SENYAP = "bypass_senyap"
        const val KUNCI_FADE_IN = "fade_in_aktif"
        const val KUNCI_SNOOZE = "menit_snooze"
        const val KUNCI_GETAR = "getar_aktif"
        const val KUNCI_POLA_GETAR = "pola_getar"
        const val KUNCI_SENTER = "senter_aktif"
        const val KUNCI_QUIET_AKTIF = "quiet_aktif"
        const val KUNCI_QUIET_MULAI = "quiet_mulai"
        const val KUNCI_QUIET_SELESAI = "quiet_selesai"
        const val KUNCI_TTS_AKTIF = "tts_aktif"
        const val KUNCI_TTS_TEKS = "tts_teks"
        const val KUNCI_TTS_RATE = "tts_rate"
        const val KUNCI_TTS_PITCH = "tts_pitch"
        const val KUNCI_WARNA_AKSEN = "warna_aksen"
        const val KUNCI_TRANSPARANSI = "transparansi_kartu"
        const val KUNCI_OVERLAY_AKTIF = "overlay_aktif"
        const val KUNCI_OVERLAY_GAYA = "overlay_gaya"
        const val KUNCI_MODE_RINGAN = "mode_ringan_go"

        private const val KUNCI_URI_NADA_LAMA = "uri_nada"
        private const val KUNCI_NAMA_NADA_LAMA = "nama_nada"
        private const val KUNCI_SESI_MULAI = "sesi_mulai_ms"
        private const val KUNCI_SESI_AWAL = "sesi_persen_awal"
        private const val KUNCI_SESI_SUHU_PUNCAK = "sesi_suhu_puncak"
    }
}
