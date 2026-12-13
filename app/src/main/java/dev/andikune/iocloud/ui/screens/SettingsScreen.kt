package dev.andikune.iocloud.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.security.TelegramCredentialsStore

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val store = remember { TelegramCredentialsStore(context) }
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf(
            runCatching { if (store.load() != null) "Kredensial Telegram tersimpan aman di perangkat." else "Masukkan API ID dan API Hash untuk menyiapkan koneksi." }
                .getOrElse { it.message ?: "Kredensial tersimpan tidak dapat dibuka." }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("Pengaturan", style = MaterialTheme.typography.headlineSmall)
        Card(shape = RoundedCornerShape(20.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Akun Telegram", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Siapkan kredensial API Telegram. Login nomor telepon dan kode verifikasi akan menjadi langkah berikutnya.",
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
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Keamanan", style = MaterialTheme.typography.titleMedium)
                Text(
                    "API Hash dienkripsi dengan Android Keystore. Nomor telepon, kode OTP, dan kata sandi 2FA tidak disimpan oleh pengaturan ini. Tidak ada Firebase atau server eksternal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text("iOCLOUD 0.1.1 · Persiapan akun Telegram", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
