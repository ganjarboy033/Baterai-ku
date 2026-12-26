package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.model.EntriRiwayat
import com.example.model.SesiPengisian
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Basis data SQLite bawaan Android super ringan (tanpa library Room/KSP).
 * Menyimpan maks. 100 entri riwayat perubahan baterai dan maks. 30 ringkasan sesi pengecasan.
 */
class DatabaseRiwayat(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAMA_DB, null, VERSI_DB) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABEL_LOG (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                waktu_ms INTEGER NOT NULL,
                persen INTEGER NOT NULL,
                suhu REAL NOT NULL,
                voltase_mv INTEGER NOT NULL,
                arus_ma INTEGER NOT NULL,
                mengisi INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABEL_SESI (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                mulai_ms INTEGER NOT NULL,
                selesai_ms INTEGER NOT NULL,
                persen_awal INTEGER NOT NULL,
                persen_akhir INTEGER NOT NULL,
                suhu_puncak REAL NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABEL_LOG")
        db.execSQL("DROP TABLE IF EXISTS $TABEL_SESI")
        onCreate(db)
    }

    fun tambahLog(entri: EntriRiwayat) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("waktu_ms", entri.waktuMs)
            put("persen", entri.persen)
            put("suhu", entri.suhuCelsius)
            put("voltase_mv", entri.voltaseMv)
            put("arus_ma", entri.arusMa)
            put("mengisi", if (entri.sedangMengisi) 1 else 0)
        }
        db.insert(TABEL_LOG, null, cv)
        // Pangkas otomatis agar tetap maksimal 100 entri
        db.execSQL(
            "DELETE FROM $TABEL_LOG WHERE id NOT IN (SELECT id FROM $TABEL_LOG ORDER BY waktu_ms DESC LIMIT $MAKS_LOG)"
        )
    }

    fun ambilLogTerbaru(batas: Int = MAKS_LOG): List<EntriRiwayat> {
        val hasil = mutableListOf<EntriRiwayat>()
        readableDatabase.rawQuery(
            "SELECT id, waktu_ms, persen, suhu, voltase_mv, arus_ma, mengisi FROM $TABEL_LOG ORDER BY waktu_ms DESC LIMIT ?",
            arrayOf(batas.toString())
        ).use { c ->
            while (c.moveToNext()) {
                hasil.add(
                    EntriRiwayat(
                        id = c.getLong(0),
                        waktuMs = c.getLong(1),
                        persen = c.getInt(2),
                        suhuCelsius = c.getFloat(3),
                        voltaseMv = c.getInt(4),
                        arusMa = c.getInt(5),
                        sedangMengisi = c.getInt(6) == 1
                    )
                )
            }
        }
        return hasil
    }

    fun tambahSesi(sesi: SesiPengisian) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("mulai_ms", sesi.mulaiMs)
            put("selesai_ms", sesi.selesaiMs)
            put("persen_awal", sesi.persenAwal)
            put("persen_akhir", sesi.persenAkhir)
            put("suhu_puncak", sesi.suhuPuncak)
        }
        db.insert(TABEL_SESI, null, cv)
        db.execSQL(
            "DELETE FROM $TABEL_SESI WHERE id NOT IN (SELECT id FROM $TABEL_SESI ORDER BY selesai_ms DESC LIMIT $MAKS_SESI)"
        )
    }

    fun ambilSesiTerbaru(batas: Int = MAKS_SESI): List<SesiPengisian> {
        val hasil = mutableListOf<SesiPengisian>()
        readableDatabase.rawQuery(
            "SELECT id, mulai_ms, selesai_ms, persen_awal, persen_akhir, suhu_puncak FROM $TABEL_SESI ORDER BY selesai_ms DESC LIMIT ?",
            arrayOf(batas.toString())
        ).use { c ->
            while (c.moveToNext()) {
                hasil.add(
                    SesiPengisian(
                        id = c.getLong(0),
                        mulaiMs = c.getLong(1),
                        selesaiMs = c.getLong(2),
                        persenAwal = c.getInt(3),
                        persenAkhir = c.getInt(4),
                        suhuPuncak = c.getFloat(5)
                    )
                )
            }
        }
        return hasil
    }

    fun hapusSemua() {
        writableDatabase.apply {
            delete(TABEL_LOG, null, null)
            delete(TABEL_SESI, null, null)
        }
    }

    fun eksporKeTeks(): String {
        val fmtTanggal = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("=== RINGKASAN SESI PENGISIAN ===")
        val daftarSesi = ambilSesiTerbaru()
        if (daftarSesi.isEmpty()) {
            sb.appendLine("Belum ada sesi selesai.")
        } else {
            for (s in daftarSesi) {
                sb.appendLine(
                    "${fmtTanggal.format(Date(s.selesaiMs))} | ${s.persenAwal}% -> ${s.persenAkhir}% | ${s.durasiMenit} mnt | Puncak ${String.format(Locale.US, "%.1f", s.suhuPuncak)}°C"
                )
            }
        }
        sb.appendLine()
        sb.appendLine("=== RIWAYAT PERUBAHAN BATERAI ===")
        val daftarLog = ambilLogTerbaru()
        if (daftarLog.isEmpty()) {
            sb.appendLine("Belum ada catatan perubahan.")
        } else {
            for (l in daftarLog) {
                val st = if (l.sedangMengisi) "Cas" else "Lepas"
                sb.appendLine(
                    "${fmtTanggal.format(Date(l.waktuMs))} — ${l.persen}% (${String.format(Locale.US, "%.1f", l.suhuCelsius)}°C) | ${l.voltaseMv} mV | ${l.arusMa} mA | $st"
                )
            }
        }
        return sb.toString()
    }

    fun eksporKeCsv(): String {
        val fmtTanggal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("waktu,persen,suhu_c,voltase_mv,arus_ma,sedang_mengisi")
        for (l in ambilLogTerbaru()) {
            sb.appendLine(
                "${fmtTanggal.format(Date(l.waktuMs))},${l.persen},${String.format(Locale.US, "%.1f", l.suhuCelsius)},${l.voltaseMv},${l.arusMa},${l.sedangMengisi}"
            )
        }
        return sb.toString()
    }

    companion object {
        private const val NAMA_DB = "riwayat_alarm_baterai.db"
        private const val VERSI_DB = 1
        private const val TABEL_LOG = "log_baterai"
        private const val TABEL_SESI = "sesi_pengisian"
        private const val MAKS_LOG = 100
        private const val MAKS_SESI = 30
    }
}
