package dev.andikune.iocloud.ui.screens

import androidx.compose.ui.graphics.Color
import dev.andikune.iocloud.ui.components.clayButton
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.andikune.iocloud.data.update.UpdateDownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import java.util.zip.ZipFile

private data class UpdateRelease(val build:Int,val abi:String,val url:String,val hash:String,val size:Long,val name:String,val notes:String)
private data class UpdateHistoryItem(
    val name:String,
    val uri:Uri,
    val file:File?,
    val size:Long,
    val modified:Long,
    val versionLabel:String = "Versi tidak terbaca",
    val status:String = "Belum diverifikasi"
)

private object UpdateManager {
    private const val API="https://api.github.com/repos/andikune-ux/dev.andikune-apps/releases?per_page=100"
    private const val FEED="https://raw.githubusercontent.com/andikune-ux/dev.andikune-apps/update-feed/iocloud/latest.json"
    private const val PREFIX="iocloud-v0.1.5-build."
    fun installedAbi(c:Context):String? {
        val apks=buildList { add(c.applicationInfo.sourceDir); c.applicationInfo.splitSourceDirs?.let{addAll(it)} }.distinct()
        val abis=apks.flatMap { path -> runCatching { ZipFile(path).use { z -> z.entries().asSequence().mapNotNull { e ->
            when { e.name.startsWith("lib/arm64-v8a/") && e.name.endsWith(".so")->"arm64-v8a"; e.name.startsWith("lib/armeabi-v7a/") && e.name.endsWith(".so")->"armeabi-v7a"; else->null }
        }.toList() } }.getOrDefault(emptyList()) }.toSet()
        if(abis.size==1) return abis.first()
        val nativePath=File(c.applicationInfo.nativeLibraryDir.orEmpty()).absolutePath.lowercase()
        if(nativePath.contains("/arm64") || nativePath.endsWith("arm64-v8a")) return "arm64-v8a"
        if(nativePath.contains("/arm") || nativePath.endsWith("armeabi-v7a")) return "armeabi-v7a"
        // Never infer the installed package ABI from the device/process bitness.
        return null
    }
    suspend fun check(c:Context):UpdateRelease?=withContext(Dispatchers.IO) {
        val abi=installedAbi(c) ?: error("ABI APK iOCLOUD terpasang tidak dapat dipastikan. Pemilihan APK dihentikan.")
        fun request(url:String, accept:String):String {
            val connection=URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout=15000
            connection.readTimeout=20000
            connection.setRequestProperty("Accept",accept)
            connection.setRequestProperty("User-Agent","iOCLOUD-Updater")
            return try {
                val code=connection.responseCode
                val stream=if(code in 200..299) connection.inputStream else connection.errorStream
                val response=stream?.bufferedReader()?.use{it.readText()}.orEmpty()
                if(code !in 200..299) {
                    val details=listOfNotNull(
                        connection.getHeaderField("X-RateLimit-Remaining")?.let{"rate-limit-remaining=$it"},
                        connection.getHeaderField("X-RateLimit-Reset")?.let{"rate-limit-reset=$it"},
                        connection.getHeaderField("Retry-After")?.let{"retry-after=$it"},
                        connection.getHeaderField("X-GitHub-Request-Id")?.let{"request-id=$it"}
                    ).joinToString(", ")
                    throw IllegalStateException("HTTP $code${if(details.isNotBlank())" ($details)" else ""}${if(response.isNotBlank())": ${response.take(1600)}" else ""}")
                }
                response
            } finally { connection.disconnect() }
        }
        val release=try {
            val releases=JSONArray(request(API,"application/vnd.github+json"))
            (0 until releases.length())
                .mapNotNull { releases.optJSONObject(it) }
                .filter { candidate ->
                    val candidateTag=candidate.optString("tag_name")
                    candidateTag.startsWith(PREFIX) &&
                        !candidate.optBoolean("draft",true) &&
                        !candidate.optBoolean("prerelease",false)
                }
                .maxByOrNull { candidate ->
                    candidate.optString("tag_name").removePrefix(PREFIX).toLongOrNull() ?: -1L
                } ?: error("Belum ada rilis iOCLOUD pada distribusi pusat.")
        } catch(apiFailure:Exception) {
            val apiMessage=apiFailure.message ?: apiFailure.javaClass.simpleName
            try {
                JSONObject(request(FEED,"application/json"))
            } catch(feedFailure:Exception) {
                val feedMessage=feedFailure.message ?: feedFailure.javaClass.simpleName
                error("Sumber rilis utama gagal: $apiMessage. Sumber cadangan juga gagal: $feedMessage")
            }
        }
        check(!release.optBoolean("draft",true) && !release.optBoolean("prerelease",false)) {
            "Rilis terbaru belum dipublikasikan secara stabil."
        }
        val tag=release.optString("tag_name")
        val latestBuild=tag.takeIf{it.startsWith(PREFIX)}
            ?.removePrefix(PREFIX)?.toIntOrNull()
            ?: error("Tag rilis tidak valid: $tag")
        val installed=pkg(c)
        val current=if(Build.VERSION.SDK_INT>=28)installed.longVersionCode else {@Suppress("DEPRECATION") installed.versionCode.toLong()}
        if(latestBuild<=current) return@withContext null
        val assets=release.optJSONArray("assets") ?: JSONArray()
        val exact="app-"+abi+"-release.apk"
        val asset=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}.firstOrNull{it.optString("name")==exact} ?: error("Rilis tidak menyediakan $exact.")
        val uri=Uri.parse(asset.optString("browser_download_url")); val hash=asset.optString("digest")
        check(uri.scheme=="https" && uri.host=="github.com" && uri.path.orEmpty().startsWith("/andikune-ux/dev.andikune-apps/releases/download/") && hash.matches(Regex("^sha256:[0-9a-fA-F]{64}$"))){"URL/checksum rilis tidak valid."}
        UpdateRelease(latestBuild,abi,uri.toString(),hash.removePrefix("sha256:").lowercase(),asset.optLong("size",-1),release.optString("name",tag),release.optString("body"))
    }
    @Suppress("DEPRECATION")
    private fun pkg(c:Context):PackageInfo {
        val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return c.packageManager.getPackageInfo(c.packageName,flags)
    }
    @Suppress("DEPRECATION")
    private fun signerDigests(info:PackageInfo):Set<String> {
        val signatures=if(Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners?.toList().orEmpty()
            else info.signatures?.toList().orEmpty()
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }
    fun install(c:Context,uri:Uri) {
        if(Build.VERSION.SDK_INT>=26 && !c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            error("Izinkan pemasangan dari sumber ini, lalu tekan Pasang lagi.")
        }
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    suspend fun history(c:Context):List<UpdateHistoryItem> = withContext(Dispatchers.IO) {
        val result=mutableListOf<UpdateHistoryItem>()
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q) {
            val collection=MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection=arrayOf(MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DATE_MODIFIED,MediaStore.MediaColumns.RELATIVE_PATH)
            val selection="${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            c.contentResolver.query(collection,projection,selection,arrayOf("iOCLOUD/Pembaruan Aplikasi/","%.apk"),"${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                val idCol=cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol=cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol=cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol=cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while(cursor.moveToNext()) {
                    val id=cursor.getLong(idCol)
                    result.add(UpdateHistoryItem(cursor.getString(nameCol),Uri.withAppendedPath(collection,id.toString()),null,cursor.getLong(sizeCol),cursor.getLong(dateCol)*1000L))
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val directory=File(Environment.getExternalStorageDirectory(),"iOCLOUD/Pembaruan Aplikasi")
            directory.listFiles()?.filter{it.isFile && it.extension.equals("apk",true)}?.forEach { file ->
                val uri=FileProvider.getUriForFile(c,c.packageName+".fileprovider",file)
                result.add(UpdateHistoryItem(file.name,uri,file,file.length(),file.lastModified()))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            @Suppress("DEPRECATION")
            val directory=File(Environment.getExternalStorageDirectory(),"iOCLOUD/Pembaruan Aplikasi")
            directory.listFiles()?.filter{it.isFile && it.extension.equals("apk",true)}?.forEach { file ->
                if (result.none { it.name.equals(file.name, ignoreCase = true) }) {
                    val uri=FileProvider.getUriForFile(c,c.packageName+".fileprovider",file)
                    result.add(UpdateHistoryItem(file.name,uri,file,file.length(),file.lastModified()))
                }
            }
        }
        result.map { item ->
            val temp = if (item.file?.isFile == true) item.file else {
                runCatching {
                    File(c.cacheDir,"iocloud-history-${item.name.hashCode()}.apk").also { target ->
                        c.contentResolver.openInputStream(item.uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("APK riwayat tidak dapat dibaca.")
                    }
                }.getOrNull()
            }
            val archive = temp?.takeIf { it.isFile }?.let { file ->
                runCatching {
                    val flags = if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
                    c.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
                }.getOrNull()
            }
            val version = archive?.let {
                val code=if(Build.VERSION.SDK_INT>=28) it.longVersionCode else {@Suppress("DEPRECATION") it.versionCode.toLong()}
                "${it.versionName ?: "?"} (build $code)"
            } ?: "Versi tidak terbaca"
            val status = when {
                archive == null -> "APK tidak valid atau tidak dapat dibaca"
                archive.packageName != c.packageName -> "Package ID tidak cocok"
                signerDigests(archive).isEmpty() || signerDigests(archive) != signerDigests(pkg(c)) -> "Sertifikat tanda tangan tidak cocok"
                else -> "APK valid untuk iOCLOUD"
            }
            if (temp != null && temp != item.file) temp.delete()
            item.copy(versionLabel=version,status=status)
        }.sortedByDescending{it.modified}
    }
    fun delete(c:Context,item:UpdateHistoryItem) {
        val deleted=if(item.file!=null) item.file.delete() else c.contentResolver.delete(item.uri,null,null)>0
        check(deleted){"File APK gagal dihapus."}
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
    var history by remember{mutableStateOf<List<UpdateHistoryItem>>(emptyList())}
    var pendingDelete by remember{mutableStateOf<UpdateHistoryItem?>(null)}
    fun refreshHistory(){scope.launch{history=runCatching{UpdateManager.history(context)}.getOrDefault(emptyList())}}
    fun checkNow(){scope.launch{checking=true;error=null;try{release=UpdateManager.check(context);status=if(release==null)"Aplikasi sudah terbaru." else "Pembaruan tersedia."}catch(e:Exception){error=e.message;status="Pemeriksaan tidak berhasil."}finally{checking=false}}}
    LaunchedEffect(Unit){checkNow();refreshHistory()}
    LaunchedEffect(transfer.status,transfer.uri){if(transfer.status=="completed")refreshHistory()}
    val downloading=transfer.status=="downloading"
    val completed=transfer.status=="completed" && transfer.uri!=null
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Card(shape=RoundedCornerShape(20.dp)){
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Icon(Icons.Outlined.SystemUpdate,contentDescription=null,tint=MaterialTheme.colorScheme.primary);Text("Pembaruan Aplikasi",style=MaterialTheme.typography.titleMedium)}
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
                        LinearProgressIndicator(progress={transfer.progress/100f})
                        Text("${transfer.progress}% • ${formatBytes(transfer.downloaded)} / ${formatBytes(transfer.total)}",style=MaterialTheme.typography.bodySmall)
                        Text("${formatBytes(transfer.speed)}/s"+if(transfer.etaSeconds>=0)" • Sisa ${transfer.etaSeconds} detik" else "",style=MaterialTheme.typography.bodySmall)
                        TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)), onClick={UpdateDownloadService.pause(context)}){Text("Jeda unduhan")}
                    } else if(completed){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Icon(Icons.Outlined.CheckCircle,contentDescription=null,tint=MaterialTheme.colorScheme.primary);Text("100% • Unduhan selesai dan APK terverifikasi")}
                        Button(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick={runCatching { UpdateManager.install(context,transfer.uri!!) }.onFailure { error=it.message }}, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))){Text("Pasang pembaruan")}
                    } else if(transfer.status=="failed" || transfer.status=="paused"){
                        transfer.error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                        Button(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick={UpdateDownloadService.start(context,r.url,"iOCLOUD-${r.abi}-${r.build}.apk",r.hash,r.size,r.build.toLong(),r.abi)}, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))){Text(if(transfer.status=="paused")"Lanjutkan unduhan" else "Coba lagi")}
                    } else {
                        Button(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)), onClick={UpdateDownloadService.start(context,r.url,"iOCLOUD-${r.abi}-${r.build}.apk",r.hash,r.size,r.build.toLong(),r.abi)},enabled=!checking, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))){Text("Unduh pembaruan")}
                    }
                }
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)), onClick={checkNow()},enabled=!checking && !downloading){Text("Periksa lagi")}
            }
        }
        Card(shape=RoundedCornerShape(20.dp)){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    Text("Riwayat Unduhan Aplikasi",style=MaterialTheme.typography.titleMedium)
                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick={refreshHistory()}){Icon(Icons.Outlined.SystemUpdate,contentDescription="Muat ulang riwayat")}
                }
                if(history.isEmpty()) Text("Belum ada APK di folder iOCLOUD/Pembaruan Aplikasi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                history.forEach { item ->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Icon(Icons.Outlined.InsertDriveFile,contentDescription=null,tint=MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Text(item.name,style=MaterialTheme.typography.bodyMedium,maxLines=2)
                            Text(item.versionLabel,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${item.status} • ${formatBytes(item.size)} • ${DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(item.modified))}",style=MaterialTheme.typography.labelSmall,color=if(item.status.startsWith("APK valid")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick={runCatching{UpdateManager.install(context,item.uri)}.onFailure{error=it.message}},enabled=item.status=="APK valid untuk iOCLOUD"){Icon(Icons.Outlined.Download,contentDescription="Pasang ${item.name}",tint=MaterialTheme.colorScheme.primary)}
                        IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick={pendingDelete=item}){Icon(Icons.Outlined.Delete,contentDescription="Hapus ${item.name}",tint=MaterialTheme.colorScheme.error)}
                    }
                    if(item!=history.last()) HorizontalDivider()
                }
            }
        }
    }
    pendingDelete?.let{item->
        AlertDialog(onDismissRequest={pendingDelete=null},title={Text("Hapus APK?")},text={Text("File ${item.name} akan dihapus dari folder Pembaruan Aplikasi. Aplikasi yang sedang terpasang tidak akan terpengaruh.")},confirmButton={TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), onClick={runCatching{UpdateManager.delete(context,item)}.onSuccess{history=history-item}.onFailure{error=it.message};pendingDelete=null}){Text("Hapus",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick={pendingDelete=null}){Text("Batal")}})
    }
}

private fun formatBytes(value:Long):String{
    if(value<0)return "—"
    if(value<1024)return "$value B"
    val units=listOf("KB","MB","GB");var n=value.toDouble();var i=-1
    while(n>=1024 && i<units.lastIndex){n/=1024;i++}
    return String.format(java.util.Locale.US,"%.1f %s",n,units[i])
}
