package dev.andikune.iocloud.data.telegram

import android.content.Context
import android.os.Build
import dev.andikune.iocloud.data.security.TelegramCredentialsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * Minimal TDLib authentication bridge. It owns only the app-wide Telegram session;
 * chat browsing and file operations are intentionally implemented in later layers.
 */
object TelegramEngine {
    enum class AuthStage {
        NOT_CONFIGURED, INITIALIZING, WAITING_PHONE, WAITING_CODE, WAITING_PASSWORD, READY, ERROR
    }

    data class State(
        val stage: AuthStage = AuthStage.NOT_CONFIGURED,
        val message: String = "Telegram belum dihubungkan.",
        val accountName: String = "",
        val isBusy: Boolean = false
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile private var client: Client? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var apiId: Int = 0
    @Volatile private var apiHash: String = ""
    @Volatile private var databaseDirectory: String = ""
    @Volatile private var filesDirectory: String = ""
    @Volatile private var databaseKey: ByteArray = byteArrayOf()

    @Synchronized
    fun connect(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (client != null || mutableState.value.stage == AuthStage.READY ||
            mutableState.value.stage == AuthStage.INITIALIZING ||
            mutableState.value.stage == AuthStage.WAITING_PHONE ||
            mutableState.value.stage == AuthStage.WAITING_CODE ||
            mutableState.value.stage == AuthStage.WAITING_PASSWORD
        ) return

        val store = TelegramCredentialsStore(app)
        val credentials = try {
            store.load()
        } catch (error: Exception) {
            mutableState.value = State(AuthStage.ERROR, error.message ?: "Kredensial Telegram gagal dibuka.")
            return
        } ?: run {
            mutableState.value = State(AuthStage.NOT_CONFIGURED, "Simpan API ID dan API Hash terlebih dahulu.")
            return
        }

        apiId = credentials.apiId.toIntOrNull() ?: run {
            mutableState.value = State(AuthStage.ERROR, "API ID harus berupa angka yang valid.")
            return
        }
        apiHash = credentials.apiHash
        val databaseRoot = File(app.filesDir, "iocloud/telegram/database")
        val fileRoot = File(app.filesDir, "iocloud/telegram/files")
        val hadDatabase = databaseRoot.listFiles()?.isNotEmpty() == true
        try {
            check(databaseRoot.exists() || databaseRoot.mkdirs()) { "Folder database Telegram gagal dibuat." }
            check(fileRoot.exists() || fileRoot.mkdirs()) { "Folder file Telegram gagal dibuat." }
            databaseKey = store.loadOrCreateDatabaseEncryptionKey(allowCreate = !hadDatabase)
        } catch (error: Exception) {
            mutableState.value = State(AuthStage.ERROR, error.message ?: "Kunci database Telegram gagal disiapkan.")
            return
        }
        databaseDirectory = databaseRoot.absolutePath
        filesDirectory = fileRoot.absolutePath
        mutableState.value = State(AuthStage.INITIALIZING, "Menginisialisasi TDLib…", isBusy = true)

        try {
            client = Client.create(
                { update -> handleUpdate(update) },
                { error -> setError(error.message ?: "Kesalahan inisialisasi TDLib.") },
                { error -> setError(error.message ?: "Kesalahan TDLib.") }
            )
        } catch (error: Exception) {
            client = null
            setError("TDLib gagal dimulai: ${error.localizedMessage ?: error.javaClass.simpleName}")
        }
    }

    private fun handleUpdate(update: TdApi.Object) {
        if (update !is TdApi.UpdateAuthorizationState) return
        when (val auth = update.authorizationState) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val parameters = TdApi.SetTdlibParameters().apply {
                    useTestDc = false
                    databaseDirectory = this@TelegramEngine.databaseDirectory
                    filesDirectory = this@TelegramEngine.filesDirectory
                    databaseEncryptionKey = this@TelegramEngine.databaseKey
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = false
                    useSecretChats = false
                    this.apiId = this@TelegramEngine.apiId
                    apiHash = this@TelegramEngine.apiHash
                    systemLanguageCode = "id"
                    deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
                        .filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android" }
                    systemVersion = Build.VERSION.RELEASE.orEmpty()
                    applicationVersion = "iOCLOUD 0.1.1"
                }
                send(parameters)
            }
            is TdApi.AuthorizationStateWaitPhoneNumber ->
                mutableState.value = State(AuthStage.WAITING_PHONE, "Masukkan nomor telepon dengan kode negara, contoh +628123456789.")
            is TdApi.AuthorizationStateWaitCode ->
                mutableState.value = State(AuthStage.WAITING_CODE, "Masukkan kode verifikasi yang dikirim Telegram.")
            is TdApi.AuthorizationStateWaitPassword ->
                mutableState.value = State(AuthStage.WAITING_PASSWORD, "Masukkan kata sandi verifikasi dua langkah Telegram.")
            is TdApi.AuthorizationStateReady -> {
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.READY,
                    message = "Telegram berhasil terhubung.",
                    isBusy = false
                )
                client?.send(TdApi.GetMe()) { result ->
                    if (result is TdApi.User) {
                        val name = listOf(result.firstName, result.lastName)
                            .filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Akun Telegram" }
                        mutableState.value = mutableState.value.copy(accountName = name)
                    }
                }
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                mutableState.value = State(AuthStage.ERROR, "Sesi TDLib tertutup. Kredensial dan database tetap dipertahankan.")
            }
            else -> mutableState.value = mutableState.value.copy(
                stage = AuthStage.INITIALIZING,
                message = auth.javaClass.simpleName,
                isBusy = true
            )
        }
    }

    fun submitPhoneNumber(phone: String) {
        val normalized = phone.trim().replace(" ", "").replace("-", "")
        require(Regex("^\\+[1-9][0-9]{7,14}$").matches(normalized)) {
            "Gunakan format internasional, contoh +628123456789."
        }
        send(TdApi.SetAuthenticationPhoneNumber(normalized, null))
    }

    fun submitCode(code: String) {
        val value = code.trim()
        require(value.length in 3..10 && value.all(Char::isDigit)) { "Kode verifikasi tidak valid." }
        send(TdApi.CheckAuthenticationCode(value))
    }

    fun submitPassword(password: String) {
        require(password.isNotBlank()) { "Kata sandi tidak boleh kosong." }
        send(TdApi.CheckAuthenticationPassword(password))
    }

    private fun send(function: TdApi.Function<*>) {
        val activeClient = client ?: run {
            setError("Koneksi Telegram belum diinisialisasi.")
            return
        }
        mutableState.value = mutableState.value.copy(isBusy = true, message = "Mengirim permintaan ke Telegram…")
        activeClient.send(function) { result ->
            if (result is TdApi.Error) {
                mutableState.value = mutableState.value.copy(
                    stage = if (function is TdApi.SetTdlibParameters) AuthStage.ERROR else mutableState.value.stage,
                    message = "Telegram (${result.code}): ${result.message}",
                    isBusy = false
                )
            } else if (result is TdApi.Ok) {
                mutableState.value = mutableState.value.copy(isBusy = false)
            }
        }
    }

    private fun setError(message: String) {
        mutableState.value = State(AuthStage.ERROR, message)
    }
}
