# Aturan ProGuard / R8 untuk Alarm Baterai Penuh
# Mempertahankan komponen utama Android agar aman saat isMinifyEnabled = true

-keep class com.example.MainActivity { *; }
-keep class com.example.layanan.BatteryService { *; }
-keep class com.example.layanan.BootReceiver { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
