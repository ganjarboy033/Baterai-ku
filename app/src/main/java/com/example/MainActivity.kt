package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.data.DatabaseRiwayat
import com.example.data.PengelolaPreferensi
import com.example.databinding.ActivityMainBinding
import com.example.layanan.BatteryService
import com.example.layanan.PemantauStatusBaterai
import com.example.layanan.PengelolaRekaman
import com.example.layanan.PengendaliAlarm
import com.example.model.GayaIndikatorMelayang
import com.example.model.InfoBaterai
import com.example.model.JenisCharger
import com.example.model.JenisStatusPengisian
import com.example.model.KesehatanBaterai
import com.example.model.KondisiSuara
import com.example.model.PengaturanAlarm
import com.example.model.PolaGetar
import com.example.model.SlotAudio
import com.example.model.StatusAlarm
import com.example.model.StatusLayananUI
import com.example.model.SumberDaya
import com.example.model.WarnaAksen
import com.example.widget.BatteryWidgetProvider
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Layar utama aplikasi Alarm Baterai Penuh dengan 4 tab navigasi bawah,
 * Dark Glass UI Material 3, rekaman suara mikrofon, TTS, Mode Malam, riwayat SQLite,
 * diagnostik charger lengkap, aksen warna dinamis, dan panel debug tersembunyi (7x ketuk).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferensi: PengelolaPreferensi
    private lateinit var database: DatabaseRiwayat
    private lateinit var pengelolaRekaman: PengelolaRekaman
    private lateinit var pengendaliTes: PengendaliAlarm

    private var pengaturan = PengaturanAlarm()
    private var sedangMengisiForm = false
    private var receiverLokalTerdaftar = false
    private var infoBateraiLokal = InfoBaterai()
    private var jumlahEventLokal = 0
    private var slotSedangDipilih: KondisiSuara = KondisiSuara.PENUH
    private var ketukanVersi = 0
    private var waktuKetukVersiTerakhir = 0L

    private val launcherIzinNotifikasi = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { diizinkan ->
        perbaruiBannerIzinNotifikasi()
        if (diizinkan && pengaturan.layananAktif) {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
        }
    }

    private val launcherIzinMic = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { diizinkan ->
        if (diizinkan) {
            toggleRekamSuara()
        } else {
            Toast.makeText(this, "Izin mikrofon diperlukan untuk merekam suara", Toast.LENGTH_SHORT).show()
        }
    }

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
        val judul = uri?.let {
            runCatching { RingtoneManager.getRingtone(this, it)?.getTitle(this) }.getOrNull()
        } ?: getString(R.string.nada_bawaan_sistem)
        simpanSlotSuara(slotSedangDipilih, uri?.toString(), judul)
    }

    private val launcherPilihAudioLokal = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val nama = bacaNamaFile(uri) ?: uri.lastPathSegment ?: getString(R.string.opsi_nada_lokal)
        simpanSlotSuara(slotSedangDipilih, uri.toString(), nama)
    }

    private val launcherEksporTxt = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        tulisEkspor(uri, database.eksporKeTeks(), "TXT")
    }

    private val launcherEksporCsv = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        tulisEkspor(uri, database.eksporKeCsv(), "CSV")
    }

    private val pendengarStatus: (StatusLayananUI) -> Unit = { statusUI ->
        runOnUiThread { tampilkanStatusLayanan(statusUI) }
    }

    private val penerimaBateraiLokal = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                jumlahEventLokal++
                infoBateraiLokal = InfoBaterai.dariIntent(this@MainActivity, intent, jumlahEventLokal)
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
        database = DatabaseRiwayat(this)
        pengelolaRekaman = PengelolaRekaman(this)
        pengendaliTes = PengendaliAlarm(this)
        pengaturan = preferensi.bacaPengaturan()

        terapkanInsetsLayar()
        aturNavigasiBawah()
        isiNilaiAwalUI()
        terapkanTemaAksenDanTransparansi()
        pasangPendengarBeranda()
        pasangPendengarAlarm()
        pasangPendengarRiwayat()
        pasangPendengarTampilan()
        perbaruiBannerIzinNotifikasi()
        perbaruiStatusOptimasiBaterai()
        muatUlangRiwayat()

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
        // Selaraskan switch overlay jika pengguna batal memberi izin di Settings
        if (pengaturan.indikatorMelayangAktif &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(this)
        ) {
            sedangMengisiForm = true
            binding.panelTampilan.switchOverlay.isChecked = false
            pengaturan = pengaturan.copy(indikatorMelayangAktif = false)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_OVERLAY_AKTIF, false)
            sedangMengisiForm = false
        }
    }

    override fun onStop() {
        PemantauStatusBaterai.lepas(pendengarStatus)
        lepasReceiverBateraiLokal()
        super.onStop()
    }

    override fun onDestroy() {
        pengelolaRekaman.lepas()
        pengendaliTes.lepasSemua()
        super.onDestroy()
    }

    private fun terapkanInsetsLayar() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.kontainerAkar) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.navigasiBawah.updatePadding(bottom = bars.bottom)
            insets
        }
    }

    private fun aturNavigasiBawah() {
        binding.navigasiBawah.setOnItemSelectedListener { item ->
            binding.panelBeranda.root.visibility = if (item.itemId == R.id.nav_beranda) View.VISIBLE else View.GONE
            binding.panelAlarm.root.visibility = if (item.itemId == R.id.nav_alarm) View.VISIBLE else View.GONE
            binding.panelRiwayat.root.visibility = if (item.itemId == R.id.nav_riwayat) View.VISIBLE else View.GONE
            binding.panelTampilan.root.visibility = if (item.itemId == R.id.nav_tampilan) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_riwayat) muatUlangRiwayat()
            binding.scrollKonten.scrollTo(0, 0)
            true
        }
    }

    private fun isiNilaiAwalUI() {
        sedangMengisiForm = true
        val b = binding.panelBeranda
        val a = binding.panelAlarm
        val t = binding.panelTampilan

        b.switchLayananAktif.isChecked = pengaturan.layananAktif
        b.switchAutoAktifCas.isChecked = pengaturan.autoAktifSaatDicas
        b.switchAutoHentiCabut.isChecked = pengaturan.autoHentiSaatDicabut

        a.seekBatasPersen.progress = (pengaturan.targetPersen - 50).coerceIn(0, 50)
        a.switchBatasLemah.isChecked = pengaturan.batasLemahAktif
        a.seekBatasLemah.progress = (pengaturan.batasLemahPersen - 5).coerceIn(0, 35)
        a.switchPeringatanSuhu.isChecked = pengaturan.peringatanSuhuAktif
        a.seekBatasSuhu.progress = (pengaturan.batasSuhu - 38).coerceIn(0, 12)
        a.seekVolume.progress = pengaturan.volumeAlarm.coerceIn(0, 100)
        a.seekSnooze.progress = (pengaturan.menitSnooze - 1).coerceIn(0, 14)

        a.switchAlarmSuara.isChecked = pengaturan.alarmSuaraAktif
        a.switchBypassSenyap.isChecked = pengaturan.bypassModeSenyap
        a.switchFadeIn.isChecked = pengaturan.fadeInAktif
        a.switchGetar.isChecked = pengaturan.getarAktif
        a.switchSenter.isChecked = pengaturan.senterAktif
        a.switchQuietHours.isChecked = pengaturan.quietHoursAktif

        a.switchTts.isChecked = pengaturan.ttsAktif
        a.inputTeksTts.setText(pengaturan.teksTts)
        a.seekRateTts.progress = ((pengaturan.kecepatanTts - 0.5f) * 10f).toInt().coerceIn(0, 15)
        a.seekPitchTts.progress = ((pengaturan.nadaTts - 0.5f) * 10f).toInt().coerceIn(0, 15)

        t.seekTransparansi.progress = (pengaturan.transparansiKartu - 40).coerceIn(0, 60)
        t.switchOverlay.isChecked = pengaturan.indikatorMelayangAktif
        t.switchModeRingan.isChecked = pengaturan.modeRinganGo

        perbaruiSemuaLabel()
        perbaruiLabelSlotSuara()
        perbaruiInfoRekaman()
        sedangMengisiForm = false
    }

    private fun perbaruiSemuaLabel() {
        val b = binding.panelBeranda
        val a = binding.panelAlarm
        val t = binding.panelTampilan

        b.teksTargetHero.text = getString(R.string.format_target_ringkas, pengaturan.targetPersen)
        b.teksDescSakelarUtama.text = if (pengaturan.layananAktif) {
            getString(R.string.desc_sakelar_utama, pengaturan.targetPersen)
        } else {
            getString(R.string.desc_sakelar_nonaktif)
        }

        binding.badgeStatusLayanan.text = if (pengaturan.layananAktif) {
            getString(R.string.badge_layanan_aktif)
        } else {
            getString(R.string.badge_layanan_siaga)
        }

        a.teksNilaiBatasPersen.text = "${pengaturan.targetPersen}%"
        a.teksNilaiLemah.text = "${pengaturan.batasLemahPersen}%"
        a.teksNilaiBatasSuhu.text = "${pengaturan.batasSuhu}°C"
        a.teksNilaiVolume.text = "${pengaturan.volumeAlarm}%"
        a.teksNilaiSnooze.text = "${pengaturan.menitSnooze} menit"
        a.teksNilaiRateTts.text = String.format(Locale.US, "%.1fx", pengaturan.kecepatanTts)
        a.teksNilaiPitchTts.text = String.format(Locale.US, "%.1fx", pengaturan.nadaTts)

        val labelPola = when (pengaturan.polaGetar) {
            PolaGetar.PENDEK -> "Pendek"
            PolaGetar.PANJANG -> "Panjang"
            PolaGetar.DETAK_JANTUNG -> "Detak Jantung"
            PolaGetar.BERULANG -> "Berulang"
        }
        a.tombolPolaGetar.text = "Pola: $labelPola"
        a.tombolJamMulai.text = "Mulai: ${formatMenitJam(pengaturan.quietMulaiMenit)}"
        a.tombolJamSelesai.text = "Selesai: ${formatMenitJam(pengaturan.quietSelesaiMenit)}"

        t.teksNilaiTransparansi.text = "${pengaturan.transparansiKartu}%"
        t.tombolGayaOverlay.text = "Gaya: " + if (pengaturan.gayaIndikatorMelayang == GayaIndikatorMelayang.KAPSUL) {
            getString(R.string.gaya_kapsul)
        } else {
            getString(R.string.gaya_garis_tepi)
        }
    }

    private fun terapkanTemaAksenDanTransparansi() {
        val aksen = pengaturan.warnaAksen
        val warnaUtama = aksen.hexUtama
        val warnaContainer = aksen.hexContainer
        val warnaOnPrimary = aksen.hexOnPrimary

        binding.panelBeranda.progresBaterai.setIndicatorColor(warnaUtama)
        binding.panelBeranda.teksTargetHero.setTextColor(warnaUtama)
        binding.badgeStatusLayanan.backgroundTintList = ColorStateList.valueOf(warnaContainer)
        binding.badgeStatusLayanan.setTextColor(warnaUtama)
        binding.titikKapsulInApp.backgroundTintList = ColorStateList.valueOf(warnaUtama)
        binding.panelBeranda.teksSumberDaya.backgroundTintList = ColorStateList.valueOf(warnaContainer)
        binding.panelBeranda.teksSumberDaya.setTextColor(warnaUtama)

        // Pewarnaan dinamis tombol utama & bottom nav active indicator
        binding.panelTampilan.tombolTesAlarm.backgroundTintList = ColorStateList.valueOf(warnaUtama)
        binding.panelTampilan.tombolTesAlarm.setTextColor(warnaOnPrimary)
        binding.panelAlarm.tombolRekamMic.backgroundTintList = ColorStateList.valueOf(warnaUtama)
        binding.panelAlarm.tombolRekamMic.setTextColor(warnaOnPrimary)
        binding.navigasiBawah.itemActiveIndicatorColor = ColorStateList.valueOf(warnaContainer)

        val alphaKartu = ((pengaturan.transparansiKartu / 100f) * 255).toInt().coerceIn(90, 255)
        val warnaDasarKartu = ContextCompat.getColor(this, R.color.md_theme_surfaceCard)
        val warnaGlass = Color.argb(
            alphaKartu,
            Color.red(warnaDasarKartu),
            Color.green(warnaDasarKartu),
            Color.blue(warnaDasarKartu)
        )
        terapkanAlphaKartuRekursif(binding.scrollKonten, warnaGlass)

        // SeekBar tint
        val tintList = ColorStateList.valueOf(warnaUtama)
        with(binding.panelAlarm) {
            listOf(seekBatasPersen, seekBatasLemah, seekVolume, seekSnooze, seekRateTts, seekPitchTts).forEach {
                it.progressTintList = tintList
                it.thumbTintList = tintList
            }
        }
        binding.panelTampilan.seekTransparansi.progressTintList = tintList
        binding.panelTampilan.seekTransparansi.thumbTintList = tintList
    }

    private fun terapkanAlphaKartuRekursif(view: View, warnaGlass: Int) {
        if (view is MaterialCardView && view.tag == "glass_card") {
            view.setCardBackgroundColor(warnaGlass)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                terapkanAlphaKartuRekursif(view.getChildAt(i), warnaGlass)
            }
        }
    }

    private fun pasangPendengarBeranda() {
        val b = binding.panelBeranda

        b.switchLayananAktif.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(layananAktif = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_LAYANAN_AKTIF, aktif)
            perbaruiSemuaLabel()
            if (aktif) {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_MULAI_LAYANAN)
            } else {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_HENTIKAN_LAYANAN)
            }
        }

        b.switchAutoAktifCas.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(autoAktifSaatDicas = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_AUTO_AKTIF, aktif)
            beritahuLayananPerubahan()
        }

        b.switchAutoHentiCabut.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(autoHentiSaatDicabut = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_AUTO_HENTI, aktif)
            beritahuLayananPerubahan()
        }

        b.tombolIzinNotifikasi.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcherIzinNotifikasi.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        b.tombolOptimasiBaterai.setOnClickListener { mintaPengecualianOptimasiBaterai() }
        b.tombolStopAlarm.setOnClickListener {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_STOP_ALARM)
        }
        b.tombolSnoozeAlarm.setOnClickListener {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_SNOOZE_ALARM)
        }
    }

    private fun pasangPendengarAlarm() {
        val a = binding.panelAlarm

        a.seekBatasPersen.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(targetPersen = 50 + p); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_TARGET_PERSEN, pengaturan.targetPersen)
                beritahuLayananPerubahan()
            }
        ))

        a.switchBatasLemah.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(batasLemahAktif = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_LEMAH_AKTIF, aktif)
            beritahuLayananPerubahan()
        }
        a.seekBatasLemah.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(batasLemahPersen = 5 + p); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_LEMAH_PERSEN, pengaturan.batasLemahPersen)
                beritahuLayananPerubahan()
            }
        ))

        a.switchPeringatanSuhu.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(peringatanSuhuAktif = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_PERINGATAN_SUHU, aktif)
            beritahuLayananPerubahan()
        }
        a.seekBatasSuhu.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(batasSuhu = 38 + p); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_BATAS_SUHU, pengaturan.batasSuhu)
                beritahuLayananPerubahan()
            }
        ))

        a.seekVolume.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(volumeAlarm = p); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_VOLUME, pengaturan.volumeAlarm)
                beritahuLayananPerubahan()
            }
        ))

        a.seekSnooze.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(menitSnooze = 1 + p); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_SNOOZE, pengaturan.menitSnooze)
                beritahuLayananPerubahan()
            }
        ))

        a.switchAlarmSuara.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(alarmSuaraAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_ALARM_SUARA, v)
            beritahuLayananPerubahan()
        }
        a.switchBypassSenyap.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(bypassModeSenyap = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_BYPASS_SENYAP, v)
            beritahuLayananPerubahan()
        }
        a.switchFadeIn.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(fadeInAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_FADE_IN, v)
            beritahuLayananPerubahan()
        }
        a.switchGetar.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(getarAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_GETAR, v)
            beritahuLayananPerubahan()
        }
        a.switchSenter.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(senterAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_SENTER, v)
            beritahuLayananPerubahan()
        }

        a.tombolPolaGetar.setOnClickListener { tampilkanDialogPolaGetar() }
        a.tombolTesGetar.setOnClickListener { pengendaliTes.tesGetar(pengaturan.polaGetar) }

        a.switchQuietHours.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(quietHoursAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_QUIET_AKTIF, v)
            beritahuLayananPerubahan()
        }
        a.tombolJamMulai.setOnClickListener { pilihJamModeMalam(mulai = true) }
        a.tombolJamSelesai.setOnClickListener { pilihJamModeMalam(mulai = false) }

        // Mic Recorder
        a.tombolRekamMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                launcherIzinMic.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                toggleRekamSuara()
            }
        }
        a.tombolKelolaRekaman.setOnClickListener { tampilkanDialogKelolaRekaman() }

        // 5 Slot Suara
        a.tombolSlotPenuh.setOnClickListener { tampilkanDialogPilihSlot(KondisiSuara.PENUH) }
        a.tombolSlotLemah.setOnClickListener { tampilkanDialogPilihSlot(KondisiSuara.LEMAH) }
        a.tombolSlotOverheat.setOnClickListener { tampilkanDialogPilihSlot(KondisiSuara.OVERHEAT) }
        a.tombolSlotDicolok.setOnClickListener { tampilkanDialogPilihSlot(KondisiSuara.DICOLOK) }
        a.tombolSlotDicabut.setOnClickListener { tampilkanDialogPilihSlot(KondisiSuara.DICABUT) }

        // Text-to-Speech
        a.switchTts.setOnCheckedChangeListener { _, v ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(ttsAktif = v)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_TTS_AKTIF, v)
            beritahuLayananPerubahan()
        }
        a.inputTeksTts.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (sedangMengisiForm) return
                val teks = s?.toString().orEmpty()
                pengaturan = pengaturan.copy(teksTts = teks)
                preferensi.simpanString(PengelolaPreferensi.KUNCI_TTS_TEKS, teks)
            }
        })
        a.seekRateTts.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(kecepatanTts = 0.5f + (p * 0.1f)); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanFloat(PengelolaPreferensi.KUNCI_TTS_RATE, pengaturan.kecepatanTts)
                beritahuLayananPerubahan()
            }
        ))
        a.seekPitchTts.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p -> pengaturan = pengaturan.copy(nadaTts = 0.5f + (p * 0.1f)); perbaruiSemuaLabel() },
            saatLepas = {
                preferensi.simpanFloat(PengelolaPreferensi.KUNCI_TTS_PITCH, pengaturan.nadaTts)
                beritahuLayananPerubahan()
            }
        ))
        a.tombolTesTts.setOnClickListener {
            pengendaliTes.tesTts(pengaturan.teksTts, pengaturan.kecepatanTts, pengaturan.nadaTts, infoBateraiLokal)
        }
    }

    private fun pasangPendengarRiwayat() {
        val r = binding.panelRiwayat
        val fmtNama = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault())
        r.tombolEksporTxt.setOnClickListener {
            launcherEksporTxt.launch("riwayat_baterai_${fmtNama.format(Date())}.txt")
        }
        r.tombolEksporCsv.setOnClickListener {
            launcherEksporCsv.launch("riwayat_baterai_${fmtNama.format(Date())}.csv")
        }
        r.tombolHapusRiwayat.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Hapus Semua Riwayat?")
                .setMessage("Catatan perubahan baterai dan ringkasan sesi akan dibersihkan.")
                .setPositiveButton("Hapus") { _, _ ->
                    database.hapusSemua()
                    muatUlangRiwayat()
                    Toast.makeText(this, "Riwayat dibersihkan", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun pasangPendengarTampilan() {
        val t = binding.panelTampilan

        t.tombolAksenMint.setOnClickListener { pilihAksen(WarnaAksen.MINT) }
        t.tombolAksenBiru.setOnClickListener { pilihAksen(WarnaAksen.BIRU_ES) }
        t.tombolAksenUngu.setOnClickListener { pilihAksen(WarnaAksen.UNGU) }
        t.tombolAksenOranye.setOnClickListener { pilihAksen(WarnaAksen.ORANYE) }

        t.seekTransparansi.setOnSeekBarChangeListener(seekListener(
            saatUbah = { p ->
                pengaturan = pengaturan.copy(transparansiKartu = 40 + p)
                perbaruiSemuaLabel()
                terapkanTemaAksenDanTransparansi()
            },
            saatLepas = {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_TRANSPARANSI, pengaturan.transparansiKartu)
            }
        ))

        t.switchOverlay.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            if (aktif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                sedangMengisiForm = true
                t.switchOverlay.isChecked = false
                sedangMengisiForm = false
                tampilkanDialogIzinOverlay()
                return@setOnCheckedChangeListener
            }
            pengaturan = pengaturan.copy(indikatorMelayangAktif = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_OVERLAY_AKTIF, aktif)
            beritahuLayananPerubahan()
        }

        t.tombolGayaOverlay.setOnClickListener {
            val gayaBaru = if (pengaturan.gayaIndikatorMelayang == GayaIndikatorMelayang.KAPSUL) {
                GayaIndikatorMelayang.GARIS_TEPI
            } else {
                GayaIndikatorMelayang.KAPSUL
            }
            pengaturan = pengaturan.copy(gayaIndikatorMelayang = gayaBaru)
            preferensi.simpanString(PengelolaPreferensi.KUNCI_OVERLAY_GAYA, gayaBaru.kunci)
            perbaruiSemuaLabel()
            beritahuLayananPerubahan()
        }

        t.switchModeRingan.setOnCheckedChangeListener { _, aktif ->
            if (sedangMengisiForm) return@setOnCheckedChangeListener
            pengaturan = pengaturan.copy(modeRinganGo = aktif)
            preferensi.simpanBoolean(PengelolaPreferensi.KUNCI_MODE_RINGAN, aktif)
        }

        t.tombolTesAlarm.setOnClickListener {
            val statusSekarang = PemantauStatusBaterai.statusSaatIni.statusAlarm
            if (statusSekarang == StatusAlarm.BERDERING_TES) {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_STOP_ALARM)
            } else {
                BatteryService.kirimPerintah(this, BatteryService.AKSI_TES_ALARM)
            }
        }

        // Panel Debug Tersembunyi (ketuk baris Versi Aplikasi 7x)
        t.kartuVersiApp.setOnClickListener {
            val sekarang = System.currentTimeMillis()
            if (sekarang - waktuKetukVersiTerakhir > 1600L) ketukanVersi = 0
            waktuKetukVersiTerakhir = sekarang
            ketukanVersi++
            if (ketukanVersi >= 7) {
                ketukanVersi = 0
                tampilkanPanelDebug()
            } else if (ketukanVersi >= 4) {
                Toast.makeText(this, "Ketuk ${7 - ketukanVersi}x lagi untuk Panel Debug", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun pilihAksen(aksen: WarnaAksen) {
        pengaturan = pengaturan.copy(warnaAksen = aksen)
        preferensi.simpanString(PengelolaPreferensi.KUNCI_WARNA_AKSEN, aksen.kunci)
        terapkanTemaAksenDanTransparansi()
        BatteryWidgetProvider.perbaruiSemua(this, infoBateraiLokal)
        beritahuLayananPerubahan()
    }

    private fun tampilkanDialogIzinOverlay() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Izin Indikator Melayang")
            .setMessage("Untuk menampilkan kapsul tipis atau garis tepi layar saat mengisi daya di atas aplikasi lain, izinkan opsi Tampilkan di atas aplikasi lain.")
            .setPositiveButton("Buka Pengaturan") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    runCatching { startActivity(intent) }
                }
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun tampilkanPanelDebug() {
        val info = PemantauStatusBaterai.statusSaatIni.infoBaterai.takeIf { it.voltaseMv > 0 } ?: infoBateraiLokal
        val sesi = preferensi.bacaSesiBerjalan()
        val pesan = buildString {
            appendLine("Voltase mentah : ${info.voltaseMv} mV")
            appendLine("Arus mentah    : ${info.arusMentah} (norm: ${info.arusMa} mA)")
            appendLine("Daya estimasi  : ${String.format(Locale.US, "%.2f", info.dayaWatt)} W")
            appendLine("Suhu mentah    : ${info.suhuMentah} (${info.suhuCelsius}°C)")
            appendLine("Status raw int : ${info.statusRawInt}")
            appendLine("Plugged raw    : ${info.pluggedRawInt}")
            appendLine("Event masuk    : ${info.jumlahEventMasuk}")
            appendLine("Mode Malam     : ${pengendaliTes.dalamModeMalam(pengaturan)}")
            appendLine("Sesi aktif     : ${if (sesi != null) "Ya (awal ${sesi.second}%)" else "Tidak"}")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Panel Debug Sistem")
            .setMessage(pesan)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun toggleRekamSuara() {
        if (!pengelolaRekaman.sedangMerekam()) {
            if (pengelolaRekaman.mulaiRekam()) {
                binding.panelAlarm.tombolRekamMic.text = getString(R.string.tombol_stop_rekam)
                Toast.makeText(this, "Merekam suara… ketuk lagi untuk berhenti", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memulai perekam suara", Toast.LENGTH_SHORT).show()
            }
        } else {
            val file = pengelolaRekaman.hentikanRekam()
            binding.panelAlarm.tombolRekamMic.text = getString(R.string.tombol_mulai_rekam)
            if (file != null) {
                tampilkanDialogSimpanRekaman(file)
            }
        }
    }

    private fun tampilkanDialogSimpanRekaman(fileSementara: File) {
        val input = EditText(this).apply {
            hint = "Contoh: Suara Baterai Penuh"
            setPadding(48, 32, 48, 24)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Beri Nama Rekaman")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Simpan") { _, _ ->
                val fileFinal = pengelolaRekaman.simpanDenganNama(fileSementara, input.text.toString())
                perbaruiInfoRekaman()
                Toast.makeText(this, "Tersimpan: ${fileFinal.nameWithoutExtension}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Buang") { _, _ ->
                runCatching { fileSementara.delete() }
            }
            .show()
    }

    private fun tampilkanDialogKelolaRekaman() {
        val daftar = pengelolaRekaman.daftarRekaman()
        if (daftar.isEmpty()) {
            Toast.makeText(this, "Belum ada rekaman tersimpan", Toast.LENGTH_SHORT).show()
            return
        }
        val label = daftar.map { "${it.nama} (${it.ukuranByte / 1024} KB)" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Rekaman Suara Tersimpan")
            .setItems(label) { _, i ->
                val item = daftar[i]
                MaterialAlertDialogBuilder(this)
                    .setTitle(item.nama)
                    .setItems(arrayOf("Putar Pratinjau", "Pasang ke Baterai Penuh", "Hapus")) { _, aksi ->
                        when (aksi) {
                            0 -> pengelolaRekaman.putarPratinjau(item.path)
                            1 -> simpanSlotSuara(KondisiSuara.PENUH, item.path, item.nama)
                            2 -> {
                                pengelolaRekaman.hapusRekaman(item.path)
                                perbaruiInfoRekaman()
                            }
                        }
                    }
                    .show()
            }
            .show()
    }

    private fun perbaruiInfoRekaman() {
        val jumlah = pengelolaRekaman.daftarRekaman().size
        binding.panelAlarm.teksInfoRekaman.text = if (jumlah > 0) {
            "$jumlah rekaman tersimpan di perangkat"
        } else {
            "Belum ada rekaman suara pribadi"
        }
    }

    private fun tampilkanDialogPilihSlot(kondisi: KondisiSuara) {
        slotSedangDipilih = kondisi
        val opsi = arrayOf(
            getString(R.string.opsi_nada_sistem),
            getString(R.string.opsi_nada_lokal),
            getString(R.string.opsi_nada_rekaman),
            getString(R.string.opsi_reset_nada)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Pilih Suara: ${kondisi.name.lowercase().replaceFirstChar { it.uppercase() }}")
            .setItems(opsi) { _, i ->
                when (i) {
                    0 -> bukaPemilihNadaSistem()
                    1 -> runCatching { launcherPilihAudioLokal.launch(arrayOf("audio/*")) }
                        .onFailure { Toast.makeText(this, getString(R.string.pesan_audio_gagal), Toast.LENGTH_SHORT).show() }
                    2 -> pilihRekamanUntukSlot(kondisi)
                    3 -> simpanSlotSuara(kondisi, null, null)
                }
            }
            .show()
    }

    private fun pilihRekamanUntukSlot(kondisi: KondisiSuara) {
        val daftar = pengelolaRekaman.daftarRekaman()
        if (daftar.isEmpty()) {
            Toast.makeText(this, "Rekam suara terlebih dahulu di bagian Mic", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Pilih Rekaman")
            .setItems(daftar.map { it.nama }.toTypedArray()) { _, i ->
                val item = daftar[i]
                simpanSlotSuara(kondisi, item.path, item.nama)
            }
            .show()
    }

    private fun bukaPemilihNadaSistem() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.judul_slot_suara))
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        }
        runCatching { launcherPilihNadaSistem.launch(intent) }
    }

    private fun simpanSlotSuara(kondisi: KondisiSuara, uri: String?, nama: String?) {
        val petaBaru = pengaturan.slotSuara.toMutableMap()
        if (uri == null && nama == null) {
            petaBaru.remove(kondisi)
        } else {
            petaBaru[kondisi] = SlotAudio(uri, nama)
        }
        pengaturan = pengaturan.copy(slotSuara = petaBaru)
        preferensi.simpanSlotAudio(kondisi, uri, nama)
        perbaruiLabelSlotSuara()
        beritahuLayananPerubahan()
        Toast.makeText(
            this,
            getString(R.string.pesan_audio_tersimpan, nama ?: getString(R.string.nada_bawaan_sistem)),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun perbaruiLabelSlotSuara() {
        val a = binding.panelAlarm
        val defaultAlarm = getString(R.string.nada_bawaan_sistem)
        a.teksSlotPenuh.text = pengaturan.slotSuara[KondisiSuara.PENUH]?.nama ?: defaultAlarm
        a.teksSlotLemah.text = pengaturan.slotSuara[KondisiSuara.LEMAH]?.nama ?: defaultAlarm
        a.teksSlotOverheat.text = pengaturan.slotSuara[KondisiSuara.OVERHEAT]?.nama ?: defaultAlarm
        a.teksSlotDicolok.text = pengaturan.slotSuara[KondisiSuara.DICOLOK]?.nama ?: "Hening"
        a.teksSlotDicabut.text = pengaturan.slotSuara[KondisiSuara.DICABUT]?.nama ?: "Hening"
    }

    private fun tampilkanDialogPolaGetar() {
        val semua = PolaGetar.entries.toTypedArray()
        val label = arrayOf("Pendek", "Panjang", "Detak Jantung", "Berulang")
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.label_pola_getar)
            .setItems(label) { _, i ->
                val pola = semua[i]
                pengaturan = pengaturan.copy(polaGetar = pola)
                preferensi.simpanString(PengelolaPreferensi.KUNCI_POLA_GETAR, pola.kunci)
                perbaruiSemuaLabel()
                beritahuLayananPerubahan()
            }
            .show()
    }

    private fun pilihJamModeMalam(mulai: Boolean) {
        val total = if (mulai) pengaturan.quietMulaiMenit else pengaturan.quietSelesaiMenit
        TimePickerDialog(this, { _, jam, menit ->
            val nilai = jam * 60 + menit
            pengaturan = if (mulai) {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_QUIET_MULAI, nilai)
                pengaturan.copy(quietMulaiMenit = nilai)
            } else {
                preferensi.simpanInt(PengelolaPreferensi.KUNCI_QUIET_SELESAI, nilai)
                pengaturan.copy(quietSelesaiMenit = nilai)
            }
            perbaruiSemuaLabel()
            beritahuLayananPerubahan()
        }, total / 60, total % 60, true).show()
    }

    private fun muatUlangRiwayat() {
        val r = binding.panelRiwayat
        val fmtJam = SimpleDateFormat("HH:mm", Locale.getDefault())
        val daftarSesi = database.ambilSesiTerbaru(5)
        r.teksRingkasanSesi.text = if (daftarSesi.isEmpty()) {
            getString(R.string.belum_ada_sesi)
        } else {
            daftarSesi.joinToString("\n\n") { s ->
                "${fmtJam.format(Date(s.selesaiMs))} — Naik dari ${s.persenAwal}% ke ${s.persenAkhir}% dalam ${s.durasiMenit} menit • Puncak ${String.format(Locale.US, "%.1f", s.suhuPuncak)}°C"
            }
        }

        val daftarLog = database.ambilLogTerbaru(100)
        r.teksDaftarLog.text = if (daftarLog.isEmpty()) {
            getString(R.string.belum_ada_log)
        } else {
            daftarLog.joinToString("\n") { l ->
                val tanda = if (l.sedangMengisi) "⚡" else "•"
                "${fmtJam.format(Date(l.waktuMs))} — ${l.persen}% (${String.format(Locale.US, "%.1f", l.suhuCelsius)}°C) $tanda"
            }
        }
    }

    private fun tulisEkspor(uri: Uri, isi: String, format: String) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(isi.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Riwayat berhasil diekspor ke $format", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Gagal mengekspor file $format", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bacaNamaFile(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
    }

    private fun perbaruiBannerIzinNotifikasi() {
        val perlu = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        binding.panelBeranda.kartuIzinNotifikasi.visibility = if (perlu) View.VISIBLE else View.GONE
    }

    private fun perbaruiStatusOptimasiBaterai() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ok = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || powerManager.isIgnoringBatteryOptimizations(packageName)
        binding.panelBeranda.teksDescOptimasi.text = getString(
            if (ok) R.string.desc_optimasi_sudah else R.string.desc_optimasi_belum
        )
        binding.panelBeranda.tombolOptimasiBaterai.text = getString(
            if (ok) R.string.status_optimasi_ok else R.string.tombol_atur_optimasi
        )
        binding.panelBeranda.tombolOptimasiBaterai.isEnabled = !ok
    }

    @SuppressLint("BatteryLife")
    private fun mintaPengecualianOptimasiBaterai() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    private fun beritahuLayananPerubahan() {
        if (pengaturan.layananAktif || PemantauStatusBaterai.statusSaatIni.statusAlarm != StatusAlarm.SIAGA) {
            BatteryService.kirimPerintah(this, BatteryService.AKSI_PERBARUI_PENGATURAN)
        }
    }

    private fun tampilkanStatusLayanan(statusUI: StatusLayananUI) {
        if (statusUI.layananBerjalan && statusUI.infoBaterai.voltaseMv > 0) {
            tampilkanInfoBaterai(statusUI.infoBaterai)
        } else if (infoBateraiLokal.voltaseMv > 0) {
            tampilkanInfoBaterai(infoBateraiLokal)
        }

        val sedangTes = statusUI.statusAlarm == StatusAlarm.BERDERING_TES
        binding.panelTampilan.tombolTesAlarm.text = getString(
            if (sedangTes) R.string.tombol_hentikan_tes else R.string.tombol_tes_alarm
        )

        val b = binding.panelBeranda
        when (statusUI.statusAlarm) {
            StatusAlarm.SIAGA -> b.kartuAlarmAktif.visibility = View.GONE
            StatusAlarm.BERDERING_PENUH -> {
                b.kartuAlarmAktif.visibility = View.VISIBLE
                b.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_penuh)
                b.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_penuh)
                b.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.BERDERING_LEMAH -> {
                b.kartuAlarmAktif.visibility = View.VISIBLE
                b.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_lemah)
                b.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_lemah, pengaturan.batasLemahPersen)
                b.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.BERDERING_PANAS -> {
                b.kartuAlarmAktif.visibility = View.VISIBLE
                b.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_panas)
                b.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_panas, pengaturan.batasSuhu)
                b.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.BERDERING_TES -> {
                b.kartuAlarmAktif.visibility = View.VISIBLE
                b.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_tes)
                b.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_tes)
                b.tombolSnoozeAlarm.visibility = View.VISIBLE
            }
            StatusAlarm.DITUNDA -> {
                b.kartuAlarmAktif.visibility = View.VISIBLE
                b.teksJudulAlarmAktif.text = getString(R.string.judul_alarm_tunda)
                b.teksPesanAlarmAktif.text = getString(R.string.pesan_alarm_tunda, statusUI.sisaMenitSnooze.coerceAtLeast(1))
                b.tombolSnoozeAlarm.visibility = View.GONE
            }
        }
    }

    private fun tampilkanInfoBaterai(info: InfoBaterai) {
        val b = binding.panelBeranda
        b.teksPersentase.text = getString(R.string.format_persen, info.persentase)
        b.progresBaterai.setProgressCompat(info.persentase, !pengaturan.modeRinganGo)

        val warnaIndikator = when {
            pengaturan.peringatanSuhuAktif && info.suhuCelsius >= pengaturan.batasSuhu ->
                ContextCompat.getColor(this, R.color.warna_peringatan)
            info.persentase >= pengaturan.targetPersen && info.sedangMengisi ->
                ContextCompat.getColor(this, R.color.md_theme_error)
            else -> pengaturan.warnaAksen.hexUtama
        }
        b.progresBaterai.setIndicatorColor(warnaIndikator)

        b.teksStatusBaterai.text = when (info.statusPengisian) {
            JenisStatusPengisian.MENGISI -> getString(R.string.status_mengisi)
            JenisStatusPengisian.PENUH -> getString(R.string.status_penuh)
            JenisStatusPengisian.TIDAK_MENGISI -> getString(R.string.status_tidak_mengisi)
            JenisStatusPengisian.TIDAK_DIKETAHUI -> getString(R.string.status_tidak_diketahui)
        }
        b.teksSumberDaya.text = when (info.sumberDaya) {
            SumberDaya.AC -> getString(R.string.sumber_ac)
            SumberDaya.USB -> getString(R.string.sumber_usb)
            SumberDaya.NIRKABEL -> getString(R.string.sumber_nirkabel)
            SumberDaya.BATERAI -> getString(R.string.sumber_baterai)
        }

        b.teksSuhu.text = getString(R.string.format_suhu_c, info.suhuCelsius)
        b.teksVoltase.text = getString(R.string.format_voltase, info.voltaseVolt)
        val sehatTeks = when (info.kesehatan) {
            KesehatanBaterai.BAIK -> getString(R.string.kesehatan_baik)
            KesehatanBaterai.TERLALU_PANAS -> getString(R.string.kesehatan_panas)
            KesehatanBaterai.RUSAK -> getString(R.string.kesehatan_rusak)
            KesehatanBaterai.VOLTASE_TINGGI -> getString(R.string.kesehatan_voltase_tinggi)
            KesehatanBaterai.DINGIN -> getString(R.string.kesehatan_dingin)
            KesehatanBaterai.NORMAL -> getString(R.string.kesehatan_tidak_diketahui)
        }
        b.teksKesehatan.text = if (info.estimasiWearPersen > 0) "$sehatTeks (-${info.estimasiWearPersen}%)" else sehatTeks

        b.teksArusWatt.text = if (info.arusMa > 0) {
            "${info.arusMa} mA • ${String.format(Locale.US, "%.1f", info.dayaWatt)}W"
        } else {
            "—"
        }
        b.teksJenisCharger.text = when (info.jenisCharger) {
            JenisCharger.FAST_CHARGING -> "Fast Charging"
            JenisCharger.NORMAL_AC -> "Normal AC"
            JenisCharger.USB -> "USB"
            JenisCharger.NIRKABEL -> "Nirkabel"
            JenisCharger.TIDAK_TERHUBUNG -> "—"
        }
        b.teksEstimasi.text = if (info.estimasiMenitPenuh > 0) {
            val jam = info.estimasiMenitPenuh / 60
            val mnt = info.estimasiMenitPenuh % 60
            if (jam > 0) "${jam}j ${mnt}m" else "${mnt} mnt"
        } else {
            "—"
        }

        b.kartuKabelLambat.visibility = if (info.kabelLambat) View.VISIBLE else View.GONE

        // Kapsul tipis dalam aplikasi saat sedang mengisi daya
        if (info.sedangMengisi) {
            binding.kapsulInApp.visibility = View.VISIBLE
            binding.teksKapsulInApp.text = if (info.dayaWatt > 0.2f) {
                "${info.persentase}% • ${String.format(Locale.US, "%.1f", info.dayaWatt)}W"
            } else {
                "${info.persentase}% ⚡"
            }
        } else {
            binding.kapsulInApp.visibility = View.GONE
        }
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
            jumlahEventLokal++
            infoBateraiLokal = InfoBaterai.dariIntent(this, sticky, jumlahEventLokal)
            tampilkanInfoBaterai(infoBateraiLokal)
        }
        receiverLokalTerdaftar = true
    }

    private fun lepasReceiverBateraiLokal() {
        if (!receiverLokalTerdaftar) return
        runCatching { unregisterReceiver(penerimaBateraiLokal) }
        receiverLokalTerdaftar = false
    }

    private fun formatMenitJam(totalMenit: Int): String {
        val jam = (totalMenit / 60) % 24
        val menit = totalMenit % 60
        return String.format(Locale.US, "%02d:%02d", jam, menit)
    }

    private fun seekListener(
        saatUbah: (Int) -> Unit,
        saatLepas: () -> Unit
    ) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (!sedangMengisiForm) saatUbah(progress)
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = saatLepas()
    }
}
