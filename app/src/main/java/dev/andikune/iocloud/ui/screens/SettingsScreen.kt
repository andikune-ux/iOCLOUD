package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.clayBackdrop
import dev.andikune.iocloud.ui.components.claySurface

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.andikune.iocloud.data.backup.AutoBackupDatabase
import dev.andikune.iocloud.data.backup.AutoBackupQueueScheduler
import dev.andikune.iocloud.data.backup.AutoBackupScheduler
import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer
import dev.andikune.iocloud.ui.components.DeveloperSelectableText
import androidx.compose.material3.Switch

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import android.graphics.BitmapFactory
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.security.TelegramCredentialsStore
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun SettingsScreen(developerModeEnabled: Boolean, onDeveloperModeChanged: (Boolean) -> Unit, onShowToast: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { TelegramCredentialsStore(context) }
    val telegramState by TelegramEngine.state.collectAsState()
    var autoBackupSettings by remember { mutableStateOf(AutoBackupDatabase.Settings()) }
    var autoBackupCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var autoBackupCurrent by remember { mutableStateOf<AutoBackupDatabase.Record?>(null) }
    var autoBackupFailedRecords by remember { mutableStateOf<List<AutoBackupDatabase.Record>>(emptyList()) }
    var autoBackupMessage by remember { mutableStateOf("") }

    fun persistAutoBackupSettings(next: AutoBackupDatabase.Settings) {
        val database = AutoBackupDatabase(context)
        try {
            database.saveSettings(next)
            autoBackupCounts = database.counts()
            autoBackupFailedRecords = database.recordsWithStatus(AutoBackupDatabase.STATUS_FAILED)
        } finally {
            database.close()
        }
        autoBackupSettings = next
    }

    val autoBackupPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasFullGalleryPermission(context)) {
            persistAutoBackupSettings(autoBackupSettings.copy(enabled = true, stoppedByUser = false))
            AutoBackupScheduler.schedule(context)
            AutoBackupScheduler.scanNow(context)
            autoBackupMessage = "Pencadangan dimulai setelah pemindaian galeri selesai."
        } else {
            autoBackupMessage = "Izin semua foto dan video diperlukan. Pencadangan belum dimulai."
        }
    }

    var hasSavedCredentials by remember { mutableStateOf(false) }
    var showApiEditor by remember { mutableStateOf(false) }
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var showLogoutConfirmation by remember { mutableStateOf(false) }
    val profileBitmap = remember(telegramState.profilePhotoPath) {
        telegramState.profilePhotoPath?.let { path -> BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }

    LaunchedEffect(context) {
        val backupDatabase = AutoBackupDatabase(context)
        try {
            autoBackupSettings = backupDatabase.settings()
            autoBackupCounts = backupDatabase.counts()
            autoBackupFailedRecords = backupDatabase.recordsWithStatus(AutoBackupDatabase.STATUS_FAILED)
            if (autoBackupSettings.enabled && !autoBackupSettings.stoppedByUser) {
                AutoBackupScheduler.schedule(context)
                AutoBackupScheduler.scanNow(context)
            }
        } finally {
            backupDatabase.close()
        }
        val saved = runCatching { store.load() }.getOrNull()
        hasSavedCredentials = saved != null
        if (saved != null) {
            TelegramEngine.connect(context)
        } else if (telegramState.stage == TelegramEngine.AuthStage.ERROR) {
            status = telegramState.message
        }
    }

    LaunchedEffect(telegramState.transferHistory.map { listOf(it.id, it.status, it.progress) }) {
        val database = AutoBackupDatabase(context)
        try {
            autoBackupCounts = database.counts()
            autoBackupSettings = database.settings()
            autoBackupFailedRecords = database.recordsWithStatus(AutoBackupDatabase.STATUS_FAILED)
            autoBackupCurrent = database.recordsWithStatus(AutoBackupDatabase.STATUS_UPLOADING).firstOrNull()
                ?: database.recordsWithStatus(AutoBackupDatabase.STATUS_PREPARING).firstOrNull()
                ?: database.recordsWithStatus(AutoBackupDatabase.STATUS_WAITING).firstOrNull()
        } finally {
            database.close()
        }
    }

    if (showLogoutConfirmation) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmation = false },
            title = { Text("Logout akun Telegram?") },
            text = {
                DeveloperSelectableText(
                    text = "Sesi akun ini akan benar-benar diakhiri dari iOCLOUD. File yang sudah tersimpan di channel Telegram tetap berada di akun Telegram. Untuk memakai akun lain, hubungkan kembali setelah logout selesai.",
                    enabled = developerModeEnabled,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), 
                    onClick = {
                        showLogoutConfirmation = false
                        TelegramEngine.logout()
                    }
                ) { Text("Logout") }
            },
            dismissButton = {
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick = { showLogoutConfirmation = false }) { Text("Batal") }
            }
        )
    }

    DeveloperSelectionContainer(enabled = developerModeEnabled) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clayBackdrop(androidx.compose.ui.graphics.Color(0xFFBFA0EE))
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text("Pengaturan", style = MaterialTheme.typography.headlineMedium)

            Card(modifier = Modifier.claySurface(Color(0xFFFFD6E7), RoundedCornerShape(30.dp)), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (telegramState.stage != TelegramEngine.AuthStage.READY) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Integrasi Telegram", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (telegramState.stage != TelegramEngine.AuthStage.READY) {
                        Text(
                            "Channel Telegram bernama persis iOCLOUD menjadi satu-satunya ruang penyimpanan file. iOCLOUD tidak membaca media dari chat, grup, bot, atau channel Telegram lainnya.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    when (telegramState.stage) {
                        TelegramEngine.AuthStage.READY -> {
                            val profileStatusColor = when {
                                !telegramState.networkConnected -> Color(0xFFE04444)
                                !telegramState.channelConnected || telegramState.isSyncingFiles ||
                                    !telegramState.initialFileSyncComplete -> Color(0xFFE0A32E)
                                else -> Color(0xFF2EAD65)
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().claySurface(Color(0xFFFFD6E7), RoundedCornerShape(20.dp), 9.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = Color.Transparent,
                                shadowElevation = 0.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (profileBitmap != null) {
                                            Image(
                                                bitmap = profileBitmap,
                                                contentDescription = "Foto profil akun Telegram",
                                                modifier = Modifier.size(48.dp).clip(CircleShape)
                                            )
                                        } else {
                                            Icon(
                                                Icons.Outlined.AccountCircle,
                                                contentDescription = "Foto profil belum tersedia",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(48.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .offset(x = (-1).dp, y = (-1).dp)
                                                .size(13.dp)
                                                .background(profileStatusColor, CircleShape)
                                                .border(2.dp, MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            telegramState.accountName.ifBlank { "Akun Telegram" },
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            telegramState.channelMessage,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 8.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), 
                                        onClick = { showLogoutConfirmation = true },
                                        enabled = !telegramState.isBusy
                                    ) {
                                        Icon(
                                            Icons.Filled.ExitToApp,
                                            contentDescription = "Logout akun Telegram",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        TelegramEngine.AuthStage.INITIALIZING -> {
                            AuthProgress(telegramState.message.ifBlank { "Memulihkan sesi Telegram…" })
                        }

                        TelegramEngine.AuthStage.WAITING_PHONE -> {
                            AuthStep(
                                title = "Hubungkan akun Telegram",
                                description = "Masukkan nomor telepon Telegram dengan kode negara, misalnya +62.",
                                step = "Langkah 1 dari 3"
                            ) {
                                OutlinedTextField(
                                    value = phone,
                                    onValueChange = { phone = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Nomor telepon") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                                )
                                Button(
                                    onClick = {
                                        runCatching { TelegramEngine.submitPhoneNumber(phone) }
                                            .onFailure { status = it.message ?: "Nomor telepon tidak valid." }
                                        phone = ""
                                    },
                                    modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)).fillMaxWidth(),
                                    enabled = phone.isNotBlank() && !telegramState.isBusy
                                , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Kirim kode verifikasi") }
                            }
                        }

                        TelegramEngine.AuthStage.WAITING_CODE -> {
                            AuthStep(
                                title = "Verifikasi akun",
                                description = "Masukkan kode login yang dikirim oleh Telegram.",
                                step = "Langkah 2 dari 3"
                            ) {
                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { code = it.filter(Char::isDigit).take(10) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Kode verifikasi") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )
                                Button(
                                    onClick = {
                                        runCatching { TelegramEngine.submitCode(code) }
                                            .onFailure { status = it.message ?: "Kode tidak valid." }
                                        code = ""
                                    },
                                    modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)).fillMaxWidth(),
                                    enabled = code.length >= 3 && !telegramState.isBusy
                                , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Verifikasi kode") }
                            }
                        }

                        TelegramEngine.AuthStage.WAITING_PASSWORD -> {
                            AuthStep(
                                title = "Verifikasi dua langkah",
                                description = "Akun Telegram meminta password verifikasi dua langkah (2FA).",
                                step = "Langkah 3 dari 3"
                            ) {
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Password 2FA") },
                                    visualTransformation = PasswordVisualTransformation()
                                )
                                Button(
                                    onClick = {
                                        runCatching { TelegramEngine.submitPassword(password) }
                                            .onFailure { status = it.message ?: "Password 2FA tidak valid." }
                                        password = ""
                                    },
                                    modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)).fillMaxWidth(),
                                    enabled = password.isNotBlank() && !telegramState.isBusy
                                , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Verifikasi dan hubungkan") }
                            }
                        }

                        else -> {
                            if (hasSavedCredentials && !showApiEditor) {
                                Text(
                                    if (telegramState.stage == TelegramEngine.AuthStage.ERROR)
                                        "Koneksi belum aktif. Konfigurasi API tetap tersimpan aman di perangkat."
                                    else
                                        "Konfigurasi Telegram sudah tersimpan aman di perangkat.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { TelegramEngine.connect(context) },
                                    modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)).fillMaxWidth(),
                                    enabled = !telegramState.isBusy
                                , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Hubungkan kembali") }
                                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)), 
                                    onClick = {
                                        val saved = runCatching { store.load() }.getOrNull()
                                        apiId = saved?.apiId.orEmpty()
                                        apiHash = saved?.apiHash.orEmpty()
                                        showApiEditor = true
                                    }
                                ) { Text("Ubah API ID / API Hash") }
                            } else {
                                Text(
                                    "Masukkan kredensial aplikasi Telegram satu kali. Setelah tersimpan, iOCLOUD akan menggunakannya otomatis.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = apiId,
                                    onValueChange = { apiId = it.filter(Char::isDigit).take(20) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("API ID") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )
                                OutlinedTextField(
                                    value = apiHash,
                                    onValueChange = { apiHash = it.filter { char -> char.isLetterOrDigit() }.take(32) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("API Hash") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                                )
                                Button(
                                    onClick = {
                                        status = runCatching {
                                            store.save(apiId.trim(), apiHash.trim())
                                            hasSavedCredentials = true
                                            showApiEditor = false
                                            TelegramEngine.connect(context)
                                            "Konfigurasi tersimpan. Memulai koneksi Telegram…"
                                        }.getOrElse { it.message ?: "Gagal menyimpan kredensial." }
                                    },
                                    modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)).fillMaxWidth(),
                                    enabled = apiId.isNotBlank() && apiHash.length == 32
                                , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Simpan dan lanjutkan") }
                                if (hasSavedCredentials) {
                                    TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)), onClick = { showApiEditor = false }) { Text("Batal") }
                                }
                            }
                        }
                    }

                    if (telegramState.stage == TelegramEngine.AuthStage.ERROR ||
                        (telegramState.stage in setOf(
                            TelegramEngine.AuthStage.WAITING_PHONE,
                            TelegramEngine.AuthStage.WAITING_CODE,
                            TelegramEngine.AuthStage.WAITING_PASSWORD
                        ) && telegramState.message.startsWith("Telegram ("))
                    ) {
                        Text(
                            telegramState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (status.isNotBlank()) {
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }


            Card(modifier = Modifier.claySurface(Color(0xFF9EC9F0), RoundedCornerShape(30.dp)), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Cadangkan dengan", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto Backup iOGaleri", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Cadangkan foto dan video ke channel Telegram iOCLOUD.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoBackupSettings.enabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    val permissions = requiredGalleryPermissions()
                                    if (hasFullGalleryPermission(context)) {
                                        persistAutoBackupSettings(autoBackupSettings.copy(enabled = true, stoppedByUser = false))
                                        AutoBackupScheduler.schedule(context)
                                        AutoBackupScheduler.scanNow(context)
                                        autoBackupMessage = "Pemindaian galeri dimulai."
                                    } else {
                                        autoBackupPermissionLauncher.launch(permissions)
                                    }
                                } else {
                                    persistAutoBackupSettings(autoBackupSettings.copy(enabled = false, stoppedByUser = false))
                                    AutoBackupScheduler.cancel(context)
                                    autoBackupMessage = "Auto Backup akan berhenti setelah item yang sedang diunggah selesai."
                                }
                            }
                        )
                    }
                    androidx.compose.material3.HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Cadangkan dengan semua jaringan", style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (autoBackupSettings.allNetworks) "Wi-Fi dan data seluler" else "Wi-Fi saja",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoBackupSettings.allNetworks,
                            enabled = autoBackupSettings.enabled,
                            onCheckedChange = { allNetworks ->
                                persistAutoBackupSettings(autoBackupSettings.copy(allNetworks = allNetworks))
                                AutoBackupQueueScheduler.enqueue(context)
                            }
                        )
                    }
                    Text("Kualitas foto dan video", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), 
                            enabled = autoBackupSettings.enabled,
                            onClick = {
                                persistAutoBackupSettings(autoBackupSettings.copy(quality = AutoBackupDatabase.QUALITY_ORIGINAL))
                                AutoBackupQueueScheduler.enqueue(context)
                            }
                        ) { Text(if (autoBackupSettings.quality == AutoBackupDatabase.QUALITY_ORIGINAL) "✓ Asli" else "Asli") }
                        TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), 
                            enabled = autoBackupSettings.enabled,
                            onClick = {
                                persistAutoBackupSettings(autoBackupSettings.copy(quality = AutoBackupDatabase.QUALITY_MEDIUM))
                                AutoBackupQueueScheduler.enqueue(context)
                            }
                        ) { Text(if (autoBackupSettings.quality == AutoBackupDatabase.QUALITY_MEDIUM) "✓ Kompresi sedang" else "Kompresi sedang") }
                    }
                    val pendingCount = (autoBackupCounts[AutoBackupDatabase.STATUS_PENDING] ?: 0) +
                        (autoBackupCounts[AutoBackupDatabase.STATUS_WAITING] ?: 0) +
                        (autoBackupCounts[AutoBackupDatabase.STATUS_PREPARING] ?: 0) +
                        (autoBackupCounts[AutoBackupDatabase.STATUS_UPLOADING] ?: 0)
                    val completedCount = autoBackupCounts[AutoBackupDatabase.STATUS_COMPLETED] ?: 0
                    val failedCount = autoBackupCounts[AutoBackupDatabase.STATUS_FAILED] ?: 0
                    val currentTransfer = autoBackupCurrent?.transferHistoryId?.let { id ->
                        telegramState.transferHistory.firstOrNull { it.id == id }
                    }
                    Text(
                        "Status: " + when {
                            autoBackupSettings.stoppedByUser -> "Dihentikan manual"
                            !autoBackupSettings.enabled -> "Tidak aktif"
                            autoBackupCurrent?.status == AutoBackupDatabase.STATUS_UPLOADING -> "Mengunggah"
                            autoBackupCurrent?.status == AutoBackupDatabase.STATUS_PREPARING -> "Menyiapkan media"
                            autoBackupCurrent?.status == AutoBackupDatabase.STATUS_WAITING &&
                                TelegramEngine.activeManualTransferCount() > 0 -> "Menunggu transfer manual"
                            pendingCount > 0 -> "Menunggu antrean"
                            else -> "Aktif · menunggu media baru"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (autoBackupCurrent != null) {
                        Text(
                            (if (autoBackupCurrent?.sourceId?.startsWith("video:") == true) "Video" else "Foto") +
                                " · " + (currentTransfer?.fileName ?: if (TelegramEngine.activeManualTransferCount() > 0) "Menunggu transfer manual" else "Menyiapkan file") +
                                if (currentTransfer != null) " · ${currentTransfer.progress}%" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "Menunggu: $pendingCount · Berhasil: $completedCount · Gagal: $failedCount · Transfer manual: ${TelegramEngine.activeManualTransferCount()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (autoBackupFailedRecords.isNotEmpty()) {
                        androidx.compose.material3.HorizontalDivider()
                        Text("Media gagal", style = MaterialTheme.typography.titleSmall)
                        autoBackupFailedRecords.forEach { failedRecord ->
                            val mediaType = if (failedRecord.sourceId.startsWith("video:")) "Video" else "Foto"
                            val mediaId = failedRecord.sourceId.substringAfter(':', failedRecord.sourceId)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "$mediaType · ID $mediaId",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "Gagal setelah 3 percobaan otomatis",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), 
                                    enabled = autoBackupSettings.enabled && !autoBackupSettings.stoppedByUser,
                                    onClick = {
                                        val database = AutoBackupDatabase(context)
                                        val retried = try {
                                            val changed = database.retryFailed(failedRecord.sourceId)
                                            autoBackupCounts = database.counts()
                                            autoBackupFailedRecords = database.recordsWithStatus(AutoBackupDatabase.STATUS_FAILED)
                                            changed
                                        } finally {
                                            database.close()
                                        }
                                        if (retried) {
                                            AutoBackupQueueScheduler.enqueue(context)
                                            autoBackupMessage = "Percobaan ulang dimasukkan untuk $mediaType ID $mediaId."
                                        }
                                    }
                                ) { Text("Coba ulang") }
                            }
                        }
                        if (!autoBackupSettings.enabled || autoBackupSettings.stoppedByUser) {
                            Text(
                                "Aktifkan atau lanjutkan Auto Backup untuk mencoba ulang media yang gagal.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (autoBackupSettings.stoppedByUser) {
                        Text("Dihentikan manual. Tidak akan berjalan kembali sebelum dilanjutkan secara manual.", style = MaterialTheme.typography.bodySmall)
                        TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), 
                            onClick = {
                                val resumed = autoBackupSettings.copy(enabled = true, stoppedByUser = false)
                                persistAutoBackupSettings(resumed)
                                AutoBackupScheduler.schedule(context)
                                AutoBackupScheduler.scanNow(context)
                                autoBackupMessage = "Auto Backup dilanjutkan. Galeri akan dipindai kembali."
                            }
                        ) { Text("Lanjutkan Auto Backup") }
                    }
                    if (autoBackupMessage.isNotBlank()) {
                        Text(autoBackupMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Card(modifier = Modifier.claySurface(Color(0xFFF5D77A), RoundedCornerShape(28.dp)), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Mode Developer", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = developerModeEnabled,
                        onCheckedChange = onDeveloperModeChanged
                    )
                }
            }

            AppUpdateSection()

            Card(modifier = Modifier.claySurface(Color(0xFFB8A6FF), RoundedCornerShape(28.dp)), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Keamanan akun", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "API ID, API Hash, dan kunci database TDLib dienkripsi dengan Android Keystore. Nomor telepon, kode OTP, dan password 2FA hanya digunakan saat login dan tidak disimpan.",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 6.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text("iOCLOUD · Integrasi Telegram", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


private fun requiredGalleryPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasFullGalleryPermission(context: android.content.Context): Boolean {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= 33) {
        granted(Manifest.permission.READ_MEDIA_IMAGES) &&
            granted(Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

@Composable
private fun AuthProgress(message: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AuthStep(
    title: String,
    description: String,
    step: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().claySurface(Color(0xFFB8A6FF), RoundedCornerShape(22.dp), 8.dp),
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(step, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
