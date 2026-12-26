package com.example.layanan

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import com.example.model.ItemRekaman
import java.io.File

/**
 * Pengelola rekaman suara pribadi menggunakan MediaRecorder bawaan Android.
 * File disimpan dalam format .m4a (AAC bitrate hemat) di direktori internal aplikasi.
 */
class PengelolaRekaman(context: Context) {

    private val appContext = context.applicationContext
    private val folderRekaman: File = File(appContext.filesDir, "rekaman").apply {
        if (!exists()) mkdirs()
    }

    private var recorder: MediaRecorder? = null
    private var fileSementara: File? = null
    private var playerPratinjau: MediaPlayer? = null
    private var sedangMerekam = false

    fun sedangMerekam(): Boolean = sedangMerekam

    /**
     * Memulai perekaman suara ke file .m4a sementara.
     */
    fun mulaiRekam(): Boolean {
        if (sedangMerekam) return false
        hentikanPratinjau()

        val target = File(folderRekaman, "rekaman_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        return try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioSamplingRate(22_050)
            mr.setOutputFile(target.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            fileSementara = target
            sedangMerekam = true
            true
        } catch (_: Exception) {
            runCatching { mr.release() }
            runCatching { target.delete() }
            recorder = null
            fileSementara = null
            sedangMerekam = false
            false
        }
    }

    /**
     * Menghentikan perekaman dan mengembalikan file sementara hasil rekaman.
     */
    fun hentikanRekam(): File? {
        if (!sedangMerekam) return null
        sedangMerekam = false
        val target = fileSementara
        fileSementara = null

        recorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        recorder = null

        return if (target != null && target.exists() && target.length() > 0L) target else null
    }

    fun batalkanRekam() {
        val file = hentikanRekam()
        runCatching { file?.delete() }
    }

    /**
     * Mengganti nama file rekaman sementara dengan nama rapi dari pengguna.
     */
    fun simpanDenganNama(fileAsli: File, namaBaru: String): File {
        val namaBersih = namaBaru
            .trim()
            .replace(Regex("[^a-zA-Z0-9_\\- ]"), "")
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "rekaman_${System.currentTimeMillis() % 10000}" }

        var tujuan = File(folderRekaman, "$namaBersih.m4a")
        var indeks = 1
        while (tujuan.exists() && tujuan.absolutePath != fileAsli.absolutePath) {
            tujuan = File(folderRekaman, "${namaBersih}_$indeks.m4a")
            indeks++
        }
        if (fileAsli.absolutePath != tujuan.absolutePath) {
            fileAsli.renameTo(tujuan)
        }
        return tujuan
    }

    fun daftarRekaman(): List<ItemRekaman> {
        return folderRekaman.listFiles { f -> f.isFile && (f.name.endsWith(".m4a") || f.name.endsWith(".ogg")) }
            ?.sortedByDescending { it.lastModified() }
            ?.map {
                ItemRekaman(
                    nama = it.nameWithoutExtension.replace('_', ' '),
                    path = it.absolutePath,
                    ukuranByte = it.length(),
                    waktuMs = it.lastModified()
                )
            }
            ?: emptyList()
    }

    fun hapusRekaman(path: String): Boolean {
        hentikanPratinjau()
        return runCatching { File(path).delete() }.getOrDefault(false)
    }

    fun putarPratinjau(path: String, saatSelesai: () -> Unit = {}) {
        hentikanPratinjau()
        val player = MediaPlayer()
        runCatching {
            player.setDataSource(path)
            player.setOnCompletionListener {
                hentikanPratinjau()
                saatSelesai()
            }
            player.prepare()
            player.start()
            playerPratinjau = player
        }.onFailure {
            runCatching { player.release() }
        }
    }

    fun hentikanPratinjau() {
        playerPratinjau?.let { p ->
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        playerPratinjau = null
    }

    fun lepas() {
        if (sedangMerekam) batalkanRekam()
        hentikanPratinjau()
    }
}
