package app.tvguard.device

import android.content.Context
import android.os.Build
import android.provider.Settings

data class DeviceDetails(
    val maker: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val securityPatch: String,
    val buildId: String,
    val buildType: String,
    val board: String,
    val cpuTypes: List<String>,
    val isAdbEnabled: Boolean,
) {
    companion object {
        fun read(context: Context) = DeviceDetails(
            maker = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            buildId = Build.ID,
            buildType = Build.TYPE,
            board = Build.BOARD,
            cpuTypes = Build.SUPPORTED_ABIS.toList(),
            isAdbEnabled = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0,
        )
    }
}
