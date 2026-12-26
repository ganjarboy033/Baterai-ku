package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.data.PengelolaPreferensi
import com.example.databinding.ActivityMainBinding
import com.example.layanan.BatteryService
import com.example.layanan.PemantauStatusBaterai
import com.example.model.InfoBaterai
import com.example.model.JenisStatusPengisian
import com.example.model.KesehatanBaterai
import com.example.model.PengaturanAlarm
import com.example.model.StatusAlarm
import com.example.model.StatusLayananUI
import com.example.model.SumberDaya
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Layar utama aplikasi Alarm Baterai Penuh berbasis Kotlin + XML Material 3 (tanpa Jetpack Compose).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferensi: PengelolaPreferensi
    private var pengaturan = PengaturanAlarm()
    private var sedangMengisiForm = false
    private var receiverLokalTerdaftar = false
    private var infoBateraiLokal = InfoBaterai()

    // Launcher izin notifikasi (Android 13+)
    private val launcherIzinNotifikasi = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { diizinkan ->
        perbaruiBannerIzinNotifikasi()
        if (diizinkan && pengaturan.layananAktif) {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
        }
    }

    // Launcher pemilihan nada alarm bawaan sistem
    private val launcherPilihNadaSistem = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasil ->
        if (hasil.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        @Suppress("DEPRECATION")
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasil.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            hasil.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }

        if (uri != null) {
            val judul = runCatching {
                RingtoneManager.getRingtone(this, uri)?.getTitle(this)
            }.getOrNull() ?: getString(R.string.nada_bawaan_sistem)
            simpanNadaDeringBaru(uri.toString(), judul)
        } else {
            simpanNadaDeringBaru(null, getString(R.string.nada_bawaan_sistem))
        }
    }

    // Launcher pemilihan file audio lokal (MP3/OGG) via Storage Access Framework tanpa izin penyimpanan luas
    private val launcherPilihAudioLokal = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val bendera = Intent.FLAG_GRANT_READ_URI_PERMISSION
            contentResolver.takePersistableUriPermission(uri, bendera)
        } catch (_: SecurityException) {
            // Sebagian penyedia dokumen tidak mendukung persistable URI, tetap lanjutkan
        }

        val namaFile = bacaNamaFile(uri) ?: uri.lastPathSegment ?: getString(R.string.opsi_nada_lokal)
        simpanNadaDeringBaru(uri.toString(), namaFile)
    }

    // Pendengar state langsung dari BatteryService
    private val pendengarStatus: (StatusLayananUI) -> Unit = { statusUI ->
        runOnUiThread {
            tampilkanStatusLayanan(statusUI)
        }
    }

    // Receiver lokal saat layar aktif agar info baterai tetap real-time walau layanan latar dijeda
    private val penerimaBateraiLokal = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                infoBateraiLokal = InfoBaterai.dariIntent(intent)
                tampilkanInfoBaterai(infoBateraiLokal)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferensi = PengelolaPreferensi(this)
        pengaturan = preferensi.bacaPengaturan()

        terapkanInsetsLayar()
        isiNilaiAwalUI()
        pasangPendengarInteraksi()
        perbaruiBannerIzinNotifikasi()
        perbaruiStatusOptimasiBaterai()

        if (pengaturan.layananAktif) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                launcherIzinNotifikasi.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        daftarReceiverBateraiLokal()
        PemantauStatusBaterai.daftar(pendengarStatus)
    }

    override fun onResume() {
        super.onResume()
        perbaruiBannerIzinNotifikasi()
        perbaruiStatusOptimasiBaterai()
    }

    override fun onStop() {
        PemantauStatusBaterai.lepas(pendengarStatus)
        lepasReceiverBateraiLokal()
        super.onStop()
    }

    private fun terapkanInsetsLayar() {
        val padAwalKiri = binding.kontainerAkar.paddingLeft
        val padAwalAtas = binding.kontainerAkar.paddingTop
        val padAwalKanan = binding.kontainerAkar.paddingRight
        val padAwalBawah = binding.kontainerAkar.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.kontainerAkar) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = padAwalKiri + bars.left,
                top = padAwalAtas + bars.top,
                right = padAwalKanan + bars.right,
                bottom = padAwalBawah + bars.bottom
            )
            insets
        }
    }

    private fun isiNilaiAwalUI() {
        sedangMengisiForm = true

        binding.switchAutoAktifCas.isChecked = pengaturan.autoAktifSaatDicas
        binding.switchLayananAktif.isChecked = pengaturan.layananAktif
        binding.switchAutoHentiCabut.isChecked = pengaturan.autoHentiSaatDicabut
        binding.switchAlarmSuara.isChecked = pengaturan.alarmSuaraAktif
        binding.seekBatasPersen.progress = (pengaturan.targetPersen - MIN_BATAS_PERSEN).coerceIn(0, 50)
        binding.seekVolume.progress = pengaturan.volumeAlarm.coerceIn(0, 100)
        binding.switchBypassSenyap.isChecked = pengaturan.bypassModeSenyap
        binding.seekSnooze.progress = (pengaturan.menitSnooze - MIN_MENIT_SNOOZE).coerceIn(0, 14)
        binding.switchGetar.isChecked = pengaturan.getarAktif
        binding.switchSenter.isChecked = pengaturan.senterAktif
        binding.switchPeringatanSuhu.isChecked = pengaturan.peringatanSuhuAktif
        binding.seekBatasSuhu.progress = (pengaturan.batasSuhu - MIN_BATAS_SUHU).coerceIn(0, 12)
        binding.switchModeRingan.isChecked = pengaturan.modeRinganGo

        perbaruiLabelPengaturan()
        binding.kontainerSeekSuhu.visibility =
            if (pengaturan.peringatanSuhuAktif) View.VISIBLE else View.GONE

        val namaNada = pengaturan.namaNadaDering?.takeIf { it.isNotBlank() }
            ?: getString(R.string.nada_bawaan_sistem)
        binding.teksNamaNada.text = namaNada

        sedangMengisiForm = false
    }

    private fun perbaruiLabelPengaturan() {
        binding.teksNilaiBatasPersen.text = getString(R.string.format_persen, pengaturan.targetPersen)
        binding.teksTargetHero.text = getString(R.string.format_target_ringkas, pengaturan.targetPersen)
        binding.teksNilaiVolume.text = getString(R.string.format_persen, pengaturan.volumeAlarm)
        binding.teksNilaiSnooze.text = getString(R.string.format_menit, pengaturan.menitSnooze)
        binding.teksNilaiBatasSuhu.text = getString(R.string.format_suhu_batas, pengaturan.batasSuhu)

        binding.teksDescSakelarUtama.text = if (pengaturan.layananAktif) {
            getString(R.string.desc_sakelar_utama, pengaturan.targetPersen)
        } else {
            getString(R.string.desc_sakelar_nonaktif)
        }

        binding.badgeStatusLayanan.text = if (pengaturan.layananAktif) {
            getString(R.string.badge_layanan_aktif)
        } else {
            getString(R.string.badge_layanan_siaga)
        }

        val warnaBgBadge = if (pengaturan.layananAktif) {
            R.color.md_theme_primaryContainer
        } else {
            R.color.md_theme_surfaceSubtle
        }
        val warnaTeksBadge = if (pengaturan.layananAktif) {
            R.color.md_theme_onPrimaryContainer
        } else {
            R.color.md_theme_onSurfaceVariant
        }
        binding.badgeStatusLayanan.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, warnaBgBadge))
        binding.badgeStatusLayanan.setTextColor(ContextCompat.getColor(this, warnaTeksBadge))
    }

    private fun pasangPendengarInteraksi() {
        // Sakelar utama pemantauan (Foreground Service)
        binding.switchLayananAktif.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(layananAktif = aktif)
            preferensi.simpanLayananAktif(aktif)
            perbaruiLabelPengaturan()
            if (aktif) {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
            } else {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_HENTIKAN_LAYANAN)
            }
        }

        // Switch Auto-Aktif Saat Dicas
        binding.switchAutoAktifCas.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(autoAktifSaatDicas = aktif)
            preferensi.simpanAutoAktifSaatDicas(aktif)
            beritahuLayananPerubahan()
        }

        // Switch Auto-Henti Saat Cas Dicabut
        binding.switchAutoHentiCabut.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(autoHentiSaatDicabut = aktif)
            preferensi.simpanAutoHentiSaatDicabut(aktif)
            beritahuLayananPerubahan()
        }

        // Switch Alarm Suara / Nada Dering
        binding.switchAlarmSuara.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(alarmSuaraAktif = aktif)
            preferensi.simpanAlarmSuaraAktif(aktif)
            beritahuLayananPerubahan()
        }

        // SeekBar batas persentase alarm (50% - 100%, default 85%)
        binding.seekBatasPersen.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val nilai = MIN_BATAS_PERSEN + progress
                pengaturan = pengaturan.copy(targetPersen = nilai)
                perbaruiLabelPengaturan()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                preferensi.simpanTargetPersen(pengaturan.targetPersen)
                beritahuLayananPerubahan()
            }
        })

        // SeekBar volume alarm (0% - 100%, default 85%)
        binding.seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                pengaturan = pengaturan.copy(volumeAlarm = progress)
                perbaruiLabelPengaturan()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                preferensi.simpanVolume(pengaturan.volumeAlarm)
                beritahuLayananPerubahan()
            }
        })

        // Switch bypass mode senyap / getar
        binding.switchBypassSenyap.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(bypassModeSenyap = aktif)
            preferensi.simpanBypassSenyap(aktif)
            beritahuLayananPerubahan()
        }

        // SeekBar interval pengulangan / snooze (1 - 15 menit, default 2 menit)
        binding.seekSnooze.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val menit = MIN_MENIT_SNOOZE + progress
                pengaturan = pengaturan.copy(menitSnooze = menit)
                perbaruiLabelPengaturan()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                preferensi.simpanMenitSnooze(pengaturan.menitSnooze)
                beritahuLayananPerubahan()
            }
        })

        // Switch getar
        binding.switchGetar.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(getarAktif = aktif)
            preferensi.simpanGetarAktif(aktif)
            beritahuLayananPerubahan()
        }

        // Switch senter / flashlight (default OFF)
        binding.switchSenter.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(senterAktif = aktif)
            preferensi.simpanSenterAktif(aktif)
            beritahuLayananPerubahan()
        }

        // Switch peringatan suhu baterai
        binding.switchPeringatanSuhu.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(peringatanSuhuAktif = aktif)
            preferensi.simpanPeringatanSuhuAktif(aktif)
            binding.kontainerSeekSuhu.visibility = if (aktif) View.VISIBLE else View.GONE
            beritahuLayananPerubahan()
        }

        // SeekBar batas suhu panas (38°C - 50°C, default 42°C)
        binding.seekBatasSuhu.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val suhu = MIN_BATAS_SUHU + progress
                pengaturan = pengaturan.copy(batasSuhu = suhu)
                perbaruiLabelPengaturan()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                preferensi.simpanBatasSuhu(pengaturan.batasSuhu)
                beritahuLayananPerubahan()
            }
        })

        // Switch Mode Ringan / Hemat RAM (Android Go Mode)
        binding.switchModeRingan.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(modeRinganGo = aktif)
            preferensi.simpanModeRinganGo(aktif)
        }

        // Tombol izin notifikasi
        binding.tombolIzinNotifikasi.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcherIzinNotifikasi.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // Tombol pilih nada dering
        binding.tombolPilihNada.setOnClickListener {
            tampilkanDialogPilihanNada()
        }

        // Tombol optimasi baterai
        binding.tombolOptimasiBaterai.setOnClickListener {
            mintaPengecualianOptimasiBaterai()
        }

        // Tombol Tes Alarm / Hentikan Tes
        binding.tombolTesAlarm.setOnClickListener {
            val statusSekarang = PemantauStatusBaterai.statusSaatIni.statusAlarm
            if (statusSekarang == StatusAlarm.BERDERING_TES) {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_STOP_ALARM)
            } else {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_TES_ALARM)
            }
        }

        // Tombol Stop & Snooze pada banner alarm aktif
        binding.tombolStopAlarm.setOnClickListener {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_STOP_ALARM)
        }
        binding.tombolSnoozeAlarm.setOnClickListener {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_SNOOZE_ALARM)
        }
    }

    private fun beritahuLayananPerubahan() {
        if (pengaturan.layananAktif || PemantauStatusBaterai.statusSaatIni.statusAlarm != StatusAlarm.SIAGA) {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_PERBARUI_PENGATURAN)
        }
    }

    private fun tampilkanDialogPilihanNada() {
        val opsi = arrayOf(
            getString(R.string.opsi_nada_sistem),
            getString(R.string.opsi_nada_lokal)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.judul_nada_dering)
            .setItems(opsi) { _, indeks ->
                when (indeks) {
                    0 -> bukaPemilihNadaSistem()
                    1 -> bukaPemilihAudioLokal()
                }
            }
            .show()
    }

    private fun bukaPemilihNadaSistem() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.judul_nada_dering))
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            val uriLama = pengaturan.uriNadaDering?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uriLama)
        }
        runCatching { launcherPilihNadaSistem.launch(intent) }
    }

    private fun bukaPemilihAudioLokal() {
        runCatching {
            launcherPilihAudioLokal.launch(arrayOf("audio/*"))
        }.onFailure {
            Toast.makeText(this, getString(R.string.pesan_audio_gagal), Toast.LENGTH_SHORT).show()
        }
    }

    private fun simpanNadaDeringBaru(uriString: String?, nama: String) {
        pengaturan = pengaturan.copy(uriNadaDering = uriString, namaNadaDering = nama)
        preferensi.simpanNadaDering(uriString, nama)
        binding.teksNamaNada.text = nama
        beritahuLayananPerubahan()
        Toast.makeText(this, getString(R.string.pesan_audio_tersimpan, nama), Toast.LENGTH_SHORT).show()
    }

    private fun bacaNamaFile(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun perbaruiBannerIzinNotifikasi() {
        val perluIzin = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        binding.kartuIzinNotifikasi.visibility = if (perluIzin) View.VISIBLE else View.GONE
    }

    private fun perbaruiStatusOptimasiBaterai() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val dikecualikan = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            powerManager.isIgnoringBatteryOptimizations(packageName)

        if (dikecualikan) {
            binding.teksDescOptimasi.text = getString(R.string.desc_optimasi_sudah)
            binding.tombolOptimasiBaterai.text = getString(R.string.status_optimasi_ok)
            binding.tombolOptimasiBaterai.isEnabled = false
        } else {
            binding.teksDescOptimasi.text = getString(R.string.desc_optimasi_belum)
            binding.tombolOptimasiBaterai.text = getString(R.string.tombol_atur_optimasi)
            binding.tombolOptimasiBaterai.isEnabled = true
        }
    }

    @SuppressLint("BatteryLife")
    private fun mintaPengecualianOptimasiBaterai() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            perbaruiStatusOptimasiBaterai()
            return
        }

        val intentLangsung = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching {
            startActivity(intentLangsung)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun tampilkanStatusLayanan(statusUI: StatusLayananUI) {
        if (statusUI.layananBerjalan && statusUI.infoBaterai.voltaseMv > 0) {
            tampilkanInfoBaterai(statusUI.infoBaterai)
        } else if (infoBateraiLokal.voltaseMv > 0) {
            tampilkanInfoBaterai(infoBateraiLokal)
        }

        val sedangTes = statusUI.statusAlarm == StatusAlarm.BERDERING_TES
        binding.tombolTesAlarm.text = if (sedangTes) {
            getString(R.string.tombol_hentikan_tes)
        } else {
            getString(R.string.tombol_tes_alarm)
        }

        when (statusUI.statusAlarm) {
            StatusAlarm.SIAGA -> {
                binding.kartuAlarmAktif.visibility = View.GONE
            }
            StatusAlarm.BERDERING_PENUH -> {
                binding.kartuAlarmAktif.visibility = View.VISIBLE
                binding.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_penuh)
                binding.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_penuh)
                binding.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.BERDERING_PANAS -> {
                binding.kartuAlarmAktif.visibility = View.VISIBLE
                binding.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_panas)
                binding.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_panas, pengaturan.batasSuhu)
                binding.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.BERDERING_TES -> {
                binding.kartuAlarmAktif.visibility = View.VISIBLE
                binding.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_tes)
                binding.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_tes)
                binding.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.DITUNDA -> {
                binding.kartuAlarmAktif.visibility = View.VISIBLE
                binding.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_tunda)
                binding.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_tunda, statusUI.sisaMenitSnooze.coerceAtLeast(1))
                binding.tombolSnoozeAlarm.visibility = View.GONE
            }
        }
    }

    private fun tampilkanInfoBaterai(info: InfoBaterai) {
        binding.teksPersentase.text = getString(R.string.format_persen, info.persentase)
        // Mode Ringan Android Go menonaktifkan animasi indikator untuk menghemat CPU/RAM
        binding.progresBaterai.setProgressCompat(info.persentase, !pengaturan.modeRinganGo)

        val warnaIndikator = when {
            pengaturan.peringatanSuhuAktif && info.suhuCelsius >= pengaturan.batasSuhu ->
                ContextCompat.getColor(this, R.color.warna_peringatan)
            info.persentase >= pengaturan.targetPersen && info.sedangMengisi ->
                ContextCompat.getColor(this, R.color.md_theme_error)
            else ->
                ContextCompat.getColor(this, R.color.md_theme_primary)
        }
        binding.progresBaterai.setIndicatorColor(warnaIndikator)

        binding.teksStatusBaterai.text = when (info.statusPengisian) {
            JenisStatusPengisian.MENGISI -> getString(R.string.status_mengisi)
            JenisStatusPengisian.PENUH -> getString(R.string.status_penuh)
            JenisStatusPengisian.TIDAK_MENGISI -> getString(R.string.status_tidak_mengisi)
            JenisStatusPengisian.TIDAK_DIKETAHUI -> getString(R.string.status_tidak_diketahui)
        }

        binding.teksSumberDaya.text = when (info.sumberDaya) {
            SumberDaya.AC -> getString(R.string.sumber_ac)
            SumberDaya.USB -> getString(R.string.sumber_usb)
            SumberDaya.NIRKABEL -> getString(R.string.sumber_nirkabel)
            SumberDaya.BATERAI -> getString(R.string.sumber_baterai)
        }

        binding.teksSuhu.text = getString(R.string.format_suhu_c, info.suhuCelsius)
        binding.teksVoltase.text = getString(R.string.format_voltase, info.voltaseVolt)
        binding.teksKesehatan.text = when (info.kesehatan) {
            KesehatanBaterai.BAIK -> getString(R.string.kesehatan_baik)
            KesehatanBaterai.TERLALU_PANAS -> getString(R.string.kesehatan_panas)
            KesehatanBaterai.RUSAK -> getString(R.string.kesehatan_rusak)
            KesehatanBaterai.VOLTASE_TINGGI -> getString(R.string.kesehatan_voltase_tinggi)
            KesehatanBaterai.DINGIN -> getString(R.string.kesehatan_dingin)
            KesehatanBaterai.NORMAL -> getString(R.string.kesehatan_tidak_diketahui)
        }

        val warnaSuhu = if (pengaturan.peringatanSuhuAktif && info.suhuCelsius >= pengaturan.batasSuhu) {
            R.color.warna_peringatan
        } else {
            R.color.md_theme_onBackground
        }
        binding.teksSuhu.setTextColor(ContextCompat.getColor(this, warnaSuhu))
    }

    private fun daftarReceiverBateraiLokal() {
        if (receiverLokalTerdaftar) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(penerimaBateraiLokal, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(penerimaBateraiLokal, filter)
        }
        if (sticky != null) {
            infoBateraiLokal = InfoBaterai.dariIntent(sticky)
            tampilkanInfoBaterai(infoBateraiLokal)
        }
        receiverLokalTerdaftar = true
    }

    private fun lepasReceiverBateraiLokal() {
        if (!receiverLokalTerdaftar) return
        runCatching { unregisterReceiver(penerimaBateraiLokal) }
        receiverLokalTerdaftar = false
    }

    companion object {
        private const val MIN_BATAS_PERSEN = 50
        private const val MIN_MENIT_SNOOZE = 1
        private const val MIN_BATAS_SUHU = 38
    }
}
