package id.klikotomatis

import android.content.Context
import android.os.Build
import java.io.File
import java.security.MessageDigest

object DeviceInfo {
    /** Misalnya "1.1.0 (102)". */
    fun version(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        return "${info.versionName} ($code)"
    }

    /** SHA-256 berkas APK yang terpasang, sama dengan hash berkas yang diunduh. */
    fun apkHash(context: Context): String {
        val digest = MessageDigest.getInstance("SHA-256")
        File(context.applicationInfo.sourceDir).inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun describe(context: Context): String =
        "Klik Otomatis ${version(context)}, APK ${apkHash(context).take(12)}\n" +
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
}
