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
import com.example.model.PengaturanAlarm

/**
 * Pengendali perangkat keras untuk alarm: audio looping, volume alarm, getaran,
 * kedipan lampu senter (flashlight), dan WakeLock sementara saat alarm berbunyi.
 */
class PengendaliAlarm(private val context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val handler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeAwalStream: Int? = null
    private var streamDiubah: Int = AudioManager.STREAM_ALARM
    private var sedangAktif = false

    private var idKameraFlash: String? = null
    private var statusFlashNyala = false
    private var sedangKedipFlash = false

    private val runnableKedipFlash = object : Runnable {
        override fun run() {
            if (!sedangKedipFlash) return
            statusFlashNyala = !statusFlashNyala
            aturTorch(statusFlashNyala)
            handler.postDelayed(this, INTERVAL_KEDIP_MS)
        }
    }

    /**
     * Memulai alarm berulang terus-menerus sesuai pengaturan pengguna.
     */
    fun mulai(pengaturan: PengaturanAlarm) {
        hentikan()
        sedangAktif = true

        ambilWakeLock()
        if (pengaturan.alarmSuaraAktif) {
            mulaiAudioLoop(pengaturan)
        }

        if (pengaturan.getarAktif) {
            mulaiGetar()
        }

        if (pengaturan.senterAktif) {
            mulaiKedipFlash()
        }
    }

    /**
     * Menghentikan seluruh output alarm dan mengembalikan volume semula jika sempat diubah.
     */
    fun hentikan() {
        sedangAktif = false
        hentikanAudio()
        hentikanGetar()
        hentikanKedipFlash()
        lepasWakeLock()
    }

    fun sedangBerbunyi(): Boolean = sedangAktif

    private fun mulaiAudioLoop(pengaturan: PengaturanAlarm) {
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
            // Pada beberapa perangkat mode DND ketat dapat membatasi pengubahan volume stream notifikasi
        }

        val daftarKandidatUri = mutableListOf<Uri>()
        if (!pengaturan.uriNadaDering.isNullOrBlank()) {
            runCatching { Uri.parse(pengaturan.uriNadaDering) }.getOrNull()?.let { daftarKandidatUri.add(it) }
        }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let { daftarKandidatUri.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let { daftarKandidatUri.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let { daftarKandidatUri.add(it) }

        val atributAudio = AudioAttributes.Builder()
            .setUsage(
                if (gunakanSaluranAlarm) AudioAttributes.USAGE_ALARM
                else AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in daftarKandidatUri) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(atributAudio)
                player.setDataSource(appContext, uri)
                player.isLooping = true // Berbunyi terus hingga dihentikan atau dicabut
                player.prepare()
                player.start()
                mediaPlayer = player
                return
            } catch (_: Exception) {
                runCatching { player.release() }
            }
        }
    }

    private fun hentikanAudio() {
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.release() }
        }
        mediaPlayer = null

        volumeAwalStream?.let { volumeLama ->
            runCatching {
                audioManager.setStreamVolume(streamDiubah, volumeLama, 0)
            }
        }
        volumeAwalStream = null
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

    private fun mulaiGetar() {
        val vibrator = ambilVibrator() ?: return
        if (!vibrator.hasVibrator()) return

        val pola = longArrayOf(0, 500, 300, 500, 600)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pola, 0))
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
        runCatching {
            cameraManager.setTorchMode(id, nyala)
        }
    }

    private fun ambilWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AlarmBaterai::AlarmWakeLock"
        ).apply {
            setReferenceCounted(false)
            // Batas aman 15 menit agar tidak menguras baterai jika perangkat lupa disentuh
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
    }
}
