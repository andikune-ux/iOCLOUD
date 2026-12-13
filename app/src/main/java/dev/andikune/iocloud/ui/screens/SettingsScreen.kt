package dev.andikune.iocloud.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.security.TelegramCredentialsStore
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val store = remember { TelegramCredentialsStore(context) }
    val telegramState by TelegramEngine.state.collectAsState()
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf(
            runCatching {
                if (store.load() != null) "Kredensial Telegram tersimpan aman di perangkat."
                else "Masukkan API ID dan API Hash untuk menyiapkan koneksi."
            }.getOrElse { it.message ?: "Kredensial tersimpan tidak dapat dibuka." }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("Pengaturan", style = MaterialTheme.typography.headlineMedium)
        Card(shape = RoundedCornerShape(20.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Akun Telegram", style = MaterialTheme.typography.titleMedium)
                Text(
                    "iOCLOUD memakai Telegram Saved Messages sebagai penyimpanan pribadi. Tidak ada fitur chat, grup, atau kontak di aplikasi ini.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = apiId,
                    onValueChange = { apiId = it.filter(Char::isDigit) },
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
                            "Kredensial berhasil disimpan secara terenkripsi di perangkat."
                        }.getOrElse { it.message ?: "Gagal menyimpan kredensial." }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = apiId.isNotBlank() && apiHash.length == 32
                ) {
                    Text("Simpan kredensial")
                }
                Button(
                    onClick = { TelegramEngine.connect(context) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !telegramState.isBusy &&
                        telegramState.stage != TelegramEngine.AuthStage.READY
                ) {
                    Text(if (telegramState.stage == TelegramEngine.AuthStage.INITIALIZING) "Menghubungkan…" else "Hubungkan Telegram")
                }

                if (telegramState.stage == TelegramEngine.AuthStage.WAITING_PHONE) {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Nomor telepon (+62…)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    Button(
                        onClick = {
                            runCatching { TelegramEngine.submitPhoneNumber(phone) }
                                .onFailure { status = it.message ?: "Nomor telepon tidak valid." }
                            phone = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = phone.isNotBlank() && !telegramState.isBusy
                    ) { Text("Kirim kode verifikasi") }
                }

                if (telegramState.stage == TelegramEngine.AuthStage.WAITING_CODE) {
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
                        modifier = Modifier.fillMaxWidth(),
                        enabled = code.length >= 3 && !telegramState.isBusy
                    ) { Text("Verifikasi kode") }
                }

                if (telegramState.stage == TelegramEngine.AuthStage.WAITING_PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Kata sandi 2FA Telegram") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Button(
                        onClick = {
                            runCatching { TelegramEngine.submitPassword(password) }
                                .onFailure { status = it.message ?: "Kata sandi tidak valid." }
                            password = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = password.isNotBlank() && !telegramState.isBusy
                    ) { Text("Verifikasi 2FA") }
                }

                Text(
                    if (telegramState.stage == TelegramEngine.AuthStage.READY) {
                        "Terhubung sebagai ${telegramState.accountName.ifBlank { "Akun Telegram" }}"
                    } else {
                        telegramState.message
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (telegramState.stage == TelegramEngine.AuthStage.ERROR)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Keamanan", style = MaterialTheme.typography.titleMedium)
                Text(
                    "API Hash dan kunci database TDLib dienkripsi dengan Android Keystore. Nomor telepon, OTP, dan kata sandi 2FA hanya digunakan saat login dan tidak disimpan. Tidak ada Firebase atau server eksternal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text("iOCLOUD 0.1.1 · Telegram Engine", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
