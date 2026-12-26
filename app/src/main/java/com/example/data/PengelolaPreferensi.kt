package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.PengaturanAlarm

/**
 * Pengelola SharedPreferences lokal yang ringan dan aman tipe untuk seluruh pengaturan alarm.
 */
class PengelolaPreferensi(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAMA_PREFS, Context.MODE_PRIVATE)

    /**
     * Membaca seluruh konfigurasi alarm tersimpan.
     */
    fun bacaPengaturan(): PengaturanAlarm {
        return PengaturanAlarm(
            autoAktifSaatDicas = prefs.getBoolean(KUNCI_AUTO_AKTIF, true),
            layananAktif = prefs.getBoolean(KUNCI_LAYANAN_AKTIF, true),
            alarmSuaraAktif = prefs.getBoolean(KUNCI_ALARM_SUARA, true),
            targetPersen = prefs.getInt(KUNCI_TARGET_PERSEN, DEFAULT_TARGET_PERSEN).coerceIn(50, 100),
            volumeAlarm = prefs.getInt(KUNCI_VOLUME, DEFAULT_VOLUME).coerceIn(0, 100),
            bypassModeSenyap = prefs.getBoolean(KUNCI_BYPASS_SENYAP, true),
            autoHentiSaatDicabut = prefs.getBoolean(KUNCI_AUTO_HENTI, true),
            menitSnooze = prefs.getInt(KUNCI_SNOOZE, DEFAULT_SNOOZE_MENIT).coerceIn(1, 15),
            getarAktif = prefs.getBoolean(KUNCI_GETAR, true),
            senterAktif = prefs.getBoolean(KUNCI_SENTER, false),
            peringatanSuhuAktif = prefs.getBoolean(KUNCI_PERINGATAN_SUHU, true),
            batasSuhu = prefs.getInt(KUNCI_BATAS_SUHU, DEFAULT_BATAS_SUHU).coerceIn(MIN_BATAS_SUHU, MAX_BATAS_SUHU),
            modeRinganGo = prefs.getBoolean(KUNCI_MODE_RINGAN, true),
            uriNadaDering = prefs.getString(KUNCI_URI_NADA, null),
            namaNadaDering = prefs.getString(KUNCI_NAMA_NADA, null)
        )
    }

    fun simpanAutoAktifSaatDicas(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_AUTO_AKTIF, aktif).apply()
    }

    fun simpanLayananAktif(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_LAYANAN_AKTIF, aktif).apply()
    }

    fun simpanAlarmSuaraAktif(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_ALARM_SUARA, aktif).apply()
    }

    fun simpanTargetPersen(persen: Int) {
        prefs.edit().putInt(KUNCI_TARGET_PERSEN, persen.coerceIn(50, 100)).apply()
    }

    fun simpanVolume(volume: Int) {
        prefs.edit().putInt(KUNCI_VOLUME, volume.coerceIn(0, 100)).apply()
    }

    fun simpanBypassSenyap(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_BYPASS_SENYAP, aktif).apply()
    }

    fun simpanAutoHentiSaatDicabut(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_AUTO_HENTI, aktif).apply()
    }

    fun simpanMenitSnooze(menit: Int) {
        prefs.edit().putInt(KUNCI_SNOOZE, menit.coerceIn(1, 15)).apply()
    }

    fun simpanGetarAktif(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_GETAR, aktif).apply()
    }

    fun simpanSenterAktif(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_SENTER, aktif).apply()
    }

    fun simpanPeringatanSuhuAktif(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_PERINGATAN_SUHU, aktif).apply()
    }

    fun simpanBatasSuhu(suhu: Int) {
        prefs.edit().putInt(KUNCI_BATAS_SUHU, suhu.coerceIn(MIN_BATAS_SUHU, MAX_BATAS_SUHU)).apply()
    }

    fun simpanModeRinganGo(aktif: Boolean) {
        prefs.edit().putBoolean(KUNCI_MODE_RINGAN, aktif).apply()
    }

    fun simpanNadaDering(uri: String?, nama: String?) {
        prefs.edit()
            .putString(KUNCI_URI_NADA, uri)
            .putString(KUNCI_NAMA_NADA, nama)
            .apply()
    }

    companion object {
        const val DEFAULT_TARGET_PERSEN = 85
        const val DEFAULT_VOLUME = 85
        const val DEFAULT_SNOOZE_MENIT = 2
        const val DEFAULT_BATAS_SUHU = 42
        const val MIN_BATAS_SUHU = 38
        const val MAX_BATAS_SUHU = 50

        private const val NAMA_PREFS = "preferensi_alarm_baterai"
        private const val KUNCI_AUTO_AKTIF = "auto_aktif_saat_dicas"
        private const val KUNCI_LAYANAN_AKTIF = "layanan_aktif"
        private const val KUNCI_ALARM_SUARA = "alarm_suara_aktif"
        private const val KUNCI_TARGET_PERSEN = "target_persen"
        private const val KUNCI_VOLUME = "volume_alarm"
        private const val KUNCI_BYPASS_SENYAP = "bypass_senyap"
        private const val KUNCI_AUTO_HENTI = "auto_henti_saat_dicabut"
        private const val KUNCI_SNOOZE = "menit_snooze"
        private const val KUNCI_GETAR = "getar_aktif"
        private const val KUNCI_SENTER = "senter_aktif"
        private const val KUNCI_PERINGATAN_SUHU = "peringatan_suhu"
        private const val KUNCI_BATAS_SUHU = "batas_suhu"
        private const val KUNCI_MODE_RINGAN = "mode_ringan_go"
        private const val KUNCI_URI_NADA = "uri_nada"
        private const val KUNCI_NAMA_NADA = "nama_nada"
    }
}
