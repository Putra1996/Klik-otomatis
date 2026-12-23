package id.klikotomatis

import android.content.Context
import android.os.Build

object DeviceInfo {
    fun describe(context: Context): String {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        return "Klik Otomatis $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    }
}
