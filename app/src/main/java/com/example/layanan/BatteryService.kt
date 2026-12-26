package com.example.layanan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.PengelolaPreferensi
import com.example.model.InfoBaterai
import com.example.model.JenisStatusPengisian
import com.example.model.PengaturanAlarm
import com.example.model.StatusAlarm
import com.example.model.StatusLayananUI

/**
 * Foreground Service super ringan untuk memantau perubahan baterai secara real-time
 * menggunakan BroadcastReceiver ACTION_BATTERY_CHANGED dan membunyikan alarm saat
 * persentase target atau ambang suhu aman tercapai.
 */
class BatteryService : Service() {

    private lateinit var preferensi: PengelolaPreferensi
    private lateinit var pengendaliAlarm: PengendaliAlarm
    private lateinit var notifManager: NotificationManager

    private val handler = Handler(Looper.getMainLooper())
    private var receiverTerdaftar = false
    private var infoTerakhir = InfoBaterai()
    private var pengaturan = PengaturanAlarm()
    private var statusAlarm = StatusAlarm.SIAGA

    // Flag pencegah alarm berdering berulang pada siklus pengisian yang sama
    private var sudahBerbunyiPenuh = false
    private var sudahBerbunyiPanas = false
    private var alasanSebelumSnooze: StatusAlarm = StatusAlarm.BERDERING_PENUH
    private var menitSnoozeTersisa = 0

    private val runnableSnooze = Runnable {
        if (statusAlarm == StatusAlarm.DITUNDA) {
            menitSnoozeTersisa = 0
            // Untuk alarm penuh, hanya bunyikan ulang jika charger masih terhubung
            if (alasanSebelumSnooze == StatusAlarm.BERDERING_PENUH && !infoTerakhir.sedangMengisi) {
                statusAlarm = StatusAlarm.SIAGA
                perbaruiStatusUI()
                notifManager.cancel(ID_NOTIF_ALARM)
                return@Runnable
            }
            picuAlarm(alasanSebelumSnooze)
        }
    }

