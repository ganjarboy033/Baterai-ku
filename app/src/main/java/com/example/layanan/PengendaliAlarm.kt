package com.example.layanan

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import com.example.model.InfoBaterai
import com.example.model.KondisiSuara
import com.example.model.PengaturanAlarm
import com.example.model.PolaGetar
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * Pengendali perangkat keras untuk alarm multi-kondisi: audio looping/one-shot, mode fade-in,
 * bypass mode senyap, Text-to-Speech (TTS), pola getar kustom, kedipan senter, Mode Malam
 * (Quiet Hours), dan WakeLock sementara berbatas waktu.
 */
class PengendaliAlarm(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val handler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var playerSingkat: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeAwalStream: Int? = null
    private var streamDiubah: Int = AudioManager.STREAM_ALARM
    private var sedangAktif = false

    private var volumeFadeSaatIni = 1.0f
    private var idKameraFlash: String? = null
    private var statusFlashNyala = false
    private var sedangKedipFlash = false

    private var tts: TextToSpeech? = null
    private var ttsSiap = false
    private var antreanTts: Triple<String, Float, Float>? = null

    private val runnableFadeIn = object : Runnable {
        override fun run() {
            if (!sedangAktif) return
            val player = mediaPlayer ?: return
            volumeFadeSaatIni = (volumeFadeSaatIni + 0.09f).coerceAtMost(1.0f)
            runCatching { player.setVolume(volumeFadeSaatIni, volumeFadeSaatIni) }
            if (volumeFadeSaatIni < 1.0f) {
                handler.postDelayed(this, INTERVAL_FADE_MS)
            }
        }
    }

    private val runnableKedipFlash = object : Runnable {
        override fun run() {
            if (!sedangKedipFlash) return
            statusFlashNyala = !statusFlashNyala
            aturTorch(statusFlashNyala)
            handler.postDelayed(this, INTERVAL_KEDIP_MS)
        }
    }

    /**
     * Memeriksa apakah waktu lokal sekarang berada di dalam jadwal Mode Malam (Quiet Hours).
     */
    fun dalamModeMalam(pengaturan: PengaturanAlarm): Boolean {
        if (!pengaturan.quietHoursAktif) return false
        val cal = Calendar.getInstance()
        val sekarang = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val mulai = pengaturan.quietMulaiMenit
        val selesai = pengaturan.quietSelesaiMenit
        return if (mulai == selesai) {
            false
        } else if (mulai < selesai) {
            sekarang in mulai until selesai
        } else {
            // Rentang melewati tengah malam, misalnya 22:00 -> 06:00
            sekarang >= mulai || sekarang < selesai
        }
    }

    /**
     * Memulai alarm berulang terus-menerus sesuai kondisi dan pengaturan pengguna.
     * Saat Mode Malam aktif, suara dan TTS dilewati lalu otomatis beralih ke getar lembut.
     */
    fun mulai(pengaturan: PengaturanAlarm, kondisi: KondisiSuara, info: InfoBaterai) {
        hentikan()
        sedangAktif = true
        ambilWakeLock()

        val modeMalam = dalamModeMalam(pengaturan)

        if (!modeMalam) {
            if (pengaturan.alarmSuaraAktif) {
                mulaiAudio(pengaturan, kondisi, looping = true)
            }
            if (pengaturan.ttsAktif && pengaturan.teksTts.isNotBlank()) {
                val kalimat = susunTeksTts(pengaturan.teksTts, info)
                ucapkanTts(kalimat, pengaturan.kecepatanTts, pengaturan.nadaTts)
            }
            if (pengaturan.getarAktif) {
                mulaiGetar(pengaturan.polaGetar, ulangi = true)
            }
            if (pengaturan.senterAktif) {
                mulaiKedipFlash()
            }
        } else {
            // Mode Malam terkonfirmasi: beralih ke getar lembut & notifikasi saja
            mulaiGetarLembut()
        }
    }

    /**
     * Memutar bunyi singkat satu kali untuk notifikasi charger dicolok / dicabut.
     */
    fun putarNotifSingkat(pengaturan: PengaturanAlarm, kondisi: KondisiSuara) {
        if (sedangAktif || dalamModeMalam(pengaturan) || !pengaturan.alarmSuaraAktif) return
        val slot = pengaturan.slotSuara[kondisi]
        // Hanya putar jika pengguna menetapkan audio khusus atau gunakan nada notifikasi singkat bawaan
        val uri = ambilUriDariString(slot?.uri) ?: return
        hentikanPlayerSingkat()

        val player = MediaPlayer()
        val atribut = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        runCatching {
            player.setAudioAttributes(atribut)
            player.setDataSource(appContext, uri)
            player.isLooping = false
            player.setOnCompletionListener { hentikanPlayerSingkat() }
            player.prepare()
            player.start()
            playerSingkat = player
        }.onFailure {
            runCatching { player.release() }
        }
    }

    /**
     * Menghentikan seluruh output alarm dan mengembalikan volume semula bila sempat diubah.
     */
    fun hentikan() {
        sedangAktif = false
        handler.removeCallbacks(runnableFadeIn)
        hentikanAudio()
        hentikanGetar()
        hentikanKedipFlash()
        hentikanTts()
        lepasWakeLock()
    }

    fun lepasSemua() {
        hentikan()
        hentikanPlayerSingkat()
        runCatching { tts?.shutdown() }
        tts = null
        ttsSiap = false
    }

    fun sedangBerbunyi(): Boolean = sedangAktif

    /**
     * Menguji pola getaran pilihan pengguna secara langsung.
     */
    fun tesGetar(pola: PolaGetar) {
        mulaiGetar(pola, ulangi = false)
    }

    /**
     * Menguji Text-to-Speech secara langsung dari tab Alarm & Suara.
     */
    fun tesTts(teks: String, kecepatan: Float, nada: Float, info: InfoBaterai) {
        val kalimat = susunTeksTts(teks.ifBlank { "Perhatian, ini uji coba suara baterai." }, info)
        ucapkanTts(kalimat, kecepatan, nada)
    }

    private fun susunTeksTts(template: String, info: InfoBaterai): String {
        return template
            .replace("{persen}", info.persentase.toString())
            .replace("{suhu}", String.format(Locale.getDefault(), "%.1f", info.suhuCelsius))
    }

    private fun ucapkanTts(kalimat: String, kecepatan: Float, nada: Float) {
        if (tts == null) {
            antreanTts = Triple(kalimat, kecepatan, nada)
            tts = TextToSpeech(appContext) { status ->
                ttsSiap = status == TextToSpeech.SUCCESS
                if (ttsSiap) {
                    val hasilId = tts?.setLanguage(Locale("id", "ID"))
                    if (hasilId == TextToSpeech.LANG_MISSING_DATA || hasilId == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.language = Locale.getDefault()
                    }
                    antreanTts?.let { (t, r, p) ->
                        jalankanSpeak(t, r, p)
                    }
                }
                antreanTts = null
            }
            return
        }
        if (ttsSiap) {
            jalankanSpeak(kalimat, kecepatan, nada)
        } else {
            antreanTts = Triple(kalimat, kecepatan, nada)
        }
    }

    private fun jalankanSpeak(kalimat: String, kecepatan: Float, nada: Float) {
        runCatching {
            tts?.setSpeechRate(kecepatan.coerceIn(0.5f, 2.0f))
            tts?.setPitch(nada.coerceIn(0.5f, 2.0f))
            tts?.speak(kalimat, TextToSpeech.QUEUE_FLUSH, null, "alarm_baterai_tts")
        }
    }

    private fun hentikanTts() {
        antreanTts = null
        runCatching { tts?.stop() }
    }

    private fun mulaiAudio(pengaturan: PengaturanAlarm, kondisi: KondisiSuara, looping: Boolean) {
        val gunakanSaluranAlarm = pengaturan.bypassModeSenyap
        streamDiubah = if (gunakanSaluranAlarm) {
            AudioManager.STREAM_ALARM
        } else {
            AudioManager.STREAM_NOTIFICATION
        }

        try {
            val maxVol = audioManager.getStreamMaxVolume(streamDiubah)
            if (maxVol > 0) {
                volumeAwalStream = audioManager.getStreamVolume(streamDiubah)
                val targetVol = ((pengaturan.volumeAlarm / 100f) * maxVol).toInt().coerceIn(0, maxVol)
                audioManager.setStreamVolume(streamDiubah, targetVol, 0)
            }
        } catch (_: SecurityException) {
            // Sebagian perangkat DND ketat membatasi perubahan volume stream notifikasi
        }

        val daftarKandidat = mutableListOf<Uri>()
        ambilUriDariString(pengaturan.slotSuara[kondisi]?.uri)?.let { daftarKandidat.add(it) }
        ambilUriDariString(pengaturan.slotSuara[KondisiSuara.PENUH]?.uri)?.let { daftarKandidat.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let { daftarKandidat.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let { daftarKandidat.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let { daftarKandidat.add(it) }

        val atributAudio = AudioAttributes.Builder()
            .setUsage(
                if (gunakanSaluranAlarm) AudioAttributes.USAGE_ALARM
                else AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in daftarKandidat) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(atributAudio)
                player.setDataSource(appContext, uri)
                player.isLooping = looping
                player.prepare()

                if (pengaturan.fadeInAktif && looping) {
                    volumeFadeSaatIni = 0.1f
                    player.setVolume(volumeFadeSaatIni, volumeFadeSaatIni)
                    handler.removeCallbacks(runnableFadeIn)
                    handler.postDelayed(runnableFadeIn, INTERVAL_FADE_MS)
                } else {
                    player.setVolume(1.0f, 1.0f)
                }

                player.start()
                mediaPlayer = player
                return
            } catch (_: Exception) {
                runCatching { player.release() }
            }
        }
    }

    private fun ambilUriDariString(raw: String?): Uri? {
        if (raw.isNullOrBlank()) return null
        return if (raw.startsWith("/")) {
            val file = File(raw)
            if (file.exists()) Uri.fromFile(file) else null
        } else {
            runCatching { Uri.parse(raw) }.getOrNull()
        }
    }

    private fun hentikanAudio() {
        mediaPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        mediaPlayer = null

        volumeAwalStream?.let { volumeLama ->
            runCatching { audioManager.setStreamVolume(streamDiubah, volumeLama, 0) }
        }
        volumeAwalStream = null
    }

    private fun hentikanPlayerSingkat() {
        playerSingkat?.let { p ->
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        playerSingkat = null
    }

    @Suppress("DEPRECATION")
    private fun ambilVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun mulaiGetar(polaGetar: PolaGetar, ulangi: Boolean) {
        val vibrator = ambilVibrator() ?: return
        if (!vibrator.hasVibrator()) return

        val pola = when (polaGetar) {
            PolaGetar.PENDEK -> longArrayOf(0, 200, 180, 200)
            PolaGetar.PANJANG -> longArrayOf(0, 900, 350, 900)
            PolaGetar.DETAK_JANTUNG -> longArrayOf(0, 140, 110, 140, 520)
            PolaGetar.BERULANG -> longArrayOf(0, 500, 300, 500, 600)
        }
        val indeksUlang = if (ulangi) 0 else -1

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pola, indeksUlang))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pola, indeksUlang)
            }
        }
    }

    private fun mulaiGetarLembut() {
        val vibrator = ambilVibrator() ?: return
        if (!vibrator.hasVibrator()) return

        val pola = longArrayOf(0, 220, 600, 220, 1400)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = intArrayOf(0, 90, 0, 90, 0)
                vibrator.vibrate(VibrationEffect.createWaveform(pola, amp, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pola, 0)
            }
        }
    }

    private fun hentikanGetar() {
        runCatching { ambilVibrator()?.cancel() }
    }

    private fun cariIdKameraFlash(): String? {
        if (idKameraFlash != null) return idKameraFlash
        return runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                val karakteristik = cameraManager.getCameraCharacteristics(id)
                val punyaFlash = karakteristik.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val menghadapBelakang =
                    karakteristik.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                punyaFlash && menghadapBelakang
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull().also { idKameraFlash = it }
    }

    private fun mulaiKedipFlash() {
        if (cariIdKameraFlash() == null) return
        sedangKedipFlash = true
        statusFlashNyala = false
        handler.removeCallbacks(runnableKedipFlash)
        handler.post(runnableKedipFlash)
    }

    private fun hentikanKedipFlash() {
        sedangKedipFlash = false
        handler.removeCallbacks(runnableKedipFlash)
        if (statusFlashNyala) {
            statusFlashNyala = false
            aturTorch(false)
        }
    }

    private fun aturTorch(nyala: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val id = idKameraFlash ?: return
        runCatching { cameraManager.setTorchMode(id, nyala) }
    }

    private fun ambilWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AlarmBaterai::AlarmWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(15 * 60 * 1000L)
        }
    }

    private fun lepasWakeLock() {
        wakeLock?.let {
            if (it.isHeld) runCatching { it.release() }
        }
        wakeLock = null
    }

    companion object {
        private const val INTERVAL_KEDIP_MS = 450L
        private const val INTERVAL_FADE_MS = 1000L
    }
}
