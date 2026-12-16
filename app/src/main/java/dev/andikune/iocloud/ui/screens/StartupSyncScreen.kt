package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.clayBackdrop
import dev.andikune.iocloud.ui.components.claySurface

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun StartupSyncScreen(
    state: TelegramEngine.State,
    onRetry: () -> Unit
) {
    val profileBitmap = remember(state.profilePhotoPath) {
        state.profilePhotoPath?.let { path -> runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
    }
    val activeStep = when {
        state.stage != TelegramEngine.AuthStage.READY -> 0
        !state.networkConnected -> 1
        !state.channelConnected -> 2
        !state.initialFileSyncComplete -> 3
        else -> 4
    }
    // Startup is ready after the latest 100 messages are indexed. Older history
    // continues in the foreground service without keeping this blocking screen open.
    val allComplete = state.stage == TelegramEngine.AuthStage.READY &&
        state.networkConnected && state.channelConnected && state.initialFileSyncComplete
    val transition = rememberInfiniteTransition(label = "sync-spinner")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "rotation"
    )

    Box(
        modifier = Modifier.fillMaxSize().clayBackdrop(Color(0xFFE8DEFF)).padding(horizontal = 24.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Menyiapkan iOCLOUD", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(8.dp))
            Text("Memastikan akun dan seluruh file siap digunakan", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(34.dp))

            SyncStage(
                title = state.accountName.ifBlank { "Akun Telegram" },
                subtitle = if (state.stage == TelegramEngine.AuthStage.READY) "Akun berhasil terhubung" else "Menghubungkan akun…",
                active = activeStep == 0,
                complete = state.stage == TelegramEngine.AuthStage.READY,
                rotation = rotation,
                icon = {
                    if (profileBitmap != null) {
                        Image(profileBitmap, contentDescription = "Foto profil Telegram", modifier = Modifier.size(58.dp).background(MaterialTheme.colorScheme.surface, CircleShape))
                    } else {
                        Box(Modifier.size(58.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                            Text(state.accountName.firstOrNull()?.uppercase() ?: "P", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            )
            SyncStage(
                title = "Koneksi jaringan Telegram",
                subtitle = if (state.networkConnected) "Koneksi TDLib aktif dan terverifikasi" else state.networkMessage.ifBlank { "Menunggu koneksi Telegram pulih…" },
                active = activeStep == 1,
                complete = state.networkConnected,
                rotation = rotation,
                icon = { Icon(Icons.Outlined.Wifi, contentDescription = "Jaringan Telegram", modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary) }
            )
            SyncStage(
                title = "Channel iOCLOUD",
                subtitle = if (state.channelConnected) "Channel berhasil terhubung" else state.channelMessage.ifBlank { "Menyinkronkan channel…" },
                active = activeStep == 2,
                complete = state.networkConnected && state.channelConnected,
                rotation = rotation,
                icon = { Icon(Icons.Outlined.Cloud, contentDescription = "Channel", modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary) }
            )
            SyncStage(
                title = "File iOCLOUD",
                subtitle = when {
                    state.isBackgroundHistorySync -> "Mesin sinkron aktif dan run up"
                    state.initialFileSyncComplete -> "Sinkronisasi awal selesai"
                    state.isSyncingFiles -> "Mesin mencoba sinkronisasi"
                    else -> "Mesin mencoba sinkronisasi"
                },
                active = activeStep == 3,
                complete = state.networkConnected && state.initialFileSyncComplete,
                rotation = rotation,
                icon = { Icon(Icons.Outlined.Folder, contentDescription = "File", modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary) }
            )

            AnimatedVisibility(visible = allComplete) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 26.dp)) {
                    Box(Modifier.size(86.dp).background(Color(0xFF7DD4A8), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, contentDescription = "Selesai", tint = Color(0xFFFFFFFF), modifier = Modifier.size(60.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(if (state.isBackgroundHistorySync) "Sinkronisasi awal siap digunakan" else "Sinkronisasi keseluruhan berhasil", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                }
            }

            if (state.stage == TelegramEngine.AuthStage.ERROR || (state.stage == TelegramEngine.AuthStage.READY && !state.channelConnected && !state.isBusy)) {
                Spacer(Modifier.height(18.dp))
                Text(state.message.ifBlank { state.channelMessage }, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Button(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick = onRetry, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Text(" Coba hubungkan kembali")
                }
            }
        }
    }
}

@Composable
private fun SyncStage(
    title: String,
    subtitle: String,
    active: Boolean,
    complete: Boolean,
    rotation: Float,
    icon: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.size(62.dp).offset(x = if (complete) (-5).dp else 0.dp).alpha(if (active || complete) 1f else 0.28f).claySurface(Color(0xFFB8A6FF), CircleShape, 11.dp),
                shape = CircleShape,
                color = Color.Transparent,
                shadowElevation = 0.dp
            ) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
            if (active && !complete) {
                CircularProgressIndicator(
                    progress = 0.78f,
                    modifier = Modifier.size(72.dp).rotate(rotation),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (complete) {
                Box(Modifier.align(Alignment.BottomEnd).size(23.dp).background(Color(0xFF9EC9F0), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, contentDescription = "Berhasil", tint = Color(0xFFFFFFFF), modifier = Modifier.size(16.dp))
                }
            }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
            Text(subtitle, fontSize = 12.sp, color = if (complete) Color(0xFF7DD4A8) else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