    private val penerimaBaterai = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val infoBaru = InfoBaterai.dariIntent(intent)
                    evaluasiKondisiBaterai(infoBaru)
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    if (pengaturan.autoAktifSaatDicas && pengaturan.layananAktif) {
                        mulaiForegroundAman(sedangBunyi = pengendaliAlarm.sedangBerbunyi())
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    tanganiChargerDicabut()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferensi = PengelolaPreferensi(this)
        pengendaliAlarm = PengendaliAlarm(this)
        notifManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        pengaturan = preferensi.bacaPengaturan()

        buatChannelNotifikasi()
        bacaStatusBateraiAwal()
        daftarReceiverBaterai()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        pengaturan = preferensi.bacaPengaturan()

        when (intent?.action) {
            AKSI_HENTIKAN_LAYANAN -> {
                hentikanAlarmDanSnooze()
                lepasReceiverBaterai()
                statusAlarm = StatusAlarm.SIAGA
                perbaruiStatusUI(berjalan = false)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            AKSI_CAS_DICABUT -> {
                if (pengaturan.autoHentiSaatDicabut) {
                    hentikanAlarmDanSnooze()
                    notifManager.cancel(ID_NOTIF_ALARM)
                    sudahBerbunyiPenuh = false
                    lepasReceiverBaterai()
                    perbaruiStatusUI(berjalan = false)
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            AKSI_STOP_ALARM -> {
                hentikanAlarmDanSnooze()
                notifManager.cancel(ID_NOTIF_ALARM)
                perbaruiNotifikasiMonitor()
                if (!pengaturan.layananAktif) {
                    perbaruiStatusUI(berjalan = false)
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            AKSI_SNOOZE_ALARM -> {
                tundaAlarm()
            }
            AKSI_TES_ALARM -> {
                mulaiForegroundAman(sedangBunyi = true)
                picuAlarm(StatusAlarm.BERDERING_TES)
                return START_STICKY
            }
            AKSI_PERBARUI_PENGATURAN -> {
                // Reset flag jika pengguna menaikkan target di atas persentase saat ini
                if (infoTerakhir.persentase < pengaturan.targetPersen) {
                    sudahBerbunyiPenuh = false
                }
                if (infoTerakhir.suhuCelsius < pengaturan.batasSuhu) {
                    sudahBerbunyiPanas = false
                }
                perbaruiNotifikasiMonitor()
            }
        }

        mulaiForegroundAman(sedangBunyi = pengendaliAlarm.sedangBerbunyi())
        evaluasiKondisiBaterai(infoTerakhir)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        hentikanAlarmDanSnooze()
        lepasReceiverBaterai()
        perbaruiStatusUI(berjalan = false)
        super.onDestroy()
    }

    private fun bacaStatusBateraiAwal() {
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) {
            infoTerakhir = InfoBaterai.dariIntent(sticky)
        }
    }

    private fun daftarReceiverBaterai() {
        if (receiverTerdaftar) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(penerimaBaterai, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(penerimaBaterai, filter)
        }
        receiverTerdaftar = true
    }

    private fun lepasReceiverBaterai() {
        if (!receiverTerdaftar) return
        runCatching { unregisterReceiver(penerimaBaterai) }
        receiverTerdaftar = false
    }

    private fun evaluasiKondisiBaterai(infoBaru: InfoBaterai) {
        val sebelumnyaMengisi = infoTerakhir.sedangMengisi
        infoTerakhir = infoBaru

        // Jika kabel charger baru saja dicabut, hentikan alarm baterai penuh otomatis
        if (sebelumnyaMengisi && !infoBaru.sedangMengisi) {
            tanganiChargerDicabut()
        }

        if (!infoBaru.sedangMengisi) {
            sudahBerbunyiPenuh = false
        } else if (infoBaru.persentase < (pengaturan.targetPersen - 2)) {
            sudahBerbunyiPenuh = false
        }

        if (infoBaru.suhuCelsius <= (pengaturan.batasSuhu - 2f)) {
            sudahBerbunyiPanas = false
        }

        if (pengaturan.layananAktif && statusAlarm == StatusAlarm.SIAGA) {
            val penuhTercapai = infoBaru.sedangMengisi && infoBaru.persentase >= pengaturan.targetPersen
            val suhuTinggi = pengaturan.peringatanSuhuAktif &&
                infoBaru.suhuCelsius > 0f &&
                infoBaru.suhuCelsius >= pengaturan.batasSuhu

            when {
                penuhTercapai && !sudahBerbunyiPenuh -> {
                    sudahBerbunyiPenuh = true
                    picuAlarm(StatusAlarm.BERDERING_PENUH)
                }
                suhuTinggi && !sudahBerbunyiPanas -> {
                    sudahBerbunyiPanas = true
                    picuAlarm(StatusAlarm.BERDERING_PANAS)
                }
            }
        }

        perbaruiNotifikasiMonitor()
        perbaruiStatusUI()
    }

    private fun tanganiChargerDicabut() {
        sudahBerbunyiPenuh = false
        val sedangPenuhAtauTundaPenuh = statusAlarm == StatusAlarm.BERDERING_PENUH ||
            (statusAlarm == StatusAlarm.DITUNDA && alasanSebelumSnooze == StatusAlarm.BERDERING_PENUH)

        if (pengaturan.autoHentiSaatDicabut) {
            if (sedangPenuhAtauTundaPenuh) {
                hentikanAlarmDanSnooze()
                notifManager.cancel(ID_NOTIF_ALARM)
            }
            // Jika tidak sedang menguji alarm, hentikan layanan otomatis agar hemat RAM & baterai
            if (statusAlarm == StatusAlarm.SIAGA) {
                lepasReceiverBaterai()
                perbaruiStatusUI(berjalan = false)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }
        perbaruiNotifikasiMonitor()
        perbaruiStatusUI()
    }

    private fun picuAlarm(jenis: StatusAlarm) {
        handler.removeCallbacks(runnableSnooze)
        menitSnoozeTersisa = 0
        statusAlarm = jenis
        alasanSebelumSnooze = jenis

        pengendaliAlarm.mulai(pengaturan)
        mulaiForegroundAman(sedangBunyi = true)
        notifManager.notify(ID_NOTIF_ALARM, buatNotifikasiAlarm(jenis))
        perbaruiStatusUI()
    }

    private fun tundaAlarm() {
        if (statusAlarm == StatusAlarm.SIAGA) return
        alasanSebelumSnooze = statusAlarm
        pengendaliAlarm.hentikan()

        val jedaMenit = pengaturan.menitSnooze.coerceIn(1, 15)
        menitSnoozeTersisa = jedaMenit
        statusAlarm = StatusAlarm.DITUNDA

        handler.removeCallbacks(runnableSnooze)
        handler.postDelayed(runnableSnooze, jedaMenit * 60_000L)

        notifManager.notify(ID_NOTIF_ALARM, buatNotifikasiSnooze(jedaMenit))
        perbaruiStatusUI()
    }

    private fun hentikanAlarmDanSnooze() {
        handler.removeCallbacks(runnableSnooze)
        menitSnoozeTersisa = 0
        pengendaliAlarm.hentikan()
        statusAlarm = StatusAlarm.SIAGA
        if (receiverTerdaftar) {
            mulaiForegroundAman(sedangBunyi = false)
        }
    }

    private fun perbaruiStatusUI(berjalan: Boolean = pengaturan.layananAktif || pengendaliAlarm.sedangBerbunyi()) {
        PemantauStatusBaterai.perbarui(
            StatusLayananUI(
                infoBaterai = infoTerakhir,
                statusAlarm = statusAlarm,
                layananBerjalan = berjalan,
                sisaMenitSnooze = menitSnoozeTersisa
            )
        )
    }

    private fun mulaiForegroundAman(sedangBunyi: Boolean) {
        val notifikasi = buatNotifikasiMonitor()
        val tipeFgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (sedangBunyi) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else {
            0
        }

        runCatching {
            ServiceCompat.startForeground(this, ID_NOTIF_MONITOR, notifikasi, tipeFgs)
        }
    }

    private fun perbaruiNotifikasiMonitor() {
        if (!pengaturan.layananAktif && !pengendaliAlarm.sedangBerbunyi()) return
        runCatching {
            notifManager.notify(ID_NOTIF_MONITOR, buatNotifikasiMonitor())
        }
    }

    private fun buatChannelNotifikasi() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val channelMonitor = NotificationChannel(
            CHANNEL_MONITOR,
            getString(R.string.notif_channel_monitor),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
        }

        val channelAlarm = NotificationChannel(
            CHANNEL_ALARM,
            getString(R.string.notif_channel_alarm),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(null, null) // Suara ditangani langsung oleh PengendaliAlarm
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        notifManager.createNotificationChannel(channelMonitor)
        notifManager.createNotificationChannel(channelAlarm)
    }

    private fun buatIntentBukaApp(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQ_BUKA_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buatIntentAksi(aksi: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, BatteryService::class.java).apply { action = aksi }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buatNotifikasiMonitor(): Notification {
        val teksStatus = when (infoTerakhir.statusPengisian) {
            JenisStatusPengisian.MENGISI -> getString(R.string.status_mengisi)
            JenisStatusPengisian.PENUH -> getString(R.string.status_penuh)
            JenisStatusPengisian.TIDAK_MENGISI -> getString(R.string.status_tidak_mengisi)
            JenisStatusPengisian.TIDAK_DIKETAHUI -> getString(R.string.status_tidak_diketahui)
        }

        val labelStatusAlarm = when (statusAlarm) {
            StatusAlarm.BERDERING_PENUH,
            StatusAlarm.BERDERING_PANAS,
            StatusAlarm.BERDERING_TES -> getString(R.string.tombol_stop)
            StatusAlarm.DITUNDA -> getString(R.string.judul_alarm_tunda)
            StatusAlarm.SIAGA -> getString(R.string.badge_layanan_aktif)
        }

        val judul = getString(R.string.notif_judul_monitor, infoTerakhir.persentase, teksStatus)
        val isi = getString(
            R.string.notif_isi_monitor,
            pengaturan.targetPersen,
            infoTerakhir.suhuCelsius,
            labelStatusAlarm
        )

        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_baterai_notif)
            .setContentTitle(judul)
            .setContentText(isi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(buatIntentBukaApp())
            .build()
    }

    private fun buatNotifikasiAlarm(jenis: StatusAlarm): Notification {
        val (judul, isi) = when (jenis) {
            StatusAlarm.BERDERING_PANAS ->
                getString(R.string.judul_alarm_panas) to getString(R.string.pesan_alarm_panas, pengaturan.batasSuhu)
            StatusAlarm.BERDERING_TES ->
                getString(R.string.judul_alarm_tes) to getString(R.string.pesan_alarm_tes)
            else ->
                getString(R.string.judul_alarm_penuh) to getString(R.string.pesan_alarm_penuh)
        }

        val pendingStop = buatIntentAksi(AKSI_STOP_ALARM, REQ_STOP)
        val pendingSnooze = buatIntentAksi(AKSI_SNOOZE_ALARM, REQ_SNOOZE)

        return NotificationCompat.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_baterai_notif)
            .setContentTitle(judul)
            .setContentText(isi)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(buatIntentBukaApp())
            .addAction(0, getString(R.string.aksi_notif_stop), pendingStop)
            .addAction(0, getString(R.string.aksi_notif_snooze, pengaturan.menitSnooze), pendingSnooze)
            .build()
    }

    private fun buatNotifikasiSnooze(jedaMenit: Int): Notification {
        val pendingStop = buatIntentAksi(AKSI_STOP_ALARM, REQ_STOP)

        return NotificationCompat.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_baterai_notif)
            .setContentTitle(getString(R.string.judul_alarm_tunda))
            .setContentText(getString(R.string.pesan_alarm_tunda, jedaMenit))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(buatIntentBukaApp())
            .addAction(0, getString(R.string.aksi_notif_stop), pendingStop)
            .build()
    }

    companion object {
        const val AKSI_MULAI_LAYANAN = "com.example.AKSI_MULAI_LAYANAN"
        const val AKSI_HENTIKAN_LAYANAN = "com.example.AKSI_HENTIKAN_LAYANAN"
        const val AKSI_CAS_DICABUT = "com.example.AKSI_CAS_DICABUT"
        const val AKSI_PERBARUI_PENGATURAN = "com.example.AKSI_PERBARUI_PENGATURAN"
        const val AKSI_STOP_ALARM = "com.example.AKSI_STOP_ALARM"
        const val AKSI_SNOOZE_ALARM = "com.example.AKSI_SNOOZE_ALARM"
        const val AKSI_TES_ALARM = "com.example.AKSI_TES_ALARM"

        private const val CHANNEL_MONITOR = "kanal_monitor_baterai"
        private const val CHANNEL_ALARM = "kanal_alarm_baterai"
        private const val ID_NOTIF_MONITOR = 101
        private const val ID_NOTIF_ALARM = 102

        private const val REQ_BUKA_APP = 10
        private const val REQ_STOP = 11
        private const val REQ_SNOOZE = 12

        /**
         * Helper aman untuk mengirim perintah ke BatteryService pada semua versi Android.
         */
        fun kirimPerintah(context: Context, aksi: String) {
            val intent = Intent(context, BatteryService::class.java).apply { action = aksi }
            val aksiHenti = aksi == AKSI_STOP_ALARM ||
                aksi == AKSI_SNOOZE_ALARM ||
                aksi == AKSI_HENTIKAN_LAYANAN ||
                aksi == AKSI_CAS_DICABUT
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !aksiHenti) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
