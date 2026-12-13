package dev.andikune.iocloud.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.update.UpdateDownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

private data class UpdateRelease(val build:Int,val abi:String,val url:String,val hash:String,val size:Long,val name:String,val notes:String)
private object UpdateManager {
    private const val API="https://api.github.com/repos/andikune-ux/iOCLOUD/releases?per_page=100"
    private const val PREFIX="v0.1.5-build."
    fun installedAbi(c:Context):String? {
        val apks=buildList { add(c.applicationInfo.sourceDir); c.applicationInfo.splitSourceDirs?.let{addAll(it)} }.distinct()
        val abis=apks.flatMap { path -> runCatching { ZipFile(path).use { z -> z.entries().asSequence().mapNotNull { e ->
            when { e.name.startsWith("lib/arm64-v8a/") && e.name.endsWith(".so")->"arm64-v8a"; e.name.startsWith("lib/armeabi-v7a/") && e.name.endsWith(".so")->"armeabi-v7a"; else->null }
        }.toList() } }.getOrDefault(emptyList()) }.toSet()
        if(abis.size==1) return abis.first()
        val lib=c.applicationInfo.nativeLibraryDir.orEmpty().lowercase()
        if(lib.contains("arm64") || lib.contains("aarch64")) return "arm64-v8a"
        if(lib.contains("armeabi") || lib.endsWith("/arm")) return "armeabi-v7a"
        if(abis.size>1) return if(Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"
        return null
    }
    suspend fun check(c:Context):UpdateRelease?=withContext(Dispatchers.IO) {
        val abi=installedAbi(c) ?: error("ABI APK iOCLOUD terpasang tidak dapat dipastikan. Pemilihan APK dihentikan.")
        val conn=URL(API).openConnection() as HttpURLConnection
        conn.connectTimeout=15000; conn.readTimeout=20000; conn.setRequestProperty("Accept","application/vnd.github+json"); conn.setRequestProperty("User-Agent","iOCLOUD-Updater")
        val body=try { check(conn.responseCode==200){"GitHub gagal merespons HTTP ${conn.responseCode}"}; conn.inputStream.bufferedReader().use{it.readText()} } finally { conn.disconnect() }
        val releases=JSONArray(body)
        val candidates=(0 until releases.length()).mapNotNull{releases.optJSONObject(it)}.filter{!it.optBoolean("draft",true)}
            .mapNotNull{r->val tag=r.optString("tag_name"); if(!tag.startsWith(PREFIX)) null else tag.removePrefix(PREFIX).toIntOrNull()?.let{Triple(it,tag,r)}}.sortedByDescending{it.first}
        val installed=pkg(c)
        val current=if(Build.VERSION.SDK_INT>=28)installed.longVersionCode else {@Suppress("DEPRECATION") installed.versionCode.toLong()}
        val latest=candidates.firstOrNull{it.first>current} ?: return@withContext null
        val assets=latest.third.optJSONArray("assets") ?: JSONArray()
        val exact="app-"+abi+"-release.apk"
        val asset=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}.firstOrNull{it.optString("name")==exact} ?: error("Rilis tidak menyediakan $exact.")
        val uri=Uri.parse(asset.optString("browser_download_url")); val hash=asset.optString("digest")
        check(uri.scheme=="https" && uri.host=="github.com" && uri.path.orEmpty().startsWith("/andikune-ux/iOCLOUD/releases/download/") && hash.matches(Regex("^sha256:[0-9a-fA-F]{64}$"))){"URL/checksum rilis tidak valid."}
        UpdateRelease(latest.first,abi,uri.toString(),hash.removePrefix("sha256:").lowercase(),asset.optLong("size",-1),latest.third.optString("name",latest.second),latest.third.optString("body"))
    }
    @Suppress("DEPRECATION")
    private fun pkg(c:Context):PackageInfo { val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES; return c.packageManager.getPackageInfo(c.packageName,flags) }
    fun install(c:Context,uri:Uri) {
        if(Build.VERSION.SDK_INT>=26 && !c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            error("Izinkan pemasangan dari sumber ini, lalu tekan Pasang lagi.")
        }
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
internal fun AppUpdateSection(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val abi=remember(context){UpdateManager.installedAbi(context)}
    val transfer by UpdateDownloadService.state.collectAsState()
    var release by remember{mutableStateOf<UpdateRelease?>(null)}
    var status by remember{mutableStateOf("Memeriksa update…")}
    var error by remember{mutableStateOf<String?>(null)}
    var checking by remember{mutableStateOf(false)}
    fun checkNow(){scope.launch{checking=true;error=null;try{release=UpdateManager.check(context);status=if(release==null)"Aplikasi sudah terbaru." else "Pembaruan tersedia."}catch(e:Exception){error=e.message;status="Pemeriksaan tidak berhasil."}finally{checking=false}}}
    LaunchedEffect(Unit){checkNow()}
    val downloading=transfer.status=="downloading"
    val completed=transfer.status=="completed" && transfer.uri!=null
    Card(shape=RoundedCornerShape(20.dp)){
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Icon(Icons.Outlined.SystemUpdate,contentDescription=null,tint=MaterialTheme.colorScheme.primary);Text("Pembaruan Aplikasi",style=MaterialTheme.typography.titleMedium)}
            Text("Periksa rilis iOCLOUD. APK dipilih berdasarkan ABI aplikasi yang benar-benar terpasang.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            val info=remember(context){@Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName,0)}
            val version=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else {@Suppress("DEPRECATION") info.versionCode.toLong()}
            Text("Versi ${info.versionName ?: "Tidak diketahui"} • Build $version",style=MaterialTheme.typography.bodySmall)
            Text("ABI terpasang: "+(abi ?: "Tidak dapat dipastikan"),style=MaterialTheme.typography.bodySmall)
            if(checking) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){CircularProgressIndicator();Text("Memeriksa rilis…")} else Text(status)
            error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
            release?.let{r->
                Text(r.name,style=MaterialTheme.typography.titleSmall)
                Text("Varian terpilih: ${r.abi}",style=MaterialTheme.typography.bodySmall)
                if(downloading){
                    Text(transfer.name,style=MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress={transfer.progress/100f},modifier=Modifier.fillMaxWidth())
                    Text("${transfer.progress}% • ${formatBytes(transfer.downloaded)} / ${formatBytes(transfer.total)}",style=MaterialTheme.typography.bodySmall)
                    Text("${formatBytes(transfer.speed)}/s"+if(transfer.etaSeconds>=0)" • Sisa ${transfer.etaSeconds} detik" else "",style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick={UpdateDownloadService.pause(context)}){Text("Jeda unduhan")}
                } else if(completed){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Icon(Icons.Outlined.CheckCircle,contentDescription=null,tint=MaterialTheme.colorScheme.primary);Text("100% • Unduhan selesai dan APK terverifikasi")}
                    Button(onClick={runCatching{UpdateManager.install(context,transfer.uri!!)}.onFailure{error=it.message}.let{_ ->},modifier=Modifier.fillMaxWidth()){Text("Pasang pembaruan")}
                } else if(transfer.status=="failed" || transfer.status=="paused"){
                    transfer.error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                    Button(onClick={UpdateDownloadService.start(context,r.url,"iOCLOUD-${r.abi}-${r.build}.apk",r.hash,r.size,r.build.toLong(),r.abi)},modifier=Modifier.fillMaxWidth()){Text(if(transfer.status=="paused")"Lanjutkan unduhan" else "Coba lagi")}
                } else {
                    Button(onClick={UpdateDownloadService.start(context,r.url,"iOCLOUD-${r.abi}-${r.build}.apk",r.hash,r.size,r.build.toLong(),r.abi)},enabled=!checking,modifier=Modifier.fillMaxWidth()){Text("Unduh pembaruan")}
                }
            }
            TextButton(onClick={checkNow()},enabled=!checking && !downloading){Text("Periksa lagi")}
        }
    }
}

private fun formatBytes(value:Long):String{
    if(value<0)return "—"
    if(value<1024)return "$value B"
    val units=listOf("KB","MB","GB");var n=value.toDouble();var i=-1
    while(n>=1024 && i<units.lastIndex){n/=1024;i++}
    return String.format(java.util.Locale.US,"%.1f %s",n,units[i])
}
