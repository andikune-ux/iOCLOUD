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
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.storage.DownloadLocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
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
        val abis=apks.flatMap { path -> runCatching {
            ZipFile(path).use { z -> z.entries().asSequence().mapNotNull { e ->
                when {
                    e.name.startsWith("lib/arm64-v8a/") && e.name.endsWith(".so")->"arm64-v8a"
                    e.name.startsWith("lib/armeabi-v7a/") && e.name.endsWith(".so")->"armeabi-v7a"
                    else->null
                }
            }.toList() }
        }.getOrDefault(emptyList()) }.toSet()
        if(abis.size==1) return abis.first()
        val lib=c.applicationInfo.nativeLibraryDir.orEmpty().lowercase()
        if(lib.contains("arm64") || lib.contains("aarch64")) return "arm64-v8a"
        if(lib.contains("armeabi") || lib.endsWith("/arm")) return "armeabi-v7a"
        if(abis.size>1) return if(Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"
        return null
    }
    private fun digest(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b).joinToString(""){"%02x".format(it)}
    @Suppress("DEPRECATION")
    private fun pkg(c:Context,f:File?=null):PackageInfo {
        val flags=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return if(f==null)c.packageManager.getPackageInfo(c.packageName,flags)
        else c.packageManager.getPackageArchiveInfo(f.absolutePath,flags) ?: error("APK tidak valid.")
    }
    private fun signers(p:PackageInfo):Set<String> {
        val s=if(Build.VERSION.SDK_INT>=28)p.signingInfo?.apkContentsSigners?.toList().orEmpty() else {
            @Suppress("DEPRECATION") p.signatures?.toList().orEmpty()
        }
        check(s.isNotEmpty()){"Sertifikat APK tidak terbaca."}
        return s.map{digest(it.toByteArray())}.toSet()
    }
    suspend fun check(c:Context):UpdateRelease?=withContext(Dispatchers.IO) {
        val abi=installedAbi(c) ?: error("ABI APK iOCLOUD terpasang tidak dapat dipastikan. Pemilihan APK dihentikan.")
        val conn=URL(API).openConnection() as HttpURLConnection
        conn.connectTimeout=15000; conn.readTimeout=20000
        conn.setRequestProperty("Accept","application/vnd.github+json")
        conn.setRequestProperty("User-Agent","iOCLOUD-Updater")
        val body=try {
            val code=conn.responseCode
            check(code==200){"GitHub gagal merespons HTTP "+code}
            conn.inputStream.bufferedReader().use{it.readText()}
        } finally { conn.disconnect() }
        val releases=JSONArray(body)
        val candidates=(0 until releases.length()).mapNotNull{releases.optJSONObject(it)}
            .filter{!it.optBoolean("draft",true)}
            .mapNotNull{r->
                val tag=r.optString("tag_name")
                if(!tag.startsWith(PREFIX)) null else tag.removePrefix(PREFIX).toIntOrNull()?.let{Triple(it,tag,r)}
            }.sortedByDescending{it.first}
        val installedPackage = pkg(c)
        val installedBuild = if (Build.VERSION.SDK_INT >= 28) installedPackage.longVersionCode else {
            @Suppress("DEPRECATION") installedPackage.versionCode.toLong()
        }
        val latest=candidates.firstOrNull{it.first>installedBuild} ?: return@withContext null
        val assets=latest.third.optJSONArray("assets") ?: JSONArray()
        val exact="app-"+abi+"-release.apk"
        val a=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}.firstOrNull{it.optString("name")==exact}
            ?: error("Rilis terbaru tidak menyediakan "+exact+". APK ABI berbeda tidak akan dipilih.")
        val url=a.optString("browser_download_url")
        val hash=a.optString("digest")
        val u=Uri.parse(url)
        check(u.scheme=="https" && u.host=="github.com" && u.path.orEmpty().startsWith("/andikune-ux/iOCLOUD/releases/download/") && hash.matches(Regex("^sha256:[0-9a-fA-F]{64}$"))){"URL/checksum rilis tidak valid."}
        UpdateRelease(latest.first,abi,url,hash.removePrefix("sha256:").lowercase(),a.optLong("size",-1),latest.third.optString("name",latest.second),latest.third.optString("body"))
    }
    suspend fun download(c:Context,u:UpdateRelease):Uri=withContext(Dispatchers.IO) {
        val conn=URL(u.url).openConnection() as HttpURLConnection
        conn.connectTimeout=20000; conn.readTimeout=60000; conn.instanceFollowRedirects=true
        val dir=File(c.cacheDir,"app-updates").apply{mkdirs()}
        val out=File(dir,"iOCLOUD-"+u.abi+"-"+u.build+".apk")
        val tmp=File(dir,out.name+".part")
        try {
            val code=conn.responseCode
            check(code==200){"Unduhan gagal HTTP "+code}
            conn.inputStream.use{input->tmp.outputStream().buffered().use{input.copyTo(it)}}
            if(u.size>0)check(tmp.length()==u.size){"Ukuran APK tidak sesuai."}
            check(digest(tmp.readBytes())==u.hash){"Checksum tidak cocok. APK ditolak."}
            val p=pkg(c,tmp)
            check(p.packageName==c.packageName){"Package ID APK tidak cocok."}
            val version=if(Build.VERSION.SDK_INT>=28)p.longVersionCode else {
                @Suppress("DEPRECATION") p.versionCode.toLong()
            }
            check(version==u.build.toLong()){"Nomor build APK tidak cocok dengan rilis."}
            val hasAbi=ZipFile(tmp).use{z->z.entries().asSequence().any{it.name.startsWith("lib/"+u.abi+"/") && it.name.endsWith(".so")}}
            check(hasAbi){"Isi APK bukan varian "+u.abi+"."}
            check(signers(p)==signers(pkg(c))){"Sertifikat APK berbeda dari aplikasi terpasang. Instalasi dibatalkan."}
            val destination = DownloadLocationManager.createDestination(c, out.name, "application/vnd.android.package-archive")
            try {
                val output = c.contentResolver.openOutputStream(destination, "w") ?: error("Folder Pembaruan Aplikasi tidak dapat ditulis.")
                tmp.inputStream().use { input -> output.use { target -> input.copyTo(target) } }
                DownloadLocationManager.publish(c, destination)
            } catch (error: Exception) {
                DownloadLocationManager.discard(c, destination)
                throw error
            }
            tmp.delete()
            destination
        } catch(e:Exception){tmp.delete();throw e} finally{conn.disconnect()}
    }
    fun install(c:Context,uri:Uri) {
        if(Build.VERSION.SDK_INT>=26 && !c.packageManager.canRequestPackageInstalls()){
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            error("Izinkan pemasangan dari sumber ini, lalu tekan Pasang lagi.")
        }
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
@Composable
internal fun AppUpdateSection(){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val abi=remember(c){UpdateManager.installedAbi(c)}
    var release by remember{mutableStateOf<UpdateRelease?>(null)}
    var apk by remember{mutableStateOf<Uri?>(null)}
    var status by remember{mutableStateOf("Memeriksa update…")}
    var error by remember{mutableStateOf<String?>(null)}
    var busy by remember{mutableStateOf(false)}
    fun checkNow(){scope.launch{
        busy=true;error=null
        try{release=UpdateManager.check(c);apk=null;status=if(release==null)"Aplikasi sudah terbaru." else "Pembaruan tersedia."}
        catch(e:Exception){error=e.message ?: "Pemeriksaan gagal.";status="Pemeriksaan tidak berhasil."}
        finally{busy=false}
    }}
    LaunchedEffect(Unit){checkNow()}
    Card(shape=RoundedCornerShape(20.dp)){
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Icon(Icons.Outlined.SystemUpdate,contentDescription=null,tint=MaterialTheme.colorScheme.primary)
                Text("Pembaruan Aplikasi",style=MaterialTheme.typography.titleMedium)
            }
            Text("Periksa rilis iOCLOUD. APK dipilih berdasarkan ABI aplikasi yang benar-benar terpasang.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            val installedPackageInfo = remember(c) {
                @Suppress("DEPRECATION")
                c.packageManager.getPackageInfo(c.packageName, 0)
            }
            val installedVersionName = installedPackageInfo.versionName ?: "Tidak diketahui"
            val installedBuildCode = if (Build.VERSION.SDK_INT >= 28) installedPackageInfo.longVersionCode else {
                @Suppress("DEPRECATION") installedPackageInfo.versionCode.toLong()
            }
            Text("Versi "+installedVersionName+" • Build "+installedBuildCode,style=MaterialTheme.typography.bodySmall)
            Text("ABI terpasang: "+(abi ?: "Tidak dapat dipastikan"),style=MaterialTheme.typography.bodySmall)
            if(busy) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){CircularProgressIndicator();Text("Memproses…")}
            else Text(status)
            error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
            release?.let{r->
                Text(r.name,style=MaterialTheme.typography.titleSmall)
                Text("Varian terpilih: "+r.abi,style=MaterialTheme.typography.bodySmall)
                if(apk==null) {
                    Button(onClick={scope.launch{
                        busy=true;error=null
                        try{apk=UpdateManager.download(c,r);status="APK terverifikasi."}
                        catch(e:Exception){error=e.message ?: "Unduhan gagal."}
                        finally{busy=false}
                    }},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Unduh pembaruan")}
                } else {
                    Button(onClick={runCatching{UpdateManager.install(c,apk!!)}.onFailure{error=it.message}},modifier=Modifier.fillMaxWidth()){Text("Pasang pembaruan")}
                }
            }
            TextButton(onClick={checkNow()},enabled=!busy){Text("Periksa lagi")}
        }
    }
}
