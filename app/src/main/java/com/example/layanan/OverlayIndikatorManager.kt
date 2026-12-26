package com.example.layanan

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.model.GayaIndikatorMelayang
import com.example.model.InfoBaterai
import com.example.model.PengaturanAlarm
import java.util.Locale

/**
 * Pengelola indikator melayang opsional ala Dynamic Island (kapsul tipis / garis tepi layar saat dicas).
 * Hanya tampil apabila pengguna mengaktifkan fitur dan memberikan izin SYSTEM_ALERT_WINDOW.
 */
class OverlayIndikatorManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootOverlay: View? = null
    private var gayaTerpasang: GayaIndikatorMelayang? = null
    private var teksKapsul: TextView? = null
    private var titikAksen: View? = null

    fun perbarui(info: InfoBaterai, pengaturan: PengaturanAlarm) {
        val bolehOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(appContext)
        val harusTampil = pengaturan.indikatorMelayangAktif && info.sedangMengisi && bolehOverlay

        if (!harusTampil) {
            sembunyikan()
            return
        }

        if (rootOverlay == null || gayaTerpasang != pengaturan.gayaIndikatorMelayang) {
            sembunyikan()
            pasang(pengaturan)
        }

        val warnaAksen = pengaturan.warnaAksen.hexUtama
        if (pengaturan.gayaIndikatorMelayang == GayaIndikatorMelayang.KAPSUL) {
            val wattStr = if (info.dayaWatt > 0.2f) {
                " • ${String.format(Locale.US, "%.1f", info.dayaWatt)}W"
            } else {
                ""
            }
            teksKapsul?.text = "${info.persentase}% • ${String.format(Locale.US, "%.1f", info.suhuCelsius)}°C$wattStr"
            titikAksen?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(warnaAksen)
            }
        } else {
            rootOverlay?.setBackgroundColor(warnaAksen)
        }
    }

    fun sembunyikan() {
        rootOverlay?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootOverlay = null
        teksKapsul = null
        titikAksen = null
        gayaTerpasang = null
    }

    private fun pasang(pengaturan: PengaturanAlarm) {
        val tipeWindow = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flagWindow = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        val gaya = pengaturan.gayaIndikatorMelayang
        val viewBaru: View
        val params: WindowManager.LayoutParams

        if (gaya == GayaIndikatorMelayang.KAPSUL) {
            val dp12 = dp(12)
            val dp6 = dp(6)
            val dp8 = dp(8)

            val kapsul = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp12, dp6, dp12, dp6)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(0xDD101715.toInt())
                    setStroke(dp(1), 0x55FFFFFF)
                }
            }

            val dot = View(appContext).apply {
                layoutParams = LinearLayout.LayoutParams(dp8, dp8).apply {
                    marginEnd = dp8
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(pengaturan.warnaAksen.hexUtama)
                }
            }

            val label = TextView(appContext).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                paint.isFakeBoldText = true
            }

            kapsul.addView(dot)
            kapsul.addView(label)

            teksKapsul = label
            titikAksen = dot
            viewBaru = kapsul

            params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                tipeWindow,
                flagWindow,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(10)
            }
        } else {
            val garis = View(appContext).apply {
                setBackgroundColor(pengaturan.warnaAksen.hexUtama)
            }
            viewBaru = garis
            params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dp(3),
                tipeWindow,
                flagWindow,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP
            }
        }

        runCatching {
            windowManager.addView(viewBaru, params)
            rootOverlay = viewBaru
            gayaTerpasang = gaya
        }
    }

    private fun dp(nilai: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            nilai.toFloat(),
            appContext.resources.displayMetrics
        ).toInt()
    }
}
