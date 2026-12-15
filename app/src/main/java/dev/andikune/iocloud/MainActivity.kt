package dev.andikune.iocloud

import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.CrashLogStore
import dev.andikune.iocloud.data.backup.AutoBackupDatabase
import dev.andikune.iocloud.data.backup.AutoBackupForegroundService
import dev.andikune.iocloud.data.backup.AutoBackupScheduler
import dev.andikune.iocloud.data.telegram.TelegramConnectionService
import androidx.activity.enableEdgeToEdge
import dev.andikune.iocloud.ui.components.DeveloperSelectableText
import dev.andikune.iocloud.ui.IoCloudApp
import dev.andikune.iocloud.ui.theme.IoCloudTheme
import androidx.media3.common.util.UnstableApi
class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_STOP_APP_AND_BACKGROUND_SERVICE =
            "dev.andikune.iocloud.action.STOP_APP_AND_BACKGROUND_SERVICE"
    }

    private val legacyStoragePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleStopAppAction(intent)
    }

    private fun handleStopAppAction(intent: android.content.Intent?): Boolean {
        if (intent?.action != ACTION_STOP_APP_AND_BACKGROUND_SERVICE) return false
        TelegramConnectionService.stop(applicationContext)
        finishAndRemoveTask()
        Process.killProcess(Process.myPid())
        return true
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleStopAppAction(intent)) return
        CrashLogStore.install(applicationContext)
        val autoBackupDatabase = AutoBackupDatabase(applicationContext)
        try {
            val backupSettings = autoBackupDatabase.settings()
            if (backupSettings.enabled && !backupSettings.stoppedByUser) {
                AutoBackupScheduler.schedule(applicationContext)
                AutoBackupScheduler.scanNow(applicationContext)
                AutoBackupForegroundService.start(applicationContext, "Memindai galeri iOGaleri…", 0)
            }
        } finally {
            autoBackupDatabase.close()
        }
        var pendingCrashLog by mutableStateOf(CrashLogStore.loadLatest(applicationContext))
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            val permissions = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (permissions.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
                legacyStoragePermission.launch(permissions)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            IoCloudTheme {
                IoCloudApp()
                pendingCrashLog?.let { crashLog ->
                    val context = LocalContext.current
                    AlertDialog(
                        onDismissRequest = { /* Keep the saved log when dialog is dismissed. */ },
                        title = { Text("iOCLOUD mengalami crash") },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text("Log crash terakhir tersimpan. Salin sebelum menghapus jika masih diperlukan.")
                                DeveloperSelectableText(
                                    text = crashLog,
                                    enabled = true,
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                                    style = TextStyle(fontFamily = FontFamily.Monospace)
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("iOCLOUD crash log", crashLog))
                            }) { Text("Salin cepat") }
                        },
                        dismissButton = {
                            Column {
                                TextButton(onClick = {
                                    if (CrashLogStore.delete(context)) pendingCrashLog = null
                                }) { Text("Hapus") }
                                TextButton(onClick = { pendingCrashLog = null }) { Text("Kembali") }
                            }
                        }
                    )
                }
            }
        }
    }
}
