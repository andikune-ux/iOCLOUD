package dev.andikune.iocloud.data.telegram

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.util.Log
import dev.andikune.iocloud.data.security.TelegramCredentialsStore
import dev.andikune.iocloud.data.storage.ChannelMetadataEvent
import dev.andikune.iocloud.data.storage.CloudFileRecord
import dev.andikune.iocloud.data.storage.DownloadLocationManager
import dev.andikune.iocloud.data.storage.LocalFileIndex
import dev.andikune.iocloud.data.storage.HighlightsGrouping
import dev.andikune.iocloud.data.storage.VirtualFolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID

/** Telegram session plus one verified storage channel. No unrelated chat media is enumerated. */
object TelegramEngine {
    enum class AuthStage { NOT_CONFIGURED, INITIALIZING, WAITING_PHONE, WAITING_CODE, WAITING_PASSWORD, READY, ERROR }

    data class State(
        val stage: AuthStage = AuthStage.NOT_CONFIGURED,
        val startupResolved: Boolean = false,
        val hasLoginHistory: Boolean = false,
        val initialFileSyncComplete: Boolean = false,
        val message: String = "Telegram belum dihubungkan.",
        val accountName: String = "",
        val profilePhotoPath: String? = null,
        val profilePhotoId: Long = 0L,
        val isBusy: Boolean = false,
        val channelConnected: Boolean = false,
        val networkConnected: Boolean = false,
        val networkMessage: String = "Status jaringan belum diketahui.",
        val channelMessage: String = "Channel iOCLOUD belum diperiksa.",
        val channelChatId: Long? = null,
        val isCreatingChannel: Boolean = false,
        val isSyncingFiles: Boolean = false,
        val isBackgroundHistorySync: Boolean = false,
        val backgroundHistorySyncCompleted: Boolean = false,
        val syncProcessedMessages: Int = 0,
        val syncIndexedFiles: Int = 0,
        val hasMoreHistory: Boolean = false,
        val syncMessage: String = "File belum disinkronkan.",
        val channelFiles: List<CloudFileRecord> = emptyList(),
        val recentUploadIds: List<String> = emptyList(),
        val folders: List<VirtualFolder> = emptyList(),
        val isUploadingFile: Boolean = false,
        val uploadProgress: Int = 0,
        val uploadMessage: String = "",
        val isDownloadingFile: Boolean = false,
        val downloadProgress: Int = 0,
        val downloadMessage: String = "",
        val downloadFileName: String = "",
        val downloadSpeedBytesPerSecond: Long = 0L,
        val downloadEtaSeconds: Long? = null,
        val downloadDownloadedBytes: Long = 0L,
        val downloadTotalBytes: Long = 0L,
        val previewImagePath: String? = null,
        val previewVideoFileId: Int? = null,
        val previewVideoSizeBytes: Long = 0L,
        val previewVideoChatId: Long? = null,
        val previewVideoMessageId: Long? = null,
        val previewMimeType: String = "",
        val previewFileName: String = "",
        val thumbnailPaths: Map<String, String> = emptyMap(),
        val previewMessage: String = "",
        val transferHistory: List<TransferHistoryItem> = emptyList(),
        val transferNoticeTitle: String? = null,
        val transferNoticeMessage: String = "",
        val duplicateSources: List<DuplicateChatItem> = emptyList(),
        val duplicateDestinations: List<DuplicateChatItem> = emptyList(),
        val duplicateSelectedSourceIds: Set<Long> = emptySet(),
        val duplicateAnalysisBusy: Boolean = false,
        val duplicateAnalysisPhotoCount: Int = 0,
        val duplicateAnalysisVideoCount: Int = 0,
        val duplicateAnalysisScannedSources: Int = 0,
        val duplicateDownloadCompleted: Int = 0,
        val duplicateUploadCompleted: Int = 0,
        val duplicateQueueTotal: Int = 0,
        val duplicateDownloadBusy: Boolean = false,
        val duplicateUploadBusy: Boolean = false,
        val duplicateDownloadCurrent: String = "",
        val duplicateUploadCurrent: String = "",
        val duplicateDestinationId: Long? = null,
        val duplicateBusy: Boolean = false,
        val duplicateStarted: Boolean = false,
        val duplicateProgress: Int = 0,
        val duplicateTotalMedia: Int = 0,
        val duplicateMovedMedia: Int = 0,
        val duplicateProcessedMedia: Int = 0,
        val duplicateSkippedMedia: Int = 0,
        val duplicateFailedMedia: Int = 0,
        val duplicateErrorDetails: List<String> = emptyList(),
        val duplicateSkipDetails: List<String> = emptyList(),
        val duplicateCurrentMedia: String = "",
        val duplicateCurrentSizeBytes: Long = 0L,
        val duplicatePerFileSeconds: Long = 0L,
        val duplicateElapsedSeconds: Long = 0L,
        val duplicateRemainingSeconds: Long = 0L,
        val duplicateEtaTimestamp: Long = 0L,
        val duplicateMessage: String = "Pilih sumber dan channel tujuan."
    )

    data class DuplicateChatItem(
        val chatId: Long,
        val title: String,
        val kind: String,
        val photoPath: String? = null
    )

    data class TransferHistoryItem(
        val id: String,
        val direction: String,
        val fileName: String,
        val cloudFileId: String?,
        val status: String,
        val progress: Int,
        val message: String,
        val updatedAt: Long,
        val destinationUri: String? = null,
        val totalBytes: Long = 0L,
        val transferredBytes: Long = 0L,
        val speedBytesPerSecond: Long = 0L,
        val etaSeconds: Long? = null,
        val localPath: String? = null,
        val sourceUri: String? = null,
        val telegramFileId: Int? = null,
        val folderId: String? = null
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile private var client: Client? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var apiId = 0
    @Volatile private var apiHash = ""
    @Volatile private var databaseDirectory = ""
    @Volatile private var filesDirectory = ""
    @Volatile private var databaseKey: ByteArray = byteArrayOf()
    @Volatile private var currentUserId: Long? = null
    @Volatile private var logoutInProgress = false
    @Volatile private var reconnectAfterClose = false
    @Volatile private var clientGeneration = 0L
    @Volatile private var initializationTimeout: java.util.concurrent.ScheduledFuture<*>? = null
    @Volatile private var closeTimeout: java.util.concurrent.ScheduledFuture<*>? = null
    private val connectionRecoveryExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private val pendingProfilePhotoFiles = java.util.concurrent.ConcurrentHashMap<Int, Triple<Long, Long, String>>()
    private val pendingDuplicatePhotoFiles = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val pendingDuplicateDownloads = java.util.concurrent.ConcurrentHashMap<Int, (TdApi.File) -> Unit>()
    @Volatile private var channelCheckInProgress = false
    @Volatile private var authorizationReadyGeneration = -1L
    private val pendingUploadPaths = java.util.concurrent.ConcurrentHashMap<Int, File>()
    private val pendingDownloadDestinations = java.util.concurrent.ConcurrentHashMap<Int, Uri>()
    private val pendingPreviewFiles = java.util.concurrent.ConcurrentHashMap<Int, File>()
    private val pendingPreviewMetadata = java.util.concurrent.ConcurrentHashMap<Int, Pair<String, String>>()
    private val pendingThumbnailFiles = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.CopyOnWriteArrayList<Pair<String, File>>>()
    private val generatedThumbnailFileIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Int, Boolean>())
    private val pendingUploadHistoryIds = java.util.concurrent.ConcurrentHashMap<Int, String>()
    // ConcurrentHashMap rejects null values. Never store a null folder id here.
    private val pendingUploadFolderIds = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val pendingUploadNames = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val pendingUploadCaptions = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val pendingUploadCaptureTimes = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val uploadCaptureTimesByHistoryId = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val captureTimeRecoveryInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val autoBackupCaptionsByUri = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val autoBackupCaptionsByHistoryId = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val autoBackupHistoryIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val finalizingUploadFileIds = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
    private val uploadFinalizationTokens = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val uploadFinalizationSequence = java.util.concurrent.atomic.AtomicLong(0L)
    private val pendingDownloadHistoryIds = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val uploadPreparationIds = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val uploadPreparationExecutor = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val uploadSampleBytes = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val uploadSampleAt = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val cancelledUploadHistoryIds = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile private var currentDownloadFileId: Int? = null
    @Volatile private var lastDownloadSampleBytes: Long = 0L
    @Volatile private var lastDownloadSampleAt: Long = 0L
    @Volatile private var currentDownloadName: String = ""
    @Volatile private var previewGeneration: Long = 0L
    @Volatile private var metadataSendInFlight: Boolean = false
    private val metadataRetryScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val metadataRetryExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private val transferNoticeQueue = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, String>>()
    private val pendingPreviewTokens = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val videoRangePermits = Array(16) { Semaphore(1) }


    @Synchronized
    fun connect(context: Context) {
        val app = context.applicationContext
        appContext = app
        // Reconcile stale RUNNING records only when initializing a fresh TDLib client.
        // connect() is also called from Settings; doing this before the guard paused live uploads.
        val currentStage = mutableState.value.stage
        if (currentStage == AuthStage.ERROR && client != null) {
            restartFailedClient()
            return
        }
        if (client != null || currentStage == AuthStage.READY ||
            currentStage == AuthStage.INITIALIZING ||
            currentStage == AuthStage.WAITING_PHONE ||
            currentStage == AuthStage.WAITING_CODE ||
            currentStage == AuthStage.WAITING_PASSWORD
        ) return
        refreshTransferHistory()

        val store = TelegramCredentialsStore(app)
        val credentials = try {
            store.load()
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(
                startupResolved = true,
                hasLoginHistory = runCatching { store.hasLoginHistory() }.getOrDefault(false),
                stage = AuthStage.ERROR,
                message = error.message ?: "Kredensial Telegram gagal dibuka.",
                isBusy = false,
                channelConnected = false,
                channelChatId = null
            )
            return
        } ?: run {
            mutableState.value = mutableState.value.copy(
                startupResolved = true,
                hasLoginHistory = false,
                stage = AuthStage.NOT_CONFIGURED,
                message = "Simpan API ID dan API Hash terlebih dahulu.",
                isBusy = false,
                channelConnected = false,
                channelChatId = null
            )
            return
        }

        mutableState.value = mutableState.value.copy(
            startupResolved = true,
            hasLoginHistory = runCatching { store.hasLoginHistory() }.getOrDefault(false)
        )
        apiId = credentials.apiId.toIntOrNull() ?: run {
            mutableState.value = mutableState.value.copy(
                stage = AuthStage.ERROR,
                message = "API ID harus berupa angka yang valid.",
                isBusy = false
            )
            return
        }
        apiHash = credentials.apiHash
        val databaseRoot = File(app.filesDir, "iocloud/telegram/database")
        val fileRoot = File(app.cacheDir, "iocloud/telegram/files")
        val hadDatabase = databaseRoot.listFiles()?.isNotEmpty() == true
        try {
            check(databaseRoot.exists() || databaseRoot.mkdirs()) { "Folder database Telegram gagal dibuat." }
            check(fileRoot.exists() || fileRoot.mkdirs()) { "Folder file Telegram gagal dibuat." }
            databaseKey = store.loadOrCreateDatabaseEncryptionKey(allowCreate = !hadDatabase)
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(
                stage = AuthStage.ERROR,
                message = error.message ?: "Kunci database Telegram gagal disiapkan.",
                isBusy = false,
                channelConnected = false,
                channelChatId = null
            )
            return
        }
        databaseDirectory = databaseRoot.absolutePath
        filesDirectory = fileRoot.absolutePath

        // Older versions kept these regenerable files under filesDir. Remove
        // that legacy cache after switching TDLib's file storage to cacheDir.
        listOf(
            File(app.filesDir, "iocloud/telegram/files"),
            File(app.filesDir, "iocloud/profile-cache")
        ).forEach { legacyCache ->
            if (legacyCache.exists() && !legacyCache.deleteRecursively()) {
                Log.w("TelegramEngine", "Cache lama belum dapat dibersihkan: ${legacyCache.absolutePath}")
            }
        }

        mutableState.value = mutableState.value.copy(
            stage = AuthStage.INITIALIZING,
            message = "Menginisialisasi TDLib…",
            isBusy = true,
            channelConnected = false,
            channelChatId = null,
            networkConnected = false
        )
        try {
            val generation = ++clientGeneration
            authorizationReadyGeneration = -1L
            client = Client.create(
                { update -> handleUpdate(update, generation) },
                { error -> handleClientException(generation, "Kesalahan inisialisasi TDLib", error) },
                { error -> handleClientException(generation, "Kesalahan TDLib", error) }
            )
            armInitializationTimeout(generation)
        } catch (error: Exception) {
            client = null
            markClientFailed(
                clientGeneration,
                "TDLib gagal dimulai: ${error.localizedMessage ?: error.javaClass.simpleName}"
            )
        }
    }

    private fun restartFailedClient() {
        val failedClient = client
        if (failedClient == null) {
            mutableState.value = mutableState.value.copy(
                stage = AuthStage.ERROR,
                isBusy = false,
                message = "Sesi TDLib lama sudah tidak tersedia. Tekan Hubungkan kembali sekali lagi."
            )
            return
        }
        if (reconnectAfterClose) return
        reconnectAfterClose = true
        closeTimeout?.cancel(false)
        closeTimeout = connectionRecoveryExecutor.schedule({
            if (reconnectAfterClose && client === failedClient) {
                reconnectAfterClose = false
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.ERROR,
                    isBusy = false,
                    message = "TDLib belum mengonfirmasi penutupan sesi lama. Data sesi tetap aman; coba Hubungkan kembali lagi."
                )
            }
        }, 15, java.util.concurrent.TimeUnit.SECONDS)
        mutableState.value = mutableState.value.copy(
            stage = AuthStage.INITIALIZING,
            isBusy = true,
            message = "Menutup sesi TDLib yang gagal dengan aman…",
            channelConnected = false,
            channelChatId = null,
            networkConnected = false
        )
        failedClient.send(TdApi.Close()) { result ->
            if (result is TdApi.Error) {
                closeTimeout?.cancel(false)
                closeTimeout = null
                reconnectAfterClose = false
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.ERROR,
                    isBusy = false,
                    message = "Sesi TDLib gagal ditutup (${result.code}): ${result.message}. Data sesi tidak dihapus."
                )
            }
        }
    }

    private fun handleClientException(generation: Long, label: String, error: Throwable) {
        // Preserve the full stack in Logcat; the short UI message alone hides the TDLib call site.
        Log.e("iOCLOUD-TDLib", "$label (generation=$generation)", error)
        markClientFailed(
            generation,
            "$label: ${error.javaClass.simpleName}: ${error.localizedMessage ?: "penyebab tidak disediakan TDLib"}. Data sesi tidak dihapus."
        )
    }

    private fun armInitializationTimeout(generation: Long) {
        initializationTimeout?.cancel(false)
        initializationTimeout = connectionRecoveryExecutor.schedule({
            if (generation == clientGeneration &&
                mutableState.value.stage == AuthStage.INITIALIZING
            ) {
                markClientFailed(
                    generation,
                    "TDLib tidak merespons selama 30 detik. Periksa jaringan, lalu tekan Hubungkan kembali."
                )
            }
        }, 30, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun markClientFailed(generation: Long, message: String) {
        if (generation != clientGeneration) return
        initializationTimeout?.cancel(false)
        initializationTimeout = null
        channelCheckInProgress = false
        metadataSendInFlight = false
        mutableState.value = mutableState.value.copy(
            stage = AuthStage.ERROR,
            message = message,
            isBusy = false,
            channelConnected = false,
            channelChatId = null,
            networkConnected = false,
            isCreatingChannel = false,
            isSyncingFiles = false,
            isBackgroundHistorySync = false,
            backgroundHistorySyncCompleted = false
        )
    }

    private fun handleUpdate(update: TdApi.Object, generation: Long) {
        if (generation != clientGeneration) return
        if (update is TdApi.UpdateAuthorizationState) {
            initializationTimeout?.cancel(false)
            initializationTimeout = null
        }
        if (update is TdApi.UpdateConnectionState) {
            val connected = update.state is TdApi.ConnectionStateReady
            val wasConnected = mutableState.value.networkConnected
            mutableState.value = mutableState.value.copy(
                networkConnected = connected,
                networkMessage = if (connected) "Telegram tersambung." else "Menghubungkan kembali ke Telegram…"
            )
            if (connected && !wasConnected && mutableState.value.stage == AuthStage.READY) {
                flushMetadataOutbox()
                if (mutableState.value.channelChatId != null && !mutableState.value.isSyncingFiles) refreshChannelFiles()
            }
            return
        }
        if (update is TdApi.UpdateNewMessage) {
            handleNewChannelMessage(update.message)
            return
        }
        if (update is TdApi.UpdateMessageContent) {
            refreshIndexedChannelMessage(update.chatId, update.messageId)
            return
        }
        if (update is TdApi.UpdateDeleteMessages) {
            if (update.chatId == mutableState.value.channelChatId) {
                runCatching {
                    val index = localIndex()
                    update.messageIds.forEach { messageId -> index.removeMessageFromChannel(messageId) }
                    publishLocalIndex(index, "Indeks diperbarui mengikuti penghapusan pesan di channel.")
                }.onFailure { error ->
                    mutableState.value = mutableState.value.copy(
                        syncMessage = error.message ?: "Indeks penghapusan pesan gagal diperbarui."
                    )
                }
            }
            return
        }
        if (update is TdApi.UpdateFile) {
            handleUploadFileUpdate(update.file)
            handleDownloadFileUpdate(update.file)
            handleProfilePhotoFile(update.file)
            handleDuplicatePhotoFile(update.file)
            handleDuplicateDownloadFile(update.file)
            return
        }
        if (update is TdApi.UpdateUser) {
            if (update.user.id == currentUserId) updateCurrentUser(update.user)
            return
        }
        if (update !is TdApi.UpdateAuthorizationState) return
        when (val auth = update.authorizationState) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> send(TdApi.SetTdlibParameters().apply {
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
                deviceModel = listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }
                    .joinToString(" ").ifBlank { "Android" }
                systemVersion = Build.VERSION.RELEASE.orEmpty()
                applicationVersion = "iOCLOUD 0.1.5"
            })
            is TdApi.AuthorizationStateLoggingOut -> mutableState.value = mutableState.value.copy(
                message = "Mengakhiri sesi Telegram…", isBusy = true
            )
            is TdApi.AuthorizationStateWaitPhoneNumber ->
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.WAITING_PHONE,
                    message = "Masukkan nomor telepon dengan kode negara, contoh +628123456789.",
                    isBusy = false
                )
            is TdApi.AuthorizationStateWaitCode ->
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.WAITING_CODE,
                    message = "Masukkan kode verifikasi yang dikirim Telegram.",
                    isBusy = false
                )
            is TdApi.AuthorizationStateWaitPassword ->
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.WAITING_PASSWORD,
                    message = "Masukkan kata sandi verifikasi dua langkah Telegram.",
                    isBusy = false
                )
            is TdApi.AuthorizationStateReady -> {
                // TDLib may emit READY more than once for the same client session.
                // Do not clear a verified channel or restart discovery for duplicate READY updates.
                if (authorizationReadyGeneration != generation) {
                    authorizationReadyGeneration = generation
                    runCatching { appContext?.let { TelegramCredentialsStore(it).markLoginHistory() } }
                    mutableState.value = mutableState.value.copy(
                        hasLoginHistory = true,
                        stage = AuthStage.READY, message = "Telegram berhasil terhubung.",
                        channelConnected = false, channelMessage = "Memeriksa channel iOCLOUD…",
                        channelChatId = null, isBusy = true
                    )
                    client?.send(TdApi.GetMe()) { result ->
                        if (generation != clientGeneration) return@send
                        // Any failure while reading the user/channel must degrade to an
                        // unavailable channel, not kill the TDLib session. An exception
                        // thrown here is routed to TDLib's default handler as NPE.
                        runCatching {
                            if (result is TdApi.User) {
                                currentUserId = result.id
                                updateCurrentUser(result)
                                findIocloudChannel()
                            } else setChannelUnavailable("Identitas akun Telegram tidak dapat dibaca.")
                        }.onFailure { error ->
                            Log.e("iOCLOUD-TDLib", "Gagal memproses identitas Telegram", error)
                            setChannelUnavailable(
                                "Identitas Telegram tidak dapat diproses (${error.javaClass.simpleName}). Data sesi tidak dihapus."
                            )
                        }
                    }
                }
            }
            is TdApi.AuthorizationStateClosed -> {
                initializationTimeout?.cancel(false)
                initializationTimeout = null
                closeTimeout?.cancel(false)
                closeTimeout = null
                client = null
                clientGeneration++
                authorizationReadyGeneration = -1L
                currentUserId = null
                pendingProfilePhotoFiles.clear()
                val completedLogout = logoutInProgress
                val shouldReconnect = reconnectAfterClose
                logoutInProgress = false
                reconnectAfterClose = false
                if (completedLogout) {
                    appContext?.let { context -> runCatching { TelegramConnectionService.stop(context) } }
                    appContext?.let { context ->
                        runCatching {
                        TelegramCredentialsStore(context).clearIocloudChannelId()
                        TelegramCredentialsStore(context).clearLoginHistory()
                    }
                    }
                    mutableState.value = mutableState.value.copy(
                        stage = AuthStage.NOT_CONFIGURED,
                        message = "Akun Telegram berhasil logout. Hubungkan kembali untuk masuk dengan akun lain.",
                        accountName = "",
                        profilePhotoPath = null,
                        profilePhotoId = 0L,
                        isBusy = false,
                        channelConnected = false,
                        channelChatId = null,
                        networkConnected = false,
                        channelMessage = "Channel iOCLOUD belum diperiksa."
                    )
                } else if (shouldReconnect) {
                    mutableState.value = mutableState.value.copy(
                        stage = AuthStage.ERROR,
                        message = "Sesi lama sudah ditutup. Menyiapkan koneksi baru…",
                        isBusy = false,
                        channelConnected = false,
                        channelChatId = null,
                        networkConnected = false
                    )
                    connectionRecoveryExecutor.execute {
                        appContext?.let { connect(it) }
                    }
                } else {
                    mutableState.value = mutableState.value.copy(
                        stage = AuthStage.ERROR,
                        message = "Sesi TDLib tertutup. Konfigurasi dan database tetap tersimpan. Tekan Hubungkan kembali.",
                        isBusy = false,
                        channelConnected = false,
                        channelChatId = null,
                        networkConnected = false
                    )
                }
            }
            else -> {
                mutableState.value = mutableState.value.copy(
                    stage = AuthStage.INITIALIZING, message = auth.javaClass.simpleName, isBusy = true
                )
                armInitializationTimeout(generation)
            }
        }
    }

    private fun updateCurrentUser(user: TdApi.User) {
        // TDLib can omit firstName/lastName (Kotlin sees them as nullable platform
        // types). Calling isNotBlank() on a null name threw NPE inside GetMe()
        // result handler and took down the whole client session.
        val name = listOfNotNull(
            user.firstName?.takeIf { it.isNotBlank() },
            user.lastName?.takeIf { it.isNotBlank() }
        ).joinToString(" ").ifBlank { "Akun Telegram" }
        val profile = user.profilePhoto
        val photoId = profile?.id ?: 0L
        val photoFile = profile?.big ?: profile?.small
        if (photoId == 0L || photoFile == null || photoFile.id == 0) {
            pendingProfilePhotoFiles.forEach { (fileId, pending) ->
                if (pending.first == user.id) pendingProfilePhotoFiles.remove(fileId, pending)
            }
            mutableState.value = mutableState.value.copy(
                accountName = name, profilePhotoPath = null, profilePhotoId = 0L
            )
            return
        }

        val context = appContext
        if (context == null) {
            mutableState.value = mutableState.value.copy(accountName = name, profilePhotoPath = null, profilePhotoId = photoId)
            return
        }
        val cacheDirectory = File(context.cacheDir, "iocloud/profile-cache")
        val cachedPhoto = File(cacheDirectory, "telegram_${user.id}_${photoId}.jpg")
        if (cachedPhoto.isFile && cachedPhoto.length() > 0L) {
            mutableState.value = mutableState.value.copy(
                accountName = name, profilePhotoPath = cachedPhoto.absolutePath, profilePhotoId = photoId
            )
            return
        }

        mutableState.value = mutableState.value.copy(
            accountName = name,
            profilePhotoPath = null,
            profilePhotoId = photoId
        )
        val activeClient = client ?: return
        pendingProfilePhotoFiles.forEach { (fileId, pending) ->
                if (pending.first == user.id) pendingProfilePhotoFiles.remove(fileId, pending)
            }
        val target = Triple(user.id, photoId, cachedPhoto.absolutePath)
        pendingProfilePhotoFiles[photoFile.id] = target
        if (photoFile.local?.isDownloadingCompleted == true) {
            cacheProfilePhoto(photoFile, target)
        } else {
            activeClient.send(TdApi.DownloadFile(photoFile.id, 32, 0, 0, false)) { result ->
                when (result) {
                    is TdApi.File -> handleProfilePhotoFile(result)
                    is TdApi.Error -> pendingProfilePhotoFiles.remove(photoFile.id)
                }
            }
        }
    }

    private fun handleProfilePhotoFile(file: TdApi.File) {
        val target = pendingProfilePhotoFiles[file.id] ?: return
        val local = file.local ?: return
        if (local.isDownloadingCompleted) {
            pendingProfilePhotoFiles.remove(file.id, target)
            cacheProfilePhoto(file, target)
        } else if (!local.canBeDownloaded && !local.isDownloadingActive) {
            pendingProfilePhotoFiles.remove(file.id, target)
        }
    }

    private fun cacheProfilePhoto(file: TdApi.File, target: Triple<Long, Long, String>) {
        val source = File(file.local?.path.orEmpty())
        val destination = File(target.third)
        Thread {
            runCatching {
                check(source.isFile && source.length() > 0L) { "Foto profil Telegram belum tersedia." }
                destination.parentFile?.let { parent ->
                    check(parent.exists() || parent.mkdirs()) { "Folder cache foto profil gagal dibuat." }
                }
                source.copyTo(destination, overwrite = true)
            }.onSuccess {
                if (currentUserId == target.first && mutableState.value.profilePhotoId == target.second) {
                    mutableState.value = mutableState.value.copy(profilePhotoPath = destination.absolutePath)
                }
            }
        }.start()
    }

    fun logout() {
        if (mutableState.value.stage != AuthStage.READY || logoutInProgress) return
        val activeClient = client ?: run {
            mutableState.value = mutableState.value.copy(
                isBusy = false, message = "Sesi Telegram tidak aktif. Hubungkan kembali terlebih dahulu."
            )
            return
        }
        logoutInProgress = true
        mutableState.value = mutableState.value.copy(
            isBusy = true, message = "Mengakhiri sesi Telegram…"
        )
        activeClient.send(TdApi.LogOut()) { result ->
            if (result is TdApi.Error) {
                logoutInProgress = false
                mutableState.value = mutableState.value.copy(
                    isBusy = false,
                    message = "Logout gagal (${result.code}): ${result.message}"
                )
            }
        }
    }

    /** Uses the previously verified chat_id first; otherwise searches only exact-title chat candidates. */
    fun findIocloudChannel() {
        val activeClient = client ?: return
        if (channelCheckInProgress) return
        channelCheckInProgress = true
        mutableState.value = mutableState.value.copy(
            channelConnected = false, channelMessage = "Mencari channel bernama iOCLOUD…",
            channelChatId = null, isBusy = true
        )
        val savedId = appContext?.let {
            runCatching { TelegramCredentialsStore(it).loadIocloudChannelId() }.getOrNull()
        }
        if (savedId != null) {
            activeClient.send(TdApi.GetChat(savedId)) { result ->
                val chat = result as? TdApi.Chat
                if (chat != null && isExactChannel(chat)) {
                    verifyPublishPermission(chat.id) { allowed, _ ->
                        channelCheckInProgress = false
                        if (allowed) saveConnectedChannel(chat.id)
                        else {
                            appContext?.let { runCatching { TelegramCredentialsStore(it).clearIocloudChannelId() } }
                            searchForIocloudChannel(activeClient)
                        }
                    }
                } else {
                    appContext?.let { runCatching { TelegramCredentialsStore(it).clearIocloudChannelId() } }
                    searchForIocloudChannel(activeClient)
                }
            }
        } else searchForIocloudChannel(activeClient)
    }

    private fun searchForIocloudChannel(activeClient: Client) {
        discoverExistingIocloudChannel(
            activeClient,
            onFound = { chatId -> channelCheckInProgress = false; saveConnectedChannel(chatId) },
            onNotFound = {
                channelCheckInProgress = false
                setChannelUnavailable("Channel iOCLOUD belum ditemukan setelah daftar chat utama dan arsip selesai dimuat. Tekan BUAT iOCLOUD hanya jika channel memang belum ada.")
            },
            onFailure = { message ->
                channelCheckInProgress = false
                setChannelUnavailable("Pemeriksaan channel belum tuntas: " + message + ". Tidak membuat channel baru.")
            }
        )
    }

    /** SearchChats only searches TDLib's locally loaded chats. Load all main and archived
     * chat-list pages first; an incomplete load must never authorize duplicate creation. */
    private fun discoverExistingIocloudChannel(
        activeClient: Client,
        onFound: (Long) -> Unit,
        onNotFound: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        loadChatListPages(activeClient, TdApi.ChatListMain(), "utama", onFailure) {
            loadChatListPages(activeClient, TdApi.ChatListArchive(), "arsip", onFailure) {
                activeClient.send(TdApi.SearchChats(CHANNEL_TITLE, null, 200)) { result ->
                    val chats = result as? TdApi.Chats
                    if (chats == null) onFailure((result as? TdApi.Error)?.message ?: "Hasil pencarian TDLib tidak valid.")
                    else verifyDiscoveredCandidates(activeClient, chats.chatIds.distinct(), 0, onFound, onNotFound, onFailure)
                }
            }
        }
    }

    private fun loadChatListPages(
        activeClient: Client,
        chatList: TdApi.ChatList,
        listName: String,
        onFailure: (String) -> Unit,
        onComplete: () -> Unit
    ) {
        activeClient.send(TdApi.LoadChats(chatList, 100)) { result ->
            when (result) {
                is TdApi.Ok -> loadChatListPages(activeClient, chatList, listName, onFailure, onComplete)
                is TdApi.Error -> if (result.code == 404) onComplete()
                    else onFailure("Daftar chat " + listName + " gagal dimuat (" + result.code + "): " + result.message)
                else -> onFailure("Respons daftar chat " + listName + " tidak dikenali.")
            }
        }
    }

    private fun verifyDiscoveredCandidates(
        activeClient: Client,
        ids: List<Long>,
        index: Int,
        onFound: (Long) -> Unit,
        onNotFound: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (index >= ids.size) { onNotFound(); return }
        activeClient.send(TdApi.GetChat(ids[index])) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null) onFailure("Detail salah satu kandidat channel tidak dapat dibaca.")
            else if (!isExactChannel(chat)) {
                verifyDiscoveredCandidates(activeClient, ids, index + 1, onFound, onNotFound, onFailure)
            } else {
                verifyPublishPermission(chat.id) { allowed, _ ->
                    if (allowed) onFound(chat.id)
                    else onFailure("Channel iOCLOUD ditemukan, tetapi akun ini tidak memiliki izin pemilik/admin untuk mengunggah file. Tidak dibuat channel duplikat.")
                }
            }
        }
    }

    private fun isExactChannel(chat: TdApi.Chat): Boolean =
        chat.title == CHANNEL_TITLE && chat.type is TdApi.ChatTypeSupergroup &&
            (chat.type as TdApi.ChatTypeSupergroup).isChannel

    private fun verifyCandidateChannels(ids: List<Long>, index: Int) {
        if (index >= ids.size) {
            setChannelUnavailable("Channel dengan judul persis iOCLOUD belum ditemukan. Tekan BUAT iOCLOUD untuk membuatnya.")
            return
        }
        val activeClient = client ?: return
        activeClient.send(TdApi.GetChat(ids[index])) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null || !isExactChannel(chat)) {
                verifyCandidateChannels(ids, index + 1)
                return@send
            }
            verifyPublishPermission(chat.id) { allowed, _ ->
                if (allowed) saveConnectedChannel(chat.id)
                else setChannelUnavailable("Channel iOCLOUD ditemukan, tetapi akun ini tidak memiliki izin pemilik/admin untuk mengunggah file.")
            }
        }
    }

    /** Invoked only by the explicit BUAT iOCLOUD button. */
    fun createIocloudChannel() {
        if (mutableState.value.stage != AuthStage.READY || mutableState.value.isCreatingChannel) return
        val activeClient = client ?: run {
            finishCreateFailure("Koneksi Telegram belum siap.")
            return
        }
        mutableState.value = mutableState.value.copy(
            isCreatingChannel = true, isBusy = true,
            channelMessage = "Memastikan channel iOCLOUD belum tersedia…"
        )
        discoverExistingIocloudChannel(
            activeClient,
            onFound = { chatId -> saveConnectedChannel(chatId) },
            onNotFound = { createChannelNow(activeClient) },
            onFailure = { message -> finishCreateFailure("Pencarian channel belum tuntas: " + message + ". Demi mencegah duplikat, channel baru tidak dibuat.") }
        )
    }

    private fun inspectBeforeCreate(ids: List<Long>, index: Int, create: () -> Unit) {
        if (index >= ids.size) {
            create()
            return
        }
        val activeClient = client ?: run {
            finishCreateFailure("Koneksi Telegram terputus.")
            return
        }
        activeClient.send(TdApi.GetChat(ids[index])) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null || !isExactChannel(chat)) {
                inspectBeforeCreate(ids, index + 1, create)
                return@send
            }
            verifyPublishPermission(chat.id) { allowed, _ ->
                if (allowed) saveConnectedChannel(chat.id)
                else finishCreateFailure("Channel iOCLOUD sudah ada, tetapi akun ini tidak memiliki izin pemilik/admin untuk mengunggah file. Tidak dibuat channel duplikat.")
            }
        }
    }

    private fun createChannelNow(activeClient: Client) {
        mutableState.value = mutableState.value.copy(channelMessage = "Membuat channel Telegram iOCLOUD…")
        activeClient.send(TdApi.CreateNewSupergroupChat(
            CHANNEL_TITLE,
            false,
            true,
            "Penyimpanan file pribadi untuk aplikasi iOCLOUD.",
            null,
            0,
            false
        )) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null) {
                finishCreateFailure((result as? TdApi.Error)?.message ?: "Telegram gagal membuat channel iOCLOUD.")
                return@send
            }
            if (!isExactChannel(chat)) {
                finishCreateFailure("Telegram mengembalikan ruang yang tidak sesuai. Channel tidak akan digunakan.")
                return@send
            }
            verifyPublishPermission(chat.id) { allowed, _ ->
                if (allowed) saveConnectedChannel(chat.id)
                else finishCreateFailure("Channel dibuat, tetapi izin pemilik untuk mengirim file belum dapat diverifikasi.")
            }
        }
    }

    private fun verifyUploadPublishPermission(chatId: Long, callback: (Boolean?, String?) -> Unit) {
        val activeClient = client ?: return callback(null, "Client TDLib tidak tersedia. File sumber tetap disimpan.")
        val userId = currentUserId ?: return callback(null, "Identitas akun Telegram belum tersedia. File sumber tetap disimpan.")
        runCatching {
            activeClient.send(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) { result ->
                val member = result as? TdApi.ChatMember
                if (member == null) {
                    val error = result as? TdApi.Error
                    callback(null, error?.let { "Telegram belum dapat memeriksa izin channel (" + it.code + "): " + it.message }
                        ?: "Telegram belum mengembalikan status izin channel yang valid.")
                    return@send
                }
                val status = member.status
                callback(status is TdApi.ChatMemberStatusCreator ||
                    (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canPostMessages == true, null)
            }
        }.onFailure { error ->
            callback(null, "Pemeriksaan izin channel gagal (" + error.javaClass.simpleName + "): " +
                (error.localizedMessage ?: "kesalahan TDLib"))
        }
    }
    private fun verifyPublishPermission(chatId: Long, callback: (Boolean, String?) -> Unit) {
        val activeClient = client ?: return callback(false, "Koneksi TDLib tidak tersedia.")
        val userId = currentUserId ?: return callback(false, "ID akun Telegram belum tersedia.")
        activeClient.send(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) { result ->
            val member = result as? TdApi.ChatMember
            if (member == null) {
                val error = result as? TdApi.Error
                callback(false, error?.let { "Pemeriksaan izin channel gagal (${it.code}): ${it.message}" }
                    ?: "Pemeriksaan izin channel menerima respons ${result.javaClass.simpleName}.")
                return@send
            }
            val status = member.status
            val allowed = status is TdApi.ChatMemberStatusCreator ||
                (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canPostMessages == true
            callback(allowed, if (allowed) null else "Akun tidak memiliki izin mengirim pesan ke channel tujuan.")
        }
    }

    private fun recordDuplicateError(detail: String) {
        Log.e("iOCLOUD-Duplicate", detail)
        val current = mutableState.value
        mutableState.value = current.copy(
            duplicateErrorDetails = (current.duplicateErrorDetails + detail).distinct().takeLast(5),
            duplicateMessage = detail
        )
    }

    private fun recordDuplicateSkip(detail: String) {
        Log.i("iOCLOUD-Duplicate", "DILEWATI: $detail")
        val current = mutableState.value
        mutableState.value = current.copy(
            duplicateSkipDetails = (current.duplicateSkipDetails + detail).distinct().takeLast(8)
        )
    }

    /** Indexes newly received channel messages without waiting for a manual refresh. */
    private fun handleNewChannelMessage(message: TdApi.Message?) {
        val chatId = mutableState.value.channelChatId ?: return
        if (!mutableState.value.channelConnected || message == null || message.chatId != chatId) return
        runCatching {
            val index = localIndex()
            val text = (message.content as? TdApi.MessageText)?.text?.text
            val metadata = text?.let(ChannelMetadataEvent::parse)
            if (metadata != null) {
                index.applyRemoteEvent(metadata)
            } else {
                toCloudFileRecord(message)?.let(index::upsert)
            }
            publishLocalIndex(index, "Sinkronisasi real-time channel diperbarui.")
        }.onFailure { error ->
            Log.e("iOCLOUD-Sync", "Gagal mengindeks pesan channel " + message.id, error)
            mutableState.value = mutableState.value.copy(
                syncMessage = "Pesan baru diterima, tetapi indeks gagal diperbarui: " +
                    (error.localizedMessage ?: error.javaClass.simpleName)
            )
        }
    }

    /** Re-reads a message when Telegram changes its media/content. */
    private fun refreshIndexedChannelMessage(chatId: Long, messageId: Long) {
        if (chatId != mutableState.value.channelChatId || !mutableState.value.channelConnected) return
        val activeClient = client ?: return
        activeClient.send(TdApi.GetMessage(chatId, messageId)) { result ->
            val message = result as? TdApi.Message ?: return@send
            runCatching {
                val index = localIndex()
                val text = (message.content as? TdApi.MessageText)?.text?.text
                val metadata = text?.let(ChannelMetadataEvent::parse)
                val record = toCloudFileRecord(message)
                when {
                    metadata != null -> index.applyRemoteEvent(metadata)
                    record != null -> index.upsert(record)
                    else -> index.removeMessageFromChannel(messageId)
                }
                publishLocalIndex(index, "Perubahan media channel berhasil disinkronkan.")
            }.onFailure { error ->
                Log.e("iOCLOUD-Sync", "Gagal memperbarui pesan channel " + messageId, error)
                mutableState.value = mutableState.value.copy(
                    syncMessage = "Perubahan pesan belum masuk ke indeks: " +
                        (error.localizedMessage ?: error.javaClass.simpleName)
                )
            }
        }
    }

    /**
     * Reads file messages only from the already verified iOCLOUD channel.
     * The channel ID is revalidated before history is requested.
     */
    fun refreshChannelFiles(limit: Int = 100, continueHistory: Boolean = false, reconciliationOnly: Boolean = false) {
        val activeClient = client ?: return
        val chatId = mutableState.value.channelChatId ?: return
        if (!mutableState.value.channelConnected || mutableState.value.isSyncingFiles) return
        flushMetadataOutbox()
        mutableState.value = mutableState.value.copy(
            isSyncingFiles = true,
            isBackgroundHistorySync = false,
            syncProcessedMessages = 0,
            syncIndexedFiles = mutableState.value.channelFiles.size,
            syncMessage = "Memeriksa 100 pesan terbaru channel iOCLOUD…"
        )
        activeClient.send(TdApi.GetChat(chatId)) { result ->
            handleRefreshChannelChatResult(activeClient, chatId, result, limit, continueHistory, reconciliationOnly)
        }
    }

    private fun handleRefreshChannelChatResult(
        activeClient: Client,
        chatId: Long,
        result: TdApi.Object,
        limit: Int,
        continueHistory: Boolean,
        reconciliationOnly: Boolean
    ) {
        val chat = result as? TdApi.Chat
        if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
            mutableState.value = mutableState.value.copy(
                channelConnected = false, channelChatId = null,
                isSyncingFiles = false,
                isBackgroundHistorySync = false,
                backgroundHistorySyncCompleted = false,
                syncMessage = "Identitas channel berubah atau tidak valid. Hubungkan ulang channel iOCLOUD."
            )
            return
        }
        val context = appContext
        if (context == null) {
            mutableState.value = mutableState.value.copy(
                isSyncingFiles = false, isBackgroundHistorySync = false,
                backgroundHistorySyncCompleted = false, syncMessage = "Penyimpanan lokal tidak tersedia."
            )
            return
        }
        val fileIndex = try {
            LocalFileIndex(context)
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(
                isSyncingFiles = false,
                isBackgroundHistorySync = false,
                backgroundHistorySyncCompleted = false,
                syncMessage = error.message ?: "Indeks lokal tidak dapat dibuka."
            )
            return
        }
        val previousCursor = loadHistoryCursor(chatId)
        val savedCursor = if (continueHistory) previousCursor else 0L
        val startsAtBeginning = !continueHistory
        if (!reconciliationOnly) {
            mutableState.value = mutableState.value.copy(hasMoreHistory = !startsAtBeginning)
        }
        loadChannelHistoryPage(
            activeClient = activeClient,
            chatId = chatId,
            fileIndex = fileIndex,
            cursorMessageId = savedCursor,
            processedMessages = 0,
            maxMessages = limit.coerceAtLeast(100),
            pageSize = 100,
            startsAtBeginning = startsAtBeginning,
            preservedCursor = previousCursor,
            seenFileMessageIds = mutableSetOf(),
            reconciliationOnly = reconciliationOnly
        )
    }

    /**
     * Pages older messages from this one verified channel only.
     * A hard cap keeps manual sync bounded on mobile networks and devices.
     */
    private fun historyCursorStore(): HistorySyncCursorStore =
        HistorySyncCursorStore(checkNotNull(appContext) { "Penyimpanan lokal tidak tersedia." })

    private fun loadHistoryCursor(chatId: Long): Long = historyCursorStore().load(chatId)

    private fun saveHistoryCursor(chatId: Long, cursor: Long) {
        historyCursorStore().save(chatId, cursor)
    }

    private fun clearHistoryCursor(chatId: Long) {
        historyCursorStore().clear(chatId)
    }

    private fun loadChannelHistoryPage(
        activeClient: Client,
        chatId: Long,
        fileIndex: LocalFileIndex,
        cursorMessageId: Long,
        processedMessages: Int,
        maxMessages: Int,
        pageSize: Int,
        startsAtBeginning: Boolean,
        preservedCursor: Long,
        seenFileMessageIds: MutableSet<Long>,
        reconciliationOnly: Boolean
    ) {
        activeClient.send(
            TdApi.GetChatHistory(chatId, cursorMessageId, 0, pageSize, false)
        ) { result ->
            val page = result as? TdApi.Messages
            if (page == null) {
                val error = result as? TdApi.Error
                finishChannelSync(
                    fileIndex,
                    error?.message?.let { "Sinkronisasi terhenti: $it" }
                        ?: "Riwayat channel belum dapat dibaca."
                )
                return@send
            }

            val responseMessages = page.messages.orEmpty().filter { it.chatId == chatId }
            val pageMessages = responseMessages.filter { cursorMessageId == 0L || it.id < cursorMessageId }
            if (responseMessages.isNotEmpty() && pageMessages.isEmpty()) {
                finishChannelSync(
                    fileIndex,
                    "Sinkronisasi belum tuntas: cursor riwayat tidak bergerak. Data lama tetap dipertahankan."
                )
                return@send
            }
            runCatching {
                pageMessages.mapNotNull(::toCloudFileRecord).forEach { record ->
                    seenFileMessageIds.add(record.telegramMessageId)
                    fileIndex.upsert(record)
                }
                pageMessages.forEach { message ->
                    val text = (message.content as? TdApi.MessageText)?.text?.text ?: return@forEach
                    ChannelMetadataEvent.parse(text)?.let(fileIndex::applyRemoteEvent)
                }
            }.onFailure { error ->
                finishChannelSync(fileIndex, error.message ?: "Indeks file gagal diperbarui.")
                return@send
            }

            val nextProcessed = processedMessages + pageMessages.size
            val nextCursor = pageMessages.minOfOrNull { it.id } ?: 0L
            val canContinue = HistorySyncPaging.shouldContinue(
                returnedMessageCount = pageMessages.size,
                currentCursor = cursorMessageId,
                nextCursor = nextCursor,
                processedMessages = nextProcessed,
                maxMessages = maxMessages
            )

            val indexedRecords = fileIndex.all(includeTrash = true)
            mutableState.value = mutableState.value.copy(
                channelFiles = indexedRecords,
                recentUploadIds = fileIndex.recentUploadIds(),
                folders = fileIndex.folders(),
                syncProcessedMessages = nextProcessed,
                syncIndexedFiles = indexedRecords.size,
                syncMessage = if (mutableState.value.isBackgroundHistorySync)
                    "Sinkronisasi latar belakang: $nextProcessed pesan diperiksa · ${indexedRecords.size} file terindeks."
                else "Memeriksa pesan terbaru… $nextProcessed pesan diperiksa."
            )
            if (canContinue) {
                loadChannelHistoryPage(
                    activeClient, chatId, fileIndex, nextCursor,
                    nextProcessed, maxMessages, pageSize, startsAtBeginning, preservedCursor,
                    seenFileMessageIds,
                    reconciliationOnly
                )
            } else {
                val reachedLimit = nextProcessed >= maxMessages && nextCursor > 0L
                // Never prune existing records from a history response: TDLib can return
                // partial pages, and an incomplete scan must not erase valid local index data.
                if (!reconciliationOnly && reachedLimit) {
                    val cursorToSave = if (startsAtBeginning && preservedCursor > 0L) {
                        minOf(preservedCursor, nextCursor)
                    } else nextCursor
                    saveHistoryCursor(chatId, cursorToSave)
                    // The latest 100 messages are now indexed. Continue older history without
                    // blocking the home screen; the connection foreground service reports progress.
                    if (!mutableState.value.isBackgroundHistorySync) {
                        mutableState.value = mutableState.value.copy(
                            initialFileSyncComplete = true,
                            isBackgroundHistorySync = true,
                            backgroundHistorySyncCompleted = false,
                            hasMoreHistory = true,
                            syncMessage = "Sinkronisasi latar belakang dimulai…"
                        )
                    }
                    loadChannelHistoryPage(
                        activeClient, chatId, fileIndex, nextCursor,
                        nextProcessed, Int.MAX_VALUE, pageSize, false, nextCursor,
                        seenFileMessageIds, reconciliationOnly = false
                    )
                    return@send
                } else if (!reconciliationOnly) {
                    clearHistoryCursor(chatId)
                }
                if (!reconciliationOnly) mutableState.value = mutableState.value.copy(hasMoreHistory = false)
                val note = if (reconciliationOnly) "Pemeriksaan berkala channel selesai. " else
                    "Seluruh riwayat channel yang tersedia telah diperiksa. "
                finishChannelSync(
                    fileIndex,
                    "$note${fileIndex.all(includeTrash = true).size} file terindeks.",
                    completed = true
                )
            }
        }
    }

    /** Adds a selection of files; each upload is submitted independently to TDLib. */
    fun uploadFiles(uris: List<Uri>, folderId: String? = null) {
        uris.distinct().forEach { uploadFile(it, folderId) }
    }

    private fun pauseUploadPreparation(historyId: String, message: String) {
        uploadPreparationIds.remove(historyId)
        updateTransferHistory(historyId, status = "PAUSED", message = message)
        mutableState.value = mutableState.value.copy(
            isUploadingFile = pendingUploadPaths.isNotEmpty() || uploadPreparationIds.isNotEmpty(),
            uploadMessage = message
        )
    }

    private fun isUploadSessionReady(activeClient: Client, expectedChatId: Long?): Boolean {
        val snapshot = mutableState.value
        return client === activeClient &&
            snapshot.stage == AuthStage.READY &&
            authorizationReadyGeneration == clientGeneration &&
            !logoutInProgress &&
            snapshot.channelConnected &&
            expectedChatId != null &&
            snapshot.channelChatId == expectedChatId
    }

    /** Uploads a user-selected document to the one verified iOCLOUD channel. */
    fun uploadFile(uri: Uri, folderId: String? = null) {
        val snapshot = mutableState.value
        val context = appContext
        val activeClient = client
        val chatId = snapshot.channelChatId
        val unavailableReason = when {
            context == null -> "Penyimpanan aplikasi belum siap. Tutup lalu buka kembali iOCLOUD."
            activeClient == null -> "Client TDLib tidak tersedia. Hubungkan kembali akun Telegram."
            snapshot.stage != AuthStage.READY -> "Autentikasi Telegram belum berstatus READY. Tunggu sampai akun benar-benar siap."
            !snapshot.channelConnected || chatId == null -> "Channel iOCLOUD belum terverifikasi. Periksa kembali koneksi channel."
            else -> null
        }
        if (unavailableReason != null) {
            mutableState.value = snapshot.copy(
                isUploadingFile = false,
                uploadProgress = 0,
                uploadMessage = unavailableReason,
                channelConnected = if (activeClient == null || snapshot.stage != AuthStage.READY) false else snapshot.channelConnected
            )
            return
        }
        val uploadContext = context ?: return
        val verifiedClient = activeClient ?: return
        val verifiedChatId = chatId ?: return
        if (folderId != null && !runCatching { localIndex().folders().any { it.id == folderId } }.getOrDefault(false)) {
            mutableState.value = snapshot.copy(uploadMessage = "Folder tujuan tidak ditemukan. Pilih folder kembali sebelum upload.")
            return
        }
        if (!autoBackupCaptionsByUri.containsKey(uri.toString())) {
            pauseActiveAutoBackupForManualTransfer()
        }

        val historyId = java.util.UUID.randomUUID().toString()
        autoBackupCaptionsByUri.remove(uri.toString())?.let {
            autoBackupCaptionsByHistoryId[historyId] = it
            autoBackupHistoryIds.add(historyId)
        }
        uploadPreparationIds[historyId] = true
        addTransferHistory(TransferHistoryItem(historyId, "UPLOAD", uri.lastPathSegment ?: "File upload", null, "RUNNING", 0, "Menyiapkan file…", System.currentTimeMillis(), sourceUri = uri.toString(), folderId = folderId))
        if (historyId !in autoBackupHistoryIds) {
            runCatching { context?.let { dev.andikune.iocloud.data.transfer.TransferForegroundService.start(it, uri.lastPathSegment ?: "File upload", 0, 0L, null, "Menyiapkan upload") } }
        }
        mutableState.value = mutableState.value.copy(isUploadingFile = true, uploadProgress = 0, uploadMessage = "Menyiapkan file…")
        uploadPreparationExecutor.execute {
            var stagedFile: File? = null
            try {
                // Capture metadata from the original URI before the file is staged.
                runCatching { HighlightsGrouping.readCaptureTime(uploadContext, uri.toString()) }
                    .getOrNull()?.takeIf { it > 0L }?.let { uploadCaptureTimesByHistoryId[historyId] = it }
                val resolver = uploadContext.contentResolver
                var displayName = "file_" + System.currentTimeMillis()
                var declaredSize = -1L
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameColumn >= 0) displayName = cursor.getString(nameColumn) ?: displayName
                        if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) declaredSize = cursor.getLong(sizeColumn)
                    }
                }
                val safeName = displayName.substringAfterLast('/').take(180).ifBlank { "file_" + System.currentTimeMillis() }
                updateTransferHistory(historyId, fileName = safeName, message = "Menyiapkan $safeName…", totalBytes = declaredSize)
                require(declaredSize < 0L || declaredSize <= MAX_UPLOAD_BYTES) { "File melebihi batas unggah 2 GB." }
                val staging = File(uploadContext.filesDir, "iocloud/uploads")
                check(staging.exists() || staging.mkdirs()) { "Folder sementara upload gagal dibuat." }
                stagedFile = File(staging, UUID.randomUUID().toString() + "_" + safeName)
                val input = resolver.openInputStream(uri) ?: error("File tidak dapat dibaca dari perangkat.")
                input.use { source ->
                    FileOutputStream(stagedFile!!).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_UPLOAD_BYTES) { "File melebihi batas unggah 2 GB." }
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                check(stagedFile!!.length() > 0L) { "File kosong tidak dapat diunggah." }
                updateTransferHistory(historyId, localPath = stagedFile!!.absolutePath, totalBytes = stagedFile!!.length())
                val stageStatus = readTransferHistory().firstOrNull { it.id == historyId }?.status
                if (stageStatus != "RUNNING") {
                    if (stageStatus == "CANCELLED") stagedFile!!.delete()
                    return@execute
                }
                if (cancelledUploadHistoryIds.containsKey(historyId)) {
                    stagedFile!!.delete()
                    updateTransferHistory(historyId, status = "CANCELLED", message = "Upload dibatalkan.")
                    finishUploadCancelled(historyId)
                    return@execute
                }
                val localFile = stagedFile!!
                if (!isUploadSessionReady(verifiedClient, verifiedChatId)) {
                    pauseUploadPreparation(historyId, "Koneksi Telegram berubah saat menyiapkan file. File sumber tetap disimpan; tekan Lanjutkan setelah terhubung.")
                    return@execute
                }
                verifiedClient.send(TdApi.GetChat(verifiedChatId)) { chatResult ->
                    handleUploadChatResult(verifiedClient, verifiedChatId, historyId, localFile, folderId, safeName, chatResult)
                }
            } catch (error: Exception) {
                stagedFile?.delete()
                val message = error.message ?: "File gagal disiapkan untuk upload."
                updateTransferHistory(historyId, status = "FAILED", progress = 0, message = message)
                finishUploadFailure(message, historyId)
            }
        }
    }


    /**
     * Starts an automatic gallery upload through the existing verified-channel
     * pipeline. Only this entry point attaches the backup identity caption;
     * ordinary manual uploads keep their original empty-caption behavior.
     */
    fun uploadAutoBackupFile(uri: Uri, caption: String): String? {
        val snapshot = mutableState.value
        if (snapshot.stage != AuthStage.READY || !snapshot.channelConnected ||
            snapshot.channelChatId == null || client == null || hasActiveTransfers()
        ) return null
        autoBackupCaptionsByUri[uri.toString()] = caption
        uploadFile(uri)
        return readTransferHistory().firstOrNull {
            it.direction == "UPLOAD" && it.status == "RUNNING" && it.sourceUri == uri.toString()
        }?.id.also { historyId ->
            if (historyId == null) autoBackupCaptionsByUri.remove(uri.toString())
        }
    }

    /**
     * A new manual transfer takes priority. Pause the automatic item at a resumable
     * boundary so manual upload/download behavior is never blocked by Auto Backup.
     */
    private fun pauseActiveAutoBackupForManualTransfer() {
        val activeIds = autoBackupHistoryIds.toSet()
        val active = readTransferHistory().firstOrNull {
            it.id in activeIds && it.direction == "UPLOAD" && it.status == "RUNNING"
        } ?: return
        pauseUpload(active.id)
    }

    /** Restores automatic identity/caption when a paused Auto Backup item is resumed. */
    fun retryAutoBackupUpload(historyId: String, caption: String): Boolean {
        autoBackupCaptionsByHistoryId[historyId] = caption
        autoBackupHistoryIds.add(historyId)
        val resumed = retryUpload(historyId)
        if (!resumed) autoBackupHistoryIds.remove(historyId)
        return resumed
    }

    /** Number of active user-initiated transfers, excluding Auto Backup uploads. */
    fun activeManualTransferCount(): Int =
        readTransferHistory().count { it.status == "RUNNING" && it.id !in autoBackupHistoryIds }

    /** True while any manual/automatic transfer or upload preparation is active. */
    fun hasActiveTransfers(): Boolean =
        readTransferHistory().any { it.status == "RUNNING" } ||
            uploadPreparationIds.isNotEmpty() ||
            pendingUploadPaths.isNotEmpty() ||
            currentDownloadFileId != null ||
            pendingDownloadDestinations.isNotEmpty()

    private fun handleUploadChatResult(
        activeClient: Client,
        chatId: Long,
        historyId: String,
        localFile: File,
        folderId: String?,
        safeName: String,
        result: TdApi.Object
    ) {
        if (!isUploadSessionReady(activeClient, chatId)) {
            pauseUploadPreparation(historyId, "Sesi Telegram berubah sebelum upload dimulai. File sumber tetap disimpan; tekan Lanjutkan setelah terhubung.")
            return
        }
        val status = readTransferHistory().firstOrNull { it.id == historyId }?.status
        if (status != "RUNNING") {
            if (status == "CANCELLED") localFile.delete()
            return
        }
        if (cancelledUploadHistoryIds.contains(historyId)) {
            localFile.delete()
            finishUploadCancelled(historyId)
            return
        }
        val chat = result as? TdApi.Chat
        if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
            finishUploadFailure("Channel iOCLOUD tidak valid. Upload dibatalkan.", historyId)
            return
        }
        verifyUploadPublishPermission(chatId) { allowed, errorMessage ->
            if (allowed == null) {
                pauseUploadPreparation(
                    historyId,
                    (errorMessage ?: "Izin channel belum dapat diverifikasi.") + " File sumber tetap disimpan; tekan Lanjutkan setelah koneksi pulih."
                )
            } else {
                handleUploadPermissionResult(activeClient, chatId, historyId, localFile, folderId, safeName, allowed)
            }
        }
    }

    private fun handleUploadPermissionResult(
        activeClient: Client,
        chatId: Long,
        historyId: String,
        localFile: File,
        folderId: String?,
        safeName: String,
        allowed: Boolean
    ) {
        val status = readTransferHistory().firstOrNull { it.id == historyId }?.status
        if (status != "RUNNING") {
            if (status == "CANCELLED") localFile.delete()
            return
        }
        if (cancelledUploadHistoryIds.contains(historyId)) {
            localFile.delete()
            finishUploadCancelled(historyId)
            return
        }
        if (!isUploadSessionReady(activeClient, chatId)) {
            pauseUploadPreparation(historyId, "Sesi atau channel Telegram berubah sebelum pengiriman. File sumber tetap disimpan; tekan Lanjutkan.")
            return
        }
        if (!allowed) {
            finishUploadFailure("Izin admin untuk mengirim file tidak tersedia.", historyId)
            return
        }
        mutableState.value = mutableState.value.copy(uploadMessage = "Mengirim " + safeName + " ke iOCLOUD…")
        runCatching {
            activeClient.send(TdApi.PreliminaryUploadFile(
                TdApi.InputFileLocal(localFile.absolutePath), TdApi.FileTypeDocument(), 32
            )) { result ->
                handleUploadStartResult(activeClient, chatId, historyId, localFile, folderId, safeName, result)
            }
        }.onFailure { error ->
            pauseUploadPreparation(
                historyId,
                "TDLib menolak memulai upload (${error.javaClass.simpleName}): ${error.localizedMessage ?: "kesalahan internal"}. File sumber tetap disimpan; tekan Lanjutkan."
            )
        }
    }

    private fun handleUploadStartResult(
        activeClient: Client,
        chatId: Long,
        historyId: String,
        localFile: File,
        folderId: String?,
        safeName: String,
        result: TdApi.Object
    ) {
        if (!isUploadSessionReady(activeClient, chatId)) {
            pauseUploadPreparation(historyId, "Sesi Telegram atau channel berubah saat TDLib menyiapkan file. File sumber tetap disimpan; tekan Lanjutkan.")
            return
        }
        val file = result as? TdApi.File
        if (file == null) {
            val error = result as? TdApi.Error
            finishUploadFailure(
                "Telegram gagal memulai upload: " + (error?.message ?: "respons file tidak valid"),
                historyId
            )
            return
        }
        updateTransferHistory(historyId, telegramFileId = file.id)
        val uploadState = readTransferHistory().firstOrNull { it.id == historyId }?.status
        if (uploadState != "RUNNING") {
            activeClient.send(TdApi.CancelPreliminaryUploadFile(file.id)) { }
            if (uploadState == "CANCELLED") localFile.delete()
            return
        }
        pendingUploadPaths[file.id] = localFile
        pendingUploadHistoryIds[file.id] = historyId
        if (folderId != null) pendingUploadFolderIds[file.id] = folderId
        else pendingUploadFolderIds.remove(file.id)
        pendingUploadNames[file.id] = safeName
        (uploadCaptureTimesByHistoryId[historyId] ?: captureTimeForUpload(localFile))
            ?.takeIf { it > 0L }?.let { pendingUploadCaptureTimes[file.id] = it }
        autoBackupCaptionsByHistoryId[historyId]?.let { pendingUploadCaptions[file.id] = it }
        uploadPreparationIds.remove(historyId)
        val remote = file.remote
        uploadSampleBytes[file.id] = remote?.uploadedSize ?: 0L
        uploadSampleAt[file.id] = System.currentTimeMillis()
        updateTransferHistory(
            historyId,
            telegramFileId = file.id,
            totalBytes = file.size.toLong().coerceAtLeast(file.expectedSize.toLong()).coerceAtLeast(localFile.length()),
            message = "Mengunggah " + safeName + " ke iOCLOUD…"
        )
        if (remote?.isUploadingCompleted == true) completeUploadFile(file)
        else handleUploadFileUpdate(file)
    }

    /** Downloads an image from the verified channel into private cache for an in-app preview. */
    /** Load a small Telegram thumbnail only when its file row is visible. */
    fun requestThumbnail(fileId: String) {
        val snapshot = mutableState.value
        val record = snapshot.channelFiles.firstOrNull { it.id == fileId } ?: return
        val thumbnailId = record.thumbnailFileId ?: run {
            if (record.mimeType.startsWith("image/")) requestGeneratedImageThumbnail(record)
            return
        }
        if (!snapshot.channelConnected) return
        val context = appContext ?: return
        val directory = File(context.cacheDir, "iocloud/thumbnails")
        if (!directory.exists() && !directory.mkdirs()) return
        val cacheName = java.security.MessageDigest.getInstance("SHA-256")
            .digest(fileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) } + ".jpg"
        val target = File(directory, cacheName)
        val legacyTarget = File(directory, fileId.hashCode().toString() + ".jpg")
        val statePath = snapshot.thumbnailPaths[fileId]
        if (statePath != null && File(statePath).isFile && File(statePath).length() > 0L) {
            File(statePath).setLastModified(System.currentTimeMillis())
            return
        }
        val cachedTarget = when {
            target.isFile && target.length() > 0L -> target
            legacyTarget.isFile && legacyTarget.length() > 0L -> legacyTarget
            else -> null
        }
        if (cachedTarget != null) {
            cachedTarget.setLastModified(System.currentTimeMillis())
            mutableState.value = mutableState.value.copy(
                thumbnailPaths = mutableState.value.thumbnailPaths + (fileId to cachedTarget.absolutePath)
            )
            return
        }
        val activeClient = client ?: return
        val existingPending = pendingThumbnailFiles[thumbnailId]
        if (existingPending != null) {
            if (existingPending.none { it.first == fileId }) existingPending.add(fileId to target)
            return
        }
        val pendingTargets = java.util.concurrent.CopyOnWriteArrayList<Pair<String, File>>()
        pendingTargets.add(fileId to target)
        val racedPending = pendingThumbnailFiles.putIfAbsent(thumbnailId, pendingTargets)
        if (racedPending != null) {
            if (racedPending.none { it.first == fileId }) racedPending.add(fileId to target)
            return
        }
        activeClient.send(TdApi.DownloadFile(thumbnailId, 1, 0L, 0L, false)) { result ->
            val file = result as? TdApi.File
            when {
                file == null -> {
                    pendingThumbnailFiles.remove(thumbnailId, pendingTargets)
                    pendingTargets.forEach { it.second.delete() }
                }
                file.local?.isDownloadingCompleted == true -> completeThumbnail(file)
                file.local?.let { !it.canBeDownloaded && !it.isDownloadingActive } == true -> {
                    pendingThumbnailFiles.remove(thumbnailId, pendingTargets)
                    pendingTargets.forEach { it.second.delete() }
                }
            }
        }
    }

    private fun requestGeneratedImageThumbnail(record: CloudFileRecord) {
        val context = appContext ?: return
        val activeClient = client ?: return
        if (!mutableState.value.channelConnected || record.telegramFileId <= 0) return
        val directory = File(context.cacheDir, "iocloud/thumbnails")
        if (!directory.exists() && !directory.mkdirs()) return
        val cacheName = java.security.MessageDigest.getInstance("SHA-256")
            .digest(record.id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) } + ".jpg"
        val target = File(directory, cacheName)
        if (target.isFile && target.length() > 0L) {
            mutableState.value = mutableState.value.copy(
                thumbnailPaths = mutableState.value.thumbnailPaths + (record.id to target.absolutePath)
            )
            return
        }
        if (pendingThumbnailFiles.containsKey(record.telegramFileId)) return
        val targets = java.util.concurrent.CopyOnWriteArrayList<Pair<String, File>>()
        targets.add(record.id to target)
        if (pendingThumbnailFiles.putIfAbsent(record.telegramFileId, targets) != null) return
        generatedThumbnailFileIds.add(record.telegramFileId)
        activeClient.send(TdApi.DownloadFile(record.telegramFileId, 1, 0L, 0L, false)) { result ->
            val file = result as? TdApi.File
            when {
                file == null || file.local?.let { !it.canBeDownloaded && !it.isDownloadingActive && !it.isDownloadingCompleted } == true -> {
                    pendingThumbnailFiles.remove(record.telegramFileId, targets)
                    generatedThumbnailFileIds.remove(record.telegramFileId)
                    targets.forEach { it.second.delete() }
                }
                file.local?.isDownloadingCompleted == true -> completeThumbnail(file)
            }
        }
    }

    private fun trimThumbnailCache(directory: File?, maxFiles: Int = 80) {
        if (directory == null || !directory.isDirectory) return
        // Ambil timestamp sekali sebelum sorting. Membaca lastModified() dari
        // comparator secara berulang dapat menghasilkan urutan yang berubah bila
        // thumbnail lain sedang ditulis pada saat yang sama (TimSort contract crash).
        val files = directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile }
            ?.map { file -> file to file.lastModified() }
            ?.toList()
            ?.sortedWith(
                compareByDescending<Pair<File, Long>> { it.second }
                    .thenBy { it.first.name }
            )
            ?.map { it.first }
            ?: return
        val evicted = files.drop(maxFiles)
        evicted.forEach { it.delete() }
        if (evicted.isNotEmpty()) {
            val validPaths = mutableState.value.thumbnailPaths.filterValues { File(it).isFile }
            mutableState.value = mutableState.value.copy(thumbnailPaths = validPaths)
        }
    }

    private fun completeThumbnail(file: TdApi.File) {
        val pendingTargets = pendingThumbnailFiles.remove(file.id) ?: return
        val generateImage = generatedThumbnailFileIds.remove(file.id)
        Thread {
            val source = File(file.local?.path.orEmpty())
            val completedPaths = mutableMapOf<String, String>()
            pendingTargets.forEach { (recordId, target) ->
                runCatching {
                    check(source.isFile && source.length() > 0L) { "Thumbnail Telegram tidak ditemukan." }
                    if (generateImage) {
                        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(source.absolutePath, options)
                        var sample = 1
                        while (options.outWidth / sample > 512 || options.outHeight / sample > 512) sample *= 2
                        val bitmap = android.graphics.BitmapFactory.decodeFile(
                            source.absolutePath,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                        ) ?: error("File gambar tidak dapat dibaca untuk thumbnail.")
                        try {
                            target.outputStream().use { output ->
                                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, output)) {
                                    "Thumbnail gambar gagal dibuat."
                                }
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    } else {
                        source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    }
                    check(target.isFile && target.length() > 0L) { "Cache thumbnail gagal disimpan." }
                    target.setLastModified(System.currentTimeMillis())
                    completedPaths[recordId] = target.absolutePath
                }.onFailure { target.delete() }
            }
            if (completedPaths.isNotEmpty()) {
                trimThumbnailCache(pendingTargets.firstOrNull()?.second?.parentFile)
                mutableState.value = mutableState.value.copy(
                    thumbnailPaths = mutableState.value.thumbnailPaths + completedPaths
                )
            }
        }.start()
    }
    fun previewImage(fileId: String) = previewMedia(fileId)

    fun previewMedia(fileId: String) {
        val current = mutableState.value
        val activeClient = client ?: return
        val chatId = current.channelChatId ?: return
        val record = current.channelFiles.firstOrNull { it.id == fileId } ?: return
        if (!current.channelConnected || record.deletedAt != null || !(record.mimeType.startsWith("image/") || record.mimeType.startsWith("video/") || record.mimeType.startsWith("audio/"))) return
        if (current.isDownloadingFile) return
        if (record.mimeType.startsWith("video/") || record.mimeType.startsWith("audio/")) {
            val requestToken = ++previewGeneration
            activeClient.send(TdApi.GetChat(chatId)) { chatResult ->
                val chat = chatResult as? TdApi.Chat
                if (requestToken != previewGeneration) return@send
                if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
                    mutableState.value = mutableState.value.copy(previewMessage = "Channel iOCLOUD tidak valid. Streaming dibatalkan.")
                    return@send
                }
                // Resolve the authoritative media object from its channel message.
                // TDLib file IDs cached from an older session may no longer be usable.
                activeClient.send(TdApi.GetMessage(chatId, record.telegramMessageId)) { messageResult ->
                    if (requestToken != previewGeneration) return@send
                    val message = messageResult as? TdApi.Message
                    val resolved = message
                        ?.takeIf { it.chatId == chatId && it.id == record.telegramMessageId }
                        ?.let(::toCloudFileRecord)
                    if (resolved == null || !(resolved.mimeType.startsWith("video/") || resolved.mimeType.startsWith("audio/")) || resolved.mimeType.substringBefore('/') != record.mimeType.substringBefore('/')) {
                        val error = messageResult as? TdApi.Error
                        mutableState.value = mutableState.value.copy(
                            previewMessage = error?.let { "Pesan video tidak dapat dibaca (${it.code}): ${it.message}" }
                                ?: "Pesan video sumber tidak tersedia atau bukan media video."
                        )
                        return@send
                    }
                    val playable = resolved.copy(
                        fileName = record.fileName,
                        folderId = record.folderId,
                        deletedAt = record.deletedAt
                    )
                    // Preview is read-only: use the freshly resolved TDLib file reference
                    // for playback, but never mutate the channel index from this path.
                    mutableState.value = mutableState.value.copy(
                        previewImagePath = null, previewVideoFileId = playable.telegramFileId,
                        previewVideoSizeBytes = playable.sizeBytes, previewVideoChatId = chatId,
                        previewVideoMessageId = playable.telegramMessageId, previewMimeType = playable.mimeType,
                        previewFileName = playable.fileName, previewMessage = ""
                    )
                }
            }
            return
        }
        val context = appContext ?: return
        val requestToken = ++previewGeneration
        val cacheDir = File(context.cacheDir, "iocloud/previews")
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            mutableState.value = current.copy(previewMessage = "Cache preview tidak dapat dibuat.")
            return
        }
        val safeName = record.fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "media" }
        val cacheKey = "${record.id.hashCode()}_${record.telegramMessageId}_${record.telegramFileId}_${record.sizeBytes}"
        val target = File(cacheDir, cacheKey + "_" + safeName)
        mutableState.value = current.copy(
            isDownloadingFile = true, downloadProgress = 0,
            downloadMessage = "Menyiapkan pratinjau media…", previewMessage = ""
        )
        activeClient.send(TdApi.GetChat(chatId)) { chatResult ->
            val chat = chatResult as? TdApi.Chat
            if (requestToken != previewGeneration) return@send
            if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
                finishDownloadFailure("Channel iOCLOUD tidak valid. Preview dibatalkan.")
                return@send
            }
            // Refresh the message before preview so stale TDLib file IDs in the
            // local index do not silently make an otherwise valid file unopenable.
            activeClient.send(TdApi.GetMessage(chatId, record.telegramMessageId)) { messageResult ->
                if (requestToken != previewGeneration) return@send
                val message = messageResult as? TdApi.Message
                val resolved = message
                    ?.takeIf { it.chatId == chatId && it.id == record.telegramMessageId }
                    ?.let(::toCloudFileRecord)
                if (resolved == null) {
                    finishDownloadFailure(
                        (messageResult as? TdApi.Error)?.message
                            ?: "Pesan Telegram sumber tidak tersedia. Sinkronkan ulang channel."
                    )
                    return@send
                }
                val playable = resolved.copy(
                    fileName = record.fileName,
                    folderId = record.folderId,
                    deletedAt = record.deletedAt
                )
                // Preview is read-only: use the freshly resolved TDLib file reference
                // for downloading, but never re-index the same Telegram message here.
                if (target.isFile && target.length() > 0L && playable.sizeBytes > 0L && target.length() == playable.sizeBytes) {
                    recoverCaptureTimeFromPreview(record.id, target)
                    mutableState.value = mutableState.value.copy(
                        isDownloadingFile = false, downloadProgress = 100,
                        downloadMessage = "Pratinjau dibuka dari cache.",
                        previewImagePath = target.absolutePath,
                        previewMimeType = playable.mimeType,
                        previewFileName = playable.fileName,
                        previewMessage = ""
                    )
                    return@send
                }
                // Show the already-cached Telegram thumbnail immediately while the
                // original image is fetched into the persistent preview cache.
                val thumbnailPath = mutableState.value.thumbnailPaths[record.id]
                    ?.takeIf { path -> File(path).isFile && File(path).length() > 0L }
                mutableState.value = mutableState.value.copy(
                    previewImagePath = thumbnailPath,
                    previewMimeType = playable.mimeType,
                    previewFileName = playable.fileName,
                    previewMessage = if (thumbnailPath != null) "Menampilkan thumbnail sambil memuat gambar asli…" else ""
                )
                pendingPreviewFiles[playable.telegramFileId] = target
                pendingPreviewMetadata[playable.telegramFileId] = playable.mimeType to playable.fileName
                pendingPreviewTokens[playable.telegramFileId] = requestToken
                activeClient.send(TdApi.DownloadFile(playable.telegramFileId, 16, 0L, 0L, false)) { result ->
                    val file = result as? TdApi.File
                    if (file == null) {
                        pendingPreviewFiles.remove(playable.telegramFileId)
                        pendingPreviewMetadata.remove(playable.telegramFileId)
                        pendingPreviewTokens.remove(playable.telegramFileId)
                        finishDownloadFailure((result as? TdApi.Error)?.message ?: "Gagal mengambil gambar.")
                    } else if (file.local?.isDownloadingCompleted == true) {
                        completePreview(file)
                    } else if (file.local?.let { !it.canBeDownloaded && !it.isDownloadingActive } == true) {
                        pendingPreviewFiles.remove(playable.telegramFileId)
                        pendingPreviewMetadata.remove(playable.telegramFileId)
                        pendingPreviewTokens.remove(playable.telegramFileId)
                        finishDownloadFailure("Gambar tidak tersedia untuk diunduh dari Telegram.")
                    } else {
                        mutableState.value = mutableState.value.copy(
                            isDownloadingFile = true, downloadMessage = "Mengunduh media untuk pratinjau…"
                        )
                    }
                }
            }
        }
    }

    /** Re-resolve the exact source message before playback, as NSiO does. */
    fun resolvePlaybackFileIdBlocking(chatId: Long, messageId: Long, expectedFileId: Int): Int {
        if (chatId == 0L || messageId <= 0L || expectedFileId <= 0) {
            throw IOException("Identitas pesan video Telegram tidak lengkap.")
        }
        val message = sendVideoRequestBlocking(TdApi.GetMessage(chatId, messageId))
        if (message.chatId != chatId || message.id != messageId) {
            throw IOException("Pesan sumber tidak cocok dengan file yang akan diputar.")
        }
        val actualFile = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video?.video
            is TdApi.MessageAnimation -> content.animation?.animation
            is TdApi.MessageVideoNote -> content.videoNote?.video
            is TdApi.MessageAudio -> content.audio?.audio
            is TdApi.MessageVoiceNote -> content.voiceNote?.voice
            is TdApi.MessageDocument -> content.document?.document
            else -> null
        } ?: throw IOException("Pesan Telegram asal sudah tidak berisi media yang dapat diputar.")
        if (actualFile.id <= 0) throw IOException("TDLib tidak memberikan ID file media yang valid.")
        return actualFile.id
    }

    /** Blocking TDLib helpers used only by the Media3 streaming upstream. */
    fun getFileBlocking(fileId: Int): TdApi.File =
        sendVideoRequestBlocking(TdApi.GetFile(fileId))

    fun readFileRangeBlocking(fileId: Int, offset: Long, limit: Long): ByteArray {
        require(fileId > 0 && offset >= 0L && limit > 0L) { "Rentang file Telegram tidak valid." }
        val permit = videoRangePermits[(fileId and Int.MAX_VALUE) % videoRangePermits.size]
        try {
            permit.acquire()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Pembacaan video Telegram dibatalkan sebelum dimulai.", interrupted)
        }
        try {
            val current = getFileBlocking(fileId)
            val local = current.local
            val path = local.path.takeIf { it.isNotBlank() }?.let(::File)
            if (local.isDownloadingCompleted && path?.isFile == true &&
                (current.size <= 0L || path.length() >= current.size)
            ) {
                if (offset >= path.length()) return ByteArray(0)
                return RandomAccessFile(path, "r").use { input ->
                    input.seek(offset)
                    val count = minOf(limit, path.length() - offset, Int.MAX_VALUE.toLong()).toInt()
                    ByteArray(count).also(input::readFully)
                }
            }
            val requested = sendVideoRequestBlocking(
                TdApi.DownloadFile(fileId, 32, offset, limit, true)
            )
            val resultLocal = requested.local
            val resultPath = resultLocal.path.takeIf { it.isNotBlank() }?.let(::File)
                ?: throw IOException("TDLib belum menyediakan lokasi sementara video.")
            if (!resultPath.isFile) throw IOException("File sementara video Telegram tidak ditemukan.")
            val available = TelegramFileRangeMath.availablePrefix(
                resultLocal.downloadedPrefixSize,
                resultPath.length(),
                resultLocal.isDownloadingCompleted
            )
            return TelegramFileRangeMath.readAvailableRange(
                path = resultPath,
                offset = offset,
                downloadOffset = resultLocal.downloadOffset,
                availablePrefix = available,
                limit = limit,
                downloadCompleted = resultLocal.isDownloadingCompleted
            )
        } finally {
            permit.release()
        }
    }

    private fun <T : TdApi.Object> sendVideoRequestBlocking(
        request: TdApi.Function<T>,
        timeoutSeconds: Long = 60L
    ): T {
        val activeClient = client ?: throw IOException("Sesi Telegram belum siap untuk streaming.")
        val generation = clientGeneration
        val latch = CountDownLatch(1)
        val response = AtomicReference<TdApi.Object?>()
        activeClient.send(request) { result ->
            response.set(result)
            latch.countDown()
        }
        val completed = try {
            latch.await(timeoutSeconds, TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Permintaan rentang video Telegram dibatalkan.", interrupted)
        }
        if (!completed) throw IOException("TDLib melewati batas waktu saat membaca rentang video.")
        if (generation != clientGeneration || client !== activeClient) {
            throw IOException("Sesi Telegram berubah saat streaming berlangsung.")
        }
        return when (val result = response.get()) {
            is TdApi.Error -> throw IOException("TDLib ${result.code}: ${result.message}")
            null -> throw IOException("TDLib tidak mengembalikan respons untuk rentang video.")
            else -> {
                @Suppress("UNCHECKED_CAST")
                (result as? T) ?: throw IOException("Jenis respons TDLib tidak sesuai untuk streaming.")
            }
        }
    }

    private fun trimPreviewCache(directory: File, keep: File) {
        val files = directory.listFiles()?.filter { it.isFile } ?: return
        var totalBytes = files.sumOf { it.length() }
        val maxBytes = 512L * 1024L * 1024L
        files.asSequence()
            .filter { it != keep }
            .sortedBy { it.lastModified() }
            .forEach { cached ->
                if (totalBytes <= maxBytes) return
                val length = cached.length()
                if (cached.delete()) totalBytes = (totalBytes - length).coerceAtLeast(0L)
            }
    }

    private fun completePreview(file: TdApi.File) {
        val target = pendingPreviewFiles.remove(file.id) ?: return
        val requestToken = pendingPreviewTokens.remove(file.id) ?: previewGeneration
        Thread {
            try {
                val source = File(file.local?.path.orEmpty())
                check(source.isFile && source.length() > 0L) { "File media hasil unduhan tidak ditemukan." }
                source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                target.setLastModified(System.currentTimeMillis())
                target.parentFile?.let { trimPreviewCache(it, target) }
                val metadata = pendingPreviewMetadata.remove(file.id)
                if (requestToken != previewGeneration) {
                    target.delete()
                    return@Thread
                }
                val previewRecordId = mutableState.value.channelFiles.firstOrNull {
                    it.telegramFileId == file.id
                }?.id
                if (previewRecordId != null) recoverCaptureTimeFromPreview(previewRecordId, target)
                mutableState.value = mutableState.value.copy(
                    isDownloadingFile = false, downloadProgress = 100,
                    downloadMessage = "Pratinjau siap.", previewImagePath = target.absolutePath,
                    previewMimeType = metadata?.first ?: "application/octet-stream",
                    previewFileName = metadata?.second ?: target.name,
                    previewMessage = ""
                )
            } catch (error: Exception) {
                pendingPreviewMetadata.remove(file.id)
                pendingPreviewTokens.remove(file.id)
                target.delete()
                finishDownloadFailure(error.message ?: "Media gagal disiapkan untuk pratinjau.")
            }
        }.start()
    }

    fun downloadFile(fileId: String, destinationUri: Uri? = null, existingHistoryId: String? = null) {
        val current = mutableState.value
        val activeClient = client ?: return
        val chatId = current.channelChatId ?: return
        val record = current.channelFiles.firstOrNull { it.id == fileId } ?: return
        if (!current.channelConnected || record.deletedAt != null || current.isDownloadingFile) return
        pauseActiveAutoBackupForManualTransfer()
        val context = appContext ?: return
        val targetUri = try {
            destinationUri ?: DownloadLocationManager.createDestination(context, record.fileName, record.mimeType)
        } catch (error: Exception) {
            mutableState.value = current.copy(downloadMessage = error.message ?: "Folder tujuan download gagal dibuat.")
            return
        }
        currentDownloadFileId = record.telegramFileId
        currentDownloadName = record.fileName
        lastDownloadSampleBytes = 0L
        lastDownloadSampleAt = System.currentTimeMillis()
        mutableState.value = current.copy(
            isDownloadingFile = true, downloadProgress = 0,
            downloadMessage = "Memeriksa channel sebelum mengunduh...",
            downloadFileName = record.fileName, downloadSpeedBytesPerSecond = 0L,
            downloadEtaSeconds = null, downloadDownloadedBytes = 0L,
            downloadTotalBytes = record.sizeBytes
        )
        activeClient.send(TdApi.GetChat(chatId)) { chatResult ->
            val chat = chatResult as? TdApi.Chat
            if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
                DownloadLocationManager.discard(context, targetUri)
                existingHistoryId?.let { historyId ->
                    updateTransferHistory(
                        historyId,
                        status = "FAILED",
                        message = "Channel iOCLOUD tidak valid. Download dibatalkan.",
                        clearDestinationUri = true
                    )
                }
                finishDownloadFailure("Channel iOCLOUD tidak valid. Download dibatalkan.")
                return@send
            }
            val historyId = existingHistoryId ?: java.util.UUID.randomUUID().toString()
            pendingDownloadHistoryIds[record.telegramFileId] = historyId
            val historyItem = TransferHistoryItem(
                historyId, "DOWNLOAD", record.fileName, record.id, "RUNNING", 0,
                "Menyiapkan download…", System.currentTimeMillis(), targetUri.toString()
            )
            if (existingHistoryId == null) addTransferHistory(historyItem)
            else updateTransferHistory(historyId, status = "RUNNING", message = "Melanjutkan unduhan yang tersimpan.")
            pendingDownloadDestinations[record.telegramFileId] = targetUri
            appContext?.let { context -> runCatching { dev.andikune.iocloud.data.transfer.TransferForegroundService.start(context, record.fileName, 0, 0L, null) } }
            activeClient.send(TdApi.DownloadFile(record.telegramFileId, 32, 0L, 0L, false)) downloadResult@{ result ->
                if (currentDownloadFileId != record.telegramFileId || !pendingDownloadDestinations.containsKey(record.telegramFileId)) {
                    activeClient.send(TdApi.CancelDownloadFile(record.telegramFileId, false)) { }
                    return@downloadResult
                }
                val file = result as? TdApi.File
                if (file == null) {
                    pendingDownloadDestinations.remove(record.telegramFileId)?.let { DownloadLocationManager.discard(context, it) }
                    val error = result as? TdApi.Error
                    val message = error?.message?.let { "Telegram gagal mengunduh: " + it } ?: "Telegram tidak mengembalikan file download."
                    pendingDownloadHistoryIds.remove(record.telegramFileId)?.let { updateTransferHistory(it, status = "FAILED", progress = mutableState.value.downloadProgress, message = message, clearDestinationUri = true) }
                    finishDownloadFailure(message)
                } else if (file.local?.isDownloadingCompleted == true) {
                    completeDownload(file)
                } else if (file.local?.let { !it.canBeDownloaded && !it.isDownloadingActive } == true) {
                    pendingDownloadDestinations.remove(record.telegramFileId)?.let { DownloadLocationManager.discard(context, it) }
                    val message = "Telegram tidak menyediakan salinan file yang dapat diunduh. Sinkronkan ulang channel lalu coba lagi."
                    pendingDownloadHistoryIds.remove(record.telegramFileId)?.let { updateTransferHistory(it, status = "FAILED", progress = 0, message = message, clearDestinationUri = true) }
                    finishDownloadFailure(message)
                } else {
                    mutableState.value = mutableState.value.copy(
                        isDownloadingFile = true,
                        downloadMessage = "Mengunduh " + record.fileName + " dari iOCLOUD..."
                    )
                }
            }
        }
    }

    private fun handleDownloadFileUpdate(file: TdApi.File) {
        if (pendingProfilePhotoFiles.containsKey(file.id)) {
            handleProfilePhotoFile(file)
            return
        }
        val local = file.local ?: return
        if (pendingThumbnailFiles.containsKey(file.id)) {
            if (local.isDownloadingCompleted) completeThumbnail(file)
            else if (!local.canBeDownloaded && !local.isDownloadingActive) {
                pendingThumbnailFiles.remove(file.id)?.forEach { it.second.delete() }
            }
            return
        }
        if (pendingPreviewFiles.containsKey(file.id)) {
            if (local.isDownloadingCompleted) completePreview(file)
            else if (!local.canBeDownloaded && !local.isDownloadingActive) {
                pendingPreviewFiles.remove(file.id)
                pendingPreviewMetadata.remove(file.id)
                pendingPreviewTokens.remove(file.id)
                finishDownloadFailure("Preview media gagal karena file tidak tersedia.")
            } else {
                val total = file.size.coerceAtLeast(file.expectedSize).coerceAtLeast(1L)
                val progress = ((local.downloadedSize * 100L) / total).toInt().coerceIn(0, 100)
                mutableState.value = mutableState.value.copy(downloadProgress = progress)
            }
            return
        }
        if (!pendingDownloadDestinations.containsKey(file.id)) return
        val total = file.size.coerceAtLeast(file.expectedSize).coerceAtLeast(1L)
        val downloaded = local.downloadedSize.coerceAtLeast(0L)
        val progress = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
        val now = System.currentTimeMillis()
        val elapsed = (now - lastDownloadSampleAt).coerceAtLeast(1L)
        val delta = (downloaded - lastDownloadSampleBytes).coerceAtLeast(0L)
        val speed = if (elapsed >= 700L) delta * 1000L / elapsed else mutableState.value.downloadSpeedBytesPerSecond
        if (elapsed >= 700L) {
            lastDownloadSampleBytes = downloaded
            lastDownloadSampleAt = now
        }
        val remaining = (total - downloaded).coerceAtLeast(0L)
        val eta = if (speed > 0L && remaining > 0L) remaining / speed else null
        val name = currentDownloadName.ifBlank { mutableState.value.downloadFileName.ifBlank { "File iOCLOUD" } }
        runCatching { appContext?.let { dev.andikune.iocloud.data.transfer.TransferForegroundService.start(it, name, progress, speed, eta) } }
        if (local.isDownloadingCompleted) {
            completeDownload(file)
        } else if (!local.canBeDownloaded && !local.isDownloadingActive) {
            pendingDownloadDestinations.remove(file.id)?.let { destination ->
                appContext?.let { DownloadLocationManager.discard(it, destination) }
            }
            pendingDownloadHistoryIds.remove(file.id)?.let {
                updateTransferHistory(it, status = "FAILED", progress = progress, message = "Download dihentikan Telegram karena file tidak lagi tersedia.", clearDestinationUri = true)
            }
            finishDownloadFailure("Download dihentikan Telegram karena file tidak lagi tersedia.")
        } else {
            pendingDownloadHistoryIds[file.id]?.let { updateTransferHistory(it, progress = progress, message = "Mengunduh… $progress%") }
            mutableState.value = mutableState.value.copy(
                isDownloadingFile = true,
                downloadProgress = progress,
                downloadMessage = "Mengunduh " + name,
                downloadFileName = name,
                downloadSpeedBytesPerSecond = speed,
                downloadEtaSeconds = eta,
                downloadDownloadedBytes = downloaded,
                downloadTotalBytes = total
            )
        }
    }

    private fun completeDownload(file: TdApi.File) {
        if (pendingPreviewFiles.containsKey(file.id)) {
            completePreview(file)
            return
        }
        val destination = pendingDownloadDestinations.remove(file.id) ?: return
        val context = appContext ?: run {
            finishDownloadFailure("Penyimpanan perangkat tidak tersedia.")
            return
        }
        Thread {
            try {
                val source = File(file.local?.path.orEmpty())
                check(source.isFile && source.length() > 0L) { "File hasil download Telegram tidak ditemukan." }
                val output = context.contentResolver.openOutputStream(destination, "w") ?: error("Lokasi tujuan tidak dapat dibuka.")
                source.inputStream().use { input -> output.use { target -> input.copyTo(target) } }
                DownloadLocationManager.publish(context, destination)
                pendingDownloadHistoryIds.remove(file.id)?.let { updateTransferHistory(it, status = "COMPLETED", progress = 100, message = "Download selesai.") }
                currentDownloadFileId = null
                syncTransferForegroundNotification()
                mutableState.value = mutableState.value.copy(
                    isDownloadingFile = false, downloadProgress = 100,
                    downloadMessage = "Download selesai dan file siap digunakan.",
                    downloadSpeedBytesPerSecond = 0L, downloadEtaSeconds = 0L
                )
            } catch (error: Exception) {
                // Remove incomplete destination placeholders; retry creates a clean destination.
                DownloadLocationManager.discard(context, destination)
                pendingDownloadHistoryIds.remove(file.id)?.let { historyId ->
                    updateTransferHistory(
                        historyId,
                        status = "FAILED",
                        progress = mutableState.value.downloadProgress,
                        message = error.message ?: "File gagal disimpan ke perangkat.",
                        clearDestinationUri = true
                    )
                }
                finishDownloadFailure(error.message ?: "File gagal disimpan ke perangkat.")
            }
        }.start()
    }

    fun dismissImagePreview() {
        previewGeneration += 1L
        val activeClient = client
        pendingPreviewFiles.keys().toList().forEach { fileId ->
            pendingPreviewFiles.remove(fileId)?.delete()
            pendingPreviewMetadata.remove(fileId)
            pendingPreviewTokens.remove(fileId)
            activeClient?.send(TdApi.CancelDownloadFile(fileId, false)) { }
        }
        val path = mutableState.value.previewImagePath
        // Keep completed previews in the bounded app cache for subsequent opens.
        // Incomplete downloads are still cancelled and removed above.
        mutableState.value = mutableState.value.copy(
            previewImagePath = null, previewVideoFileId = null, previewVideoSizeBytes = 0L,
            previewVideoChatId = null, previewVideoMessageId = null,
            previewMimeType = "", previewFileName = "", previewMessage = "",
            isDownloadingFile = if (currentDownloadFileId == null) false else mutableState.value.isDownloadingFile,
            downloadProgress = if (currentDownloadFileId == null) 0 else mutableState.value.downloadProgress,
            downloadMessage = if (currentDownloadFileId == null) "" else mutableState.value.downloadMessage
        )
    }

    private fun finishDownloadFailure(message: String) {
        currentDownloadFileId = null
        pendingDownloadHistoryIds.entries.toList().forEach { entry ->
            pendingDownloadHistoryIds.remove(entry.key)
            updateTransferHistory(entry.value, status = "FAILED", progress = 0, message = message)
        }
        syncTransferForegroundNotification()
        mutableState.value = mutableState.value.copy(
            isDownloadingFile = false, downloadMessage = message,
            downloadSpeedBytesPerSecond = 0L, downloadEtaSeconds = null
        )
    }

    private fun completeUploadFile(file: TdApi.File) {
        val historyId = pendingUploadHistoryIds[file.id] ?: return
        if (finalizingUploadFileIds.putIfAbsent(file.id, true) != null) return
        val token = uploadFinalizationSequence.incrementAndGet()
        uploadFinalizationTokens[file.id] = token
        val activeClient = client ?: run {
            releaseUploadFinalization(file.id, token)
            updateTransferHistory(historyId, status = "PAUSED", message = "Upload selesai di cloud; menunggu koneksi untuk menyimpan ke channel.")
            return
        }
        val chatId = mutableState.value.channelChatId ?: run {
            releaseUploadFinalization(file.id, token)
            updateTransferHistory(historyId, status = "PAUSED", message = "Channel belum siap. Tekan Lanjutkan.")
            return
        }
        if (!isUploadSessionReady(activeClient, chatId) ||
            readTransferHistory().firstOrNull { it.id == historyId }?.status != "RUNNING" ||
            cancelledUploadHistoryIds.containsKey(historyId)
        ) {
            releaseUploadFinalization(file.id, token)
            updateTransferHistory(historyId, status = "PAUSED", message = "Sesi atau channel belum siap. File lokal dipertahankan; lanjutkan setelah terhubung.")
            return
        }

        // Reconcile recent channel history before retrying a send whose previous
        // callback may have been lost during a disconnect or process interruption.
        val remoteUniqueId = file.remote?.uniqueId?.takeIf { it.isNotBlank() }
        if (remoteUniqueId == null) {
            sendCompletedUploadMessage(activeClient, chatId, historyId, file, token)
            return
        }
        runCatching {
            activeClient.send(TdApi.GetChatHistory(chatId, 0L, 0, 100, false)) { result ->
                if (uploadFinalizationTokens[file.id] != token) return@send
                if (!isUploadSessionReady(activeClient, chatId)) {
                    releaseUploadFinalization(file.id, token)
                    updateTransferHistory(historyId, status = "PAUSED", message = "Koneksi berubah saat memeriksa hasil upload. File lokal dipertahankan.")
                    return@send
                }
                val history = result as? TdApi.Messages
                if (history == null) {
                    releaseUploadFinalization(file.id, token)
                    val error = result as? TdApi.Error
                    updateTransferHistory(historyId, status = "PAUSED",
                        message = "Belum dapat memastikan apakah Telegram sudah menerima file: " + (error?.message ?: "riwayat tidak tersedia") + ". Lanjutkan untuk memeriksa kembali.")
                    return@send
                }
                val existing = history.messages.orEmpty().firstOrNull { message ->
                    message.chatId == chatId && toCloudFileRecord(message)?.remoteUniqueId == remoteUniqueId
                }
                if (existing != null) {
                    handleUploadMessageResult(file, historyId, token, chatId, existing, deleteStaleMessage = false)
                } else {
                    sendCompletedUploadMessage(activeClient, chatId, historyId, file, token)
                }
            }
        }.onFailure { error ->
            releaseUploadFinalization(file.id, token)
            updateTransferHistory(historyId, status = "PAUSED",
                message = "Pemeriksaan status upload gagal (${error.javaClass.simpleName}). File lokal dipertahankan.")
        }
    }

    private fun sendCompletedUploadMessage(
        activeClient: Client, chatId: Long, historyId: String, file: TdApi.File, token: Long
    ) {
        if (uploadFinalizationTokens[file.id] != token ||
            !isUploadSessionReady(activeClient, chatId) ||
            readTransferHistory().firstOrNull { it.id == historyId }?.status != "RUNNING"
        ) {
            releaseUploadFinalization(file.id, token)
            return
        }
        val document = TdApi.InputDocument(TdApi.InputFileId(file.id), null, false)
        val existingCaption = pendingUploadCaptions[file.id].orEmpty()
        val hasOriginalCaptureTime = Regex("(?m)^iOCLOUD_CAPTURE_TIME=\\d+$")
            .containsMatchIn(existingCaption)
        val captionText = listOfNotNull(
            existingCaption.takeIf { it.isNotBlank() },
            pendingUploadCaptureTimes[file.id]
                ?.takeUnless { hasOriginalCaptureTime }
                ?.let { "iOCLOUD_CAPTURE_TIME=$it" }
        ).joinToString("\n").takeIf { it.isNotBlank() }
        val caption = captionText?.let { TdApi.FormattedText(it, emptyArray()) }
        runCatching {
            activeClient.send(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageDocument(document, caption))) { result ->
                handleUploadMessageResult(file, historyId, token, chatId, result, deleteStaleMessage = true)
            }
        }.onFailure { error ->
            releaseUploadFinalization(file.id, token)
            updateTransferHistory(historyId, status = "PAUSED",
                message = "TDLib gagal mengirim pesan (${error.javaClass.simpleName}). File lokal dipertahankan; lanjutkan untuk memeriksa status sebelum mencoba ulang.")
        }
    }

    private fun captureTimeForUpload(file: File): Long? {
        val context = appContext ?: return null
        return runCatching {
            HighlightsGrouping.readCaptureTime(context, Uri.fromFile(file).toString())
        }.getOrNull()?.takeIf { it > 0L }
    }

    private fun releaseUploadFinalization(fileId: Int, token: Long) {
        uploadFinalizationTokens.remove(fileId, token)
        finalizingUploadFileIds.remove(fileId)
    }

    private fun handleUploadMessageResult(
        file: TdApi.File, historyId: String, token: Long, chatId: Long,
        result: TdApi.Object, deleteStaleMessage: Boolean
    ) {
        val message = result as? TdApi.Message
        if (uploadFinalizationTokens[file.id] != token) {
            if (deleteStaleMessage && message != null) deleteChannelMessageIfVerified(chatId, message.id)
            return
        }
        releaseUploadFinalization(file.id, token)
        val status = readTransferHistory().firstOrNull { it.id == historyId }?.status
        if (status == "CANCELLED" || cancelledUploadHistoryIds.containsKey(historyId)) {
            if (deleteStaleMessage && message != null) deleteChannelMessageIfVerified(chatId, message.id)
            pendingUploadPaths.remove(file.id)?.delete()
            pendingUploadHistoryIds.remove(file.id)
            pendingUploadFolderIds.remove(file.id)
            pendingUploadNames.remove(file.id)
            pendingUploadCaptions.remove(file.id)
            pendingUploadCaptureTimes.remove(file.id)
            cancelledUploadHistoryIds.remove(historyId)
            return
        }
        if (status == "PAUSED") {
            if (deleteStaleMessage && message != null) deleteChannelMessageIfVerified(chatId, message.id)
            updateTransferHistory(historyId, status = "PAUSED", message = "Upload dijeda sebelum penyimpanan channel selesai. File lokal dipertahankan.")
            return
        }
        if (status != "RUNNING") return
        val record = message?.takeIf { it.chatId == chatId }?.let(::toCloudFileRecord)
            ?.copy(folderId = pendingUploadFolderIds[file.id])
        if (record == null) {
            val error = result as? TdApi.Error
            updateTransferHistory(historyId, status = "PAUSED",
                message = "Status pengiriman belum dapat dipastikan: " + (error?.message ?: "respons Telegram tidak valid") + ". Lanjutkan untuk rekonsiliasi.")
            return
        }
        runCatching {
            val index = localIndex()
            index.upsert(record)
            index.addRecentUpload(record.id)
            if (record.folderId != null) publishFileState(record)
            publishLocalIndex(index, "Upload selesai: " + record.fileName)
        }.onFailure { error ->
            updateTransferHistory(historyId, status = "FAILED", cloudFileId = record.id,
                message = error.message ?: "Indeks file gagal diperbarui.")
            return
        }
        pendingUploadPaths.remove(file.id)?.delete()
        pendingUploadHistoryIds.remove(file.id)
        pendingUploadFolderIds.remove(file.id)
        pendingUploadNames.remove(file.id)
        pendingUploadCaptions.remove(file.id)
        pendingUploadCaptureTimes.remove(file.id)
        uploadCaptureTimesByHistoryId.remove(historyId)
        autoBackupCaptionsByHistoryId.remove(historyId)
        uploadSampleBytes.remove(file.id)
        uploadSampleAt.remove(file.id)
        updateTransferHistory(historyId, status = "COMPLETED", progress = 100,
            transferredBytes = file.size.toLong().coerceAtLeast(file.expectedSize.toLong()),
            speedBytesPerSecond = 0L, etaSeconds = 0L, cloudFileId = record.id,
            fileName = record.fileName, message = "Upload berhasil: " + record.fileName)
    }

    private fun registerUploadFile(historyId: String, item: TransferHistoryItem, localFile: File, file: TdApi.File) {
        pendingUploadPaths[file.id] = localFile
        pendingUploadHistoryIds[file.id] = historyId
        if (item.folderId != null) pendingUploadFolderIds[file.id] = item.folderId
        else pendingUploadFolderIds.remove(file.id)
        pendingUploadNames[file.id] = item.fileName
        (uploadCaptureTimesByHistoryId[historyId] ?: captureTimeForUpload(localFile))
            ?.takeIf { it > 0L }?.let { pendingUploadCaptureTimes[file.id] = it }
        autoBackupCaptionsByHistoryId[historyId]?.let { pendingUploadCaptions[file.id] = it }
        val remote = file.remote
        uploadSampleBytes[file.id] = remote?.uploadedSize ?: 0L
        uploadSampleAt[file.id] = System.currentTimeMillis()
        updateTransferHistory(historyId, telegramFileId = file.id,
            totalBytes = file.size.toLong().coerceAtLeast(file.expectedSize.toLong()).coerceAtLeast(localFile.length()))
        if (remote?.isUploadingCompleted == true) completeUploadFile(file) else handleUploadFileUpdate(file)
    }

    fun pauseUpload(historyId: String) {
        val item = readTransferHistory().firstOrNull { it.id == historyId } ?: return
        if (item.direction != "UPLOAD" || item.status != "RUNNING") return
        uploadPreparationIds.remove(historyId)
        item.telegramFileId?.let { fileId ->
            client?.send(TdApi.CancelPreliminaryUploadFile(fileId)) { }
            uploadFinalizationTokens.remove(fileId)
            finalizingUploadFileIds.remove(fileId)
            pendingUploadPaths.remove(fileId)
            pendingUploadHistoryIds.remove(fileId)
            pendingUploadFolderIds.remove(fileId)
            pendingUploadNames.remove(fileId)
            pendingUploadCaptions.remove(fileId)
            pendingUploadCaptureTimes.remove(fileId)
            uploadSampleBytes.remove(fileId)
            uploadSampleAt.remove(fileId)
        }
        updateTransferHistory(historyId, status = "PAUSED",
            message = "Upload dijeda. Progres dan file sementara disimpan; tekan Lanjutkan.")
    }

    fun retryUpload(historyId: String): Boolean {
        val item = readTransferHistory().firstOrNull { it.id == historyId } ?: return false
        if (item.direction != "UPLOAD" || item.status !in setOf("FAILED", "PAUSED", "CANCELLED")) return false

        val file = item.localPath?.let(::File)?.takeIf {
            it.isFile && it.length() > 0L && it.canRead()
        } ?: run {
            updateTransferHistory(
                historyId,
                status = "FAILED",
                message = "File sumber lokal tidak ditemukan atau tidak dapat dibaca. Pilih ulang file untuk mengunggahnya."
            )
            return false
        }

        val snapshot = mutableState.value
        val activeClient = client
        val chatId = snapshot.channelChatId
        if (activeClient == null || !isUploadSessionReady(activeClient, chatId)) {
            updateTransferHistory(
                historyId,
                status = "PAUSED",
                message = "Menunggu akun, jaringan, dan channel Telegram iOCLOUD siap. File sumber tetap tersimpan; tekan Lanjutkan setelah terhubung."
            )
            return true
        }
        val verifiedChatId = chatId ?: return false

        updateTransferHistory(historyId, status = "RUNNING", message = "Memeriksa izin channel sebelum melanjutkan upload…")

        fun keepPaused(message: String) {
            updateTransferHistory(historyId, status = "PAUSED", message = message)
        }

        fun startFromLocal() {
            if (!isUploadSessionReady(activeClient, verifiedChatId)) {
                keepPaused("Sesi, jaringan, atau channel Telegram berubah sebelum upload dimulai. File sumber tetap tersimpan; tekan Lanjutkan setelah terhubung.")
                return
            }
            runCatching {
                activeClient.send(
                    TdApi.PreliminaryUploadFile(
                        TdApi.InputFileLocal(file.absolutePath), TdApi.FileTypeDocument(), 32
                    )
                ) localUploadCallback@{ result ->
                    if (!isUploadSessionReady(activeClient, verifiedChatId)) {
                        keepPaused("Sesi atau channel Telegram berubah. File sumber tetap tersimpan; tekan Lanjutkan setelah terhubung.")
                        return@localUploadCallback
                    }
                    val tdFile = result as? TdApi.File
                    if (tdFile == null) {
                        val error = result as? TdApi.Error
                        updateTransferHistory(
                            historyId,
                            status = "FAILED",
                            message = "Upload dari file lokal gagal: " + (error?.message ?: "respons file tidak valid") +
                                ". File sumber tetap disimpan."
                        )
                    } else {
                        registerUploadFile(historyId, item, file, tdFile)
                    }
                }
            }.onFailure { error ->
                keepPaused("TDLib belum dapat memulai upload: ${error.message ?: error.javaClass.simpleName}. File sumber tetap disimpan.")
            }
        }

        fun resumeVerifiedUpload() {
            if (!isUploadSessionReady(activeClient, verifiedChatId)) {
                keepPaused("Sesi atau channel Telegram berubah saat memeriksa upload. File sumber tetap tersimpan; tekan Lanjutkan setelah terhubung.")
                return
            }
            val savedFileId = item.telegramFileId
            if (savedFileId == null) {
                startFromLocal()
                return
            }

            // Reuse only a Telegram temporary file that is already fully uploaded.
            // A paused/cancelled preliminary upload is restarted from the retained local file.
            runCatching {
                activeClient.send(TdApi.GetFile(savedFileId)) fileLookupCallback@{ lookup ->
                    if (!isUploadSessionReady(activeClient, verifiedChatId)) {
                        keepPaused("Sesi Telegram berubah saat memeriksa upload. File sumber tetap tersimpan; tekan Lanjutkan setelah terhubung.")
                        return@fileLookupCallback
                    }
                    val savedFile = lookup as? TdApi.File
                    if (savedFile != null && savedFile.remote?.isUploadingCompleted == true) {
                        registerUploadFile(historyId, item, file, savedFile)
                    } else {
                        // Do not resume a stale InputFileId after CancelPreliminaryUploadFile.
                        if (savedFile != null) {
                            runCatching { activeClient.send(TdApi.CancelPreliminaryUploadFile(savedFileId)) { } }
                        }
                        startFromLocal()
                    }
                }
            }.onFailure {
                // The old TDLib file ID may no longer exist. The staged local source is authoritative.
                startFromLocal()
            }
        }

        // A resumed transfer must revalidate publishing rights just like a new upload.
        // Channel permissions may have changed while the transfer was paused.
        verifyUploadPublishPermission(verifiedChatId) { allowed, errorMessage ->
            if (!isUploadSessionReady(activeClient, verifiedChatId)) {
                keepPaused("Sesi atau channel berubah saat memverifikasi izin. File sumber tetap disimpan; tekan Lanjutkan.")
            } else if (allowed == null) {
                keepPaused((errorMessage ?: "Izin channel belum dapat diverifikasi.") + " File sumber tetap disimpan; coba lagi setelah koneksi pulih.")
            } else if (!allowed) {
                updateTransferHistory(
                    historyId,
                    status = "FAILED",
                    message = "Izin admin untuk mengirim file ke channel iOCLOUD tidak tersedia. File sumber tetap disimpan."
                )
            } else {
                resumeVerifiedUpload()
            }
        }
        return true
    }

    private fun handleUploadFileUpdate(file: TdApi.File) {
        if (!pendingUploadPaths.containsKey(file.id)) return
        val historyId = pendingUploadHistoryIds[file.id] ?: return
        if (readTransferHistory().firstOrNull { it.id == historyId }?.status == "PAUSED") return
        runCatching {
            val remote = file.remote ?: return
            val total = file.size.coerceAtLeast(file.expectedSize).coerceAtLeast(1L)
            val uploadedSize = remote.uploadedSize.coerceAtLeast(0L)
            val progress = ((uploadedSize * 100L) / total).toInt().coerceIn(0, 100)
            if (remote.isUploadingCompleted || (uploadedSize >= total && !remote.isUploadingActive)) {
                updateTransferHistory(historyId, progress = 100, transferredBytes = total, totalBytes = total,
                    message = "Upload 100%. Menyimpan file ke channel…")
                completeUploadFile(file)
            } else {
                pendingUploadHistoryIds[file.id]?.let { updateTransferHistory(it, progress = progress, message = "Mengunggah file ke iOCLOUD… $progress%") }
                val now = System.currentTimeMillis()
                val previousAt = uploadSampleAt[file.id] ?: now
                val elapsed = (now - previousAt).coerceAtLeast(1L)
                val previousBytes = uploadSampleBytes[file.id] ?: uploadedSize
                val delta = (uploadedSize - previousBytes).coerceAtLeast(0L)
                val speed = if (elapsed >= 700L) delta * 1000L / elapsed else 0L
                if (elapsed >= 700L) { uploadSampleAt[file.id] = now; uploadSampleBytes[file.id] = uploadedSize }
                val eta = if (speed > 0L && total > uploadedSize) (total - uploadedSize) / speed else null
                if (historyId !in autoBackupHistoryIds) {
                    runCatching { appContext?.let { dev.andikune.iocloud.data.transfer.TransferForegroundService.start(it, pendingUploadPaths[file.id]?.name ?: "File iOCLOUD", progress, speed, eta, "Mengunggah") } }
                }
                updateTransferHistory(historyId, progress = progress,
                    transferredBytes = uploadedSize, totalBytes = total,
                    speedBytesPerSecond = speed, etaSeconds = eta)
                mutableState.value = mutableState.value.copy(
                    isUploadingFile = true, uploadProgress = progress,
                    uploadMessage = "Mengunggah " + (pendingUploadPaths[file.id]?.name ?: "file") + "… " + progress + "%"
                )
            }
        }.onFailure { error ->
            Log.e("iOCLOUD-TDLib", "Upload progress handler gagal (fileId=${file.id})", error)
            updateTransferHistory(historyId, status = "PAUSED",
                message = "Upload terhenti karena data progres tidak valid (${error.javaClass.simpleName}). File sumber tetap disimpan; tekan Lanjutkan.")
        }
    }

    private fun finishUploadFailure(message: String, historyId: String) {
        uploadPreparationIds.remove(historyId)
        updateTransferHistory(historyId, status = "FAILED", message = message)
        mutableState.value = mutableState.value.copy(
            isUploadingFile = pendingUploadPaths.isNotEmpty() || uploadPreparationIds.isNotEmpty(),
            uploadProgress = 0, uploadMessage = message
        )
    }


    private fun deleteChannelMessageIfVerified(chatId: Long, messageId: Long) {
        val activeClient = client ?: return
        if (chatId == 0L || messageId <= 0L) return
        activeClient.send(TdApi.GetChat(chatId)) { result ->
            val chat = result as? TdApi.Chat
            if (chat != null && chat.id == chatId && isExactChannel(chat)) {
                activeClient.send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true)) { }
            }
        }
    }

    fun cancelUpload(historyId: String? = null) {
        val activeItems = readTransferHistory().filter {
            it.direction == "UPLOAD" && it.status == "RUNNING" && (historyId == null || it.id == historyId)
        }
        activeItems.forEach { item ->
            cancelledUploadHistoryIds[item.id] = true
            item.telegramFileId?.let { fileId ->
                client?.send(TdApi.CancelPreliminaryUploadFile(fileId)) { }
                pendingUploadPaths.remove(fileId)
                pendingUploadHistoryIds.remove(fileId)
                pendingUploadFolderIds.remove(fileId)
                pendingUploadNames.remove(fileId)
                uploadSampleBytes.remove(fileId)
                uploadSampleAt.remove(fileId)
                uploadFinalizationTokens.remove(fileId)
                finalizingUploadFileIds.remove(fileId)
            }
            uploadPreparationIds.remove(item.id)
            item.localPath?.let { runCatching { File(it).delete() } }
            updateTransferHistory(item.id, status = "CANCELLED", message = "Upload dibatalkan.")
        }
        mutableState.value = mutableState.value.copy(
            isUploadingFile = readTransferHistory().any { it.direction == "UPLOAD" && it.status == "RUNNING" },
            uploadProgress = 0, uploadMessage = "Upload dibatalkan."
        )
    }

    private fun finishUploadCancelled(historyId: String) {
        cancelledUploadHistoryIds.remove(historyId)
        uploadPreparationIds.remove(historyId)
        mutableState.value = mutableState.value.copy(isUploadingFile = pendingUploadPaths.isNotEmpty(), uploadProgress = 0, uploadMessage = "Upload dibatalkan.")
    }

    fun pauseTransfersForSystemLimit() {
        val running = readTransferHistory().filter { it.status == "RUNNING" }
        running.filter { it.direction == "UPLOAD" }.forEach { pauseUpload(it.id) }
        val downloads = running.filter { it.direction == "DOWNLOAD" }
        if (downloads.isNotEmpty()) {
            val activeFileId = currentDownloadFileId ?: pendingDownloadDestinations.keys().toList().firstOrNull()
            cancelDownload()
            downloads.filter { it.telegramFileId != activeFileId }.forEach {
                updateTransferHistory(it.id, status = "PAUSED", message = "Transfer dijeda oleh batas waktu Android. Tekan Lanjutkan.")
            }
        }
        if (running.isNotEmpty()) {
            enqueueTransferNotice(
                "Transfer dijeda",
                "Android membatasi durasi layanan transfer latar belakang. Transfer tersimpan dan dapat dilanjutkan dari Riwayat Transfer."
            )
        }
    }

    fun cancelDownload() {
        val fileId = currentDownloadFileId ?: pendingDownloadDestinations.keys().toList().firstOrNull() ?: return
        val activeClient = client
        activeClient?.send(TdApi.CancelDownloadFile(fileId, false)) { }
        pendingDownloadDestinations.remove(fileId)
        pendingDownloadHistoryIds.remove(fileId)?.let { updateTransferHistory(it, status = "PAUSED", message = "Unduhan dijeda. File parsial dipertahankan untuk dilanjutkan.") }
        currentDownloadFileId = null
        syncTransferForegroundNotification()
        mutableState.value = mutableState.value.copy(
            isDownloadingFile = false, downloadMessage = "Download dijeda. Tekan Lanjutkan untuk meneruskan unduhan.",
            downloadSpeedBytesPerSecond = 0L, downloadEtaSeconds = null
        )
    }

    fun retryDownload(historyId: String) {
        val item = mutableState.value.transferHistory.firstOrNull { it.id == historyId }
            ?: readTransferHistory().firstOrNull { it.id == historyId } ?: return
        if (item.direction != "DOWNLOAD") return
        val destination = item.destinationUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val recordId = item.cloudFileId ?: return
        val record = mutableState.value.channelFiles.firstOrNull { it.id == recordId } ?: return
        if (item.status == "PAUSED" || item.status == "FAILED" || item.status == "CANCELLED") {
            downloadFile(record.id, destination, item.id)
        }
    }

    @Synchronized
    private fun addTransferHistory(item: TransferHistoryItem) {
        val context = appContext ?: return
        val prefs = context.getSharedPreferences("iocloud_transfer_history_v1", Context.MODE_PRIVATE)
        val items = readTransferHistory().filterNot { it.id == item.id }
        val ordered = listOf(item) + items
        val retained = ordered.filter { it.status != "COMPLETED" && it.status != "CANCELLED" } +
            ordered.filter { it.status == "COMPLETED" || it.status == "CANCELLED" }.take(200)
        persistTransferHistory(prefs, retained)
    }

    @Synchronized
    private fun updateTransferHistory(
        id: String,
        status: String? = null,
        progress: Int? = null,
        message: String? = null,
        fileName: String? = null,
        cloudFileId: String? = null,
        totalBytes: Long? = null,
        transferredBytes: Long? = null,
        speedBytesPerSecond: Long? = null,
        etaSeconds: Long? = null,
        localPath: String? = null,
        telegramFileId: Int? = null,
        folderId: String? = null,
        clearDestinationUri: Boolean = false
    ) {
        val context = appContext ?: return
        val prefs = context.getSharedPreferences("iocloud_transfer_history_v1", Context.MODE_PRIVATE)
        val previous = readTransferHistory()
        val updated = previous.map { item ->
            if (item.id != id) item else item.copy(
                status = status ?: item.status,
                progress = progress ?: item.progress,
                message = message ?: item.message,
                fileName = fileName ?: item.fileName,
                cloudFileId = cloudFileId ?: item.cloudFileId,
                totalBytes = totalBytes ?: item.totalBytes,
                transferredBytes = transferredBytes ?: item.transferredBytes,
                speedBytesPerSecond = speedBytesPerSecond ?: item.speedBytesPerSecond,
                etaSeconds = etaSeconds ?: item.etaSeconds,
                localPath = localPath ?: item.localPath,
                telegramFileId = telegramFileId ?: item.telegramFileId,
                folderId = folderId ?: item.folderId,
                destinationUri = if (clearDestinationUri) null else item.destinationUri,
                updatedAt = System.currentTimeMillis()
            )
        }
        persistTransferHistory(prefs, updated)
        val activeUploads = updated.filter { it.direction == "UPLOAD" && it.status == "RUNNING" }
        val latestUpload = activeUploads.maxByOrNull { it.updatedAt }
        mutableState.value = mutableState.value.copy(
            isUploadingFile = activeUploads.isNotEmpty(), uploadProgress = latestUpload?.progress ?: 0,
            uploadMessage = latestUpload?.message ?: (updated.firstOrNull { it.id == id }?.message ?: mutableState.value.uploadMessage)
        )
        val oldItem = previous.firstOrNull { it.id == id }
        val newItem = updated.firstOrNull { it.id == id }
        val isAutoBackup = id in autoBackupHistoryIds
        if (oldItem?.status == "RUNNING" && newItem?.direction == "UPLOAD" &&
            newItem.status in setOf("COMPLETED", "FAILED", "PAUSED") && !isAutoBackup
        ) {
            enqueueTransferNotice(
                when (newItem.status) { "COMPLETED" -> "Upload berhasil"; "PAUSED" -> "Upload dijeda"; else -> "Upload gagal" },
                newItem.message
            )
        }
        if (newItem?.direction == "UPLOAD" && newItem.status != "RUNNING") {
            autoBackupHistoryIds.remove(id)
            if (isAutoBackup && newItem.status in setOf("FAILED", "CANCELLED")) {
                newItem.localPath?.let { path -> runCatching { File(path).delete() } }
                val fileId = pendingUploadHistoryIds.entries.firstOrNull { it.value == id }?.key
                    ?: newItem.telegramFileId
                if (fileId != null) {
                    pendingUploadPaths.remove(fileId)
                    pendingUploadHistoryIds.remove(fileId)
                    pendingUploadFolderIds.remove(fileId)
                    pendingUploadNames.remove(fileId)
                    pendingUploadCaptions.remove(fileId)
                    uploadSampleBytes.remove(fileId)
                    uploadSampleAt.remove(fileId)
                }
            }
            if (newItem.status == "FAILED" || newItem.status == "CANCELLED") {
                uploadCaptureTimesByHistoryId.remove(id)
                autoBackupCaptionsByHistoryId.remove(id)
            }
        }
        syncTransferForegroundNotification()
    }

    @Synchronized
    private fun enqueueTransferNotice(title: String, message: String) {
        if (mutableState.value.transferNoticeTitle == null) {
            mutableState.value = mutableState.value.copy(transferNoticeTitle = title, transferNoticeMessage = message)
        } else {
            transferNoticeQueue.add(title to message)
        }
    }

    @Synchronized
    fun dismissTransferNotice() {
        val next = transferNoticeQueue.poll()
        mutableState.value = mutableState.value.copy(
            transferNoticeTitle = next?.first,
            transferNoticeMessage = next?.second.orEmpty()
        )
    }

    private fun syncTransferForegroundNotification() {
        val context = appContext ?: return
        val activeItems = readTransferHistory().filter { it.status == "RUNNING" && it.id !in autoBackupHistoryIds }
        if (activeItems.isEmpty()) {
            runCatching { dev.andikune.iocloud.data.transfer.TransferForegroundService.stop(context) }
            return
        }
        val latest = activeItems.maxByOrNull { it.updatedAt } ?: return
        val knownTotal = activeItems.sumOf { it.totalBytes.coerceAtLeast(0L).toDouble() }
        val transferred = activeItems.sumOf { item ->
            item.transferredBytes.coerceAtLeast(0L).coerceAtMost(item.totalBytes.coerceAtLeast(0L)).toDouble()
        }
        val progress = if (knownTotal > 0.0) {
            (transferred * 100.0 / knownTotal).toInt().coerceIn(0, 100)
        } else {
            activeItems.map { it.progress.coerceIn(0, 100) }.average().toInt()
        }
        val speed = activeItems.sumOf { it.speedBytesPerSecond.coerceAtLeast(0L) }
        val directions = activeItems.map { it.direction }.toSet()
        val direction = when {
            directions.size > 1 -> "Transfer aktif"
            directions.firstOrNull() == "UPLOAD" -> "Mengunggah"
            else -> "Mengunduh"
        }
        val title = if (activeItems.size > 1) "${activeItems.size} transfer aktif" else latest.fileName
        val eta = if (activeItems.size == 1) latest.etaSeconds else null
        runCatching {
            dev.andikune.iocloud.data.transfer.TransferForegroundService.start(
                context, title, progress, speed, eta, direction
            )
        }
    }

    @Synchronized
    fun refreshTransferHistory() {
        val items = readTransferHistory().map { item ->
            if (item.status == "RUNNING") item.copy(
                status = "PAUSED",
                message = if (item.direction == "UPLOAD") "Aplikasi dimulai ulang. Bagian upload tersimpan; tekan Lanjutkan." else "Aplikasi dimulai ulang. Unduhan parsial dipertahankan; tekan Lanjutkan.",
                speedBytesPerSecond = 0L, etaSeconds = null,
                updatedAt = System.currentTimeMillis()
            ) else item
        }
        val context = appContext
        if (context != null) persistTransferHistory(
            context.getSharedPreferences("iocloud_transfer_history_v1", Context.MODE_PRIVATE),
            items
        ) else mutableState.value = mutableState.value.copy(transferHistory = items)
        mutableState.value = mutableState.value.copy(isUploadingFile = false, uploadProgress = 0)
        syncTransferForegroundNotification()
    }

    /**
     * Removes history records only. Staged upload sources, download destinations,
     * and Telegram messages/files are intentionally left untouched.
     * Active transfers remain protected until they stop.
     */
    @Synchronized
    fun removeTransferHistory(ids: Set<String>) {
        if (ids.isEmpty()) return
        val context = appContext ?: return
        val prefs = context.getSharedPreferences("iocloud_transfer_history_v1", Context.MODE_PRIVATE)
        val retained = readTransferHistory().filterNot { it.id in ids && it.status != "RUNNING" }
        persistTransferHistory(prefs, retained)
    }

    private fun readTransferHistory(): List<TransferHistoryItem> {
        val context = appContext ?: return emptyList()
        val prefs = context.getSharedPreferences("iocloud_transfer_history_v1", Context.MODE_PRIVATE)
        val raw = prefs.getString("items", null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                TransferHistoryItem(
                    id = item.getString("id"),
                    direction = item.getString("direction"),
                    fileName = item.getString("file_name"),
                    cloudFileId = item.optString("cloud_file_id").takeIf { it.isNotBlank() },
                    status = item.getString("status"),
                    progress = item.optInt("progress"),
                    message = item.optString("message"),
                    updatedAt = item.optLong("updated_at"),
                    destinationUri = item.optString("destination_uri").takeIf { it.isNotBlank() },
                    totalBytes = item.optLong("total_bytes"), transferredBytes = item.optLong("transferred_bytes"),
                    speedBytesPerSecond = item.optLong("speed_bytes_per_second"),
                    etaSeconds = if (item.isNull("eta_seconds")) null else item.optLong("eta_seconds"),
                    localPath = item.optString("local_path").takeIf { it.isNotBlank() },
                    sourceUri = item.optString("source_uri").takeIf { it.isNotBlank() },
                    telegramFileId = if (item.isNull("telegram_file_id")) null else item.optInt("telegram_file_id"),
                    folderId = item.optString("folder_id").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistTransferHistory(
        prefs: android.content.SharedPreferences,
        items: List<TransferHistoryItem>
    ) {
        val array = org.json.JSONArray()
        items.forEach { item ->
            array.put(org.json.JSONObject().apply {
                put("id", item.id)
                put("direction", item.direction)
                put("file_name", item.fileName)
                put("cloud_file_id", item.cloudFileId)
                put("status", item.status)
                put("progress", item.progress)
                put("message", item.message)
                put("updated_at", item.updatedAt)
                put("destination_uri", item.destinationUri)
                put("total_bytes", item.totalBytes); put("transferred_bytes", item.transferredBytes)
                put("speed_bytes_per_second", item.speedBytesPerSecond)
                if (item.etaSeconds == null) put("eta_seconds", org.json.JSONObject.NULL) else put("eta_seconds", item.etaSeconds)
                put("local_path", item.localPath); put("source_uri", item.sourceUri)
                if (item.telegramFileId == null) put("telegram_file_id", org.json.JSONObject.NULL) else put("telegram_file_id", item.telegramFileId)
                put("folder_id", item.folderId)
            })
        }
        prefs.edit().putString("items", array.toString()).apply()
        mutableState.value = mutableState.value.copy(transferHistory = items)
    }

    private fun localIndex(): LocalFileIndex {
        val context = checkNotNull(appContext) { "Penyimpanan lokal tidak tersedia." }
        return LocalFileIndex(context)
    }

    private fun publishLocalIndex(index: LocalFileIndex, message: String = mutableState.value.syncMessage) {
        mutableState.value = mutableState.value.copy(
            channelFiles = index.all(includeTrash = true),
            recentUploadIds = index.recentUploadIds(),
            folders = index.folders(),
            syncMessage = message
        )
        recoverCaptureTimesFromExistingPreviewCache(index)
    }

    /** Reuses only complete preview files already cached; it never starts Telegram downloads. */
    private fun recoverCaptureTimesFromExistingPreviewCache(index: LocalFileIndex) {
        val context = appContext ?: return
        if (!captureTimeRecoveryInFlight.compareAndSet(false, true)) return
        Thread {
            try {
                val directory = File(context.cacheDir, "iocloud/previews")
                val cachedFiles = directory.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
                if (cachedFiles.isEmpty()) return@Thread
                val missing = index.all(includeTrash = false).filter {
                    it.capturedAt == null &&
                        (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/"))
                }
                var changed = false
                missing.forEach { record ->
                    val prefix = "${record.id.hashCode()}_${record.telegramMessageId}_"
                    val cached = cachedFiles.asSequence()
                        .filter { it.name.startsWith(prefix) }
                        .maxByOrNull { it.lastModified() } ?: return@forEach
                    val capturedAt = runCatching {
                        HighlightsGrouping.readCaptureTime(context, Uri.fromFile(cached).toString())
                    }.getOrNull()?.takeIf { it > 0L } ?: return@forEach
                    if (index.updateCapturedAt(record.id, capturedAt)) changed = true
                }
                if (changed) mutableState.value = mutableState.value.copy(
                    channelFiles = index.all(includeTrash = true)
                )
            } finally {
                captureTimeRecoveryInFlight.set(false)
            }
        }.start()
    }

    private fun recoverCaptureTimeFromPreview(recordId: String, previewFile: File) {
        val context = appContext ?: return
        Thread {
            val capturedAt = runCatching {
                HighlightsGrouping.readCaptureTime(context, Uri.fromFile(previewFile).toString())
            }.getOrNull()?.takeIf { it > 0L } ?: return@Thread
            runCatching {
                val index = localIndex()
                if (index.updateCapturedAt(recordId, capturedAt)) {
                    mutableState.value = mutableState.value.copy(channelFiles = index.all(includeTrash = true))
                }
            }
        }.start()
    }

    /** Persist dates found in files the user has already downloaded. */
    fun persistRecoveredCaptureTimes(captureTimes: Map<String, Long>) {
        if (captureTimes.isEmpty()) return
        runCatching {
            val index = localIndex()
            var changed = false
            captureTimes.forEach { (fileId, timestamp) ->
                if (index.updateCapturedAt(fileId, timestamp)) changed = true
            }
            if (changed) mutableState.value = mutableState.value.copy(
                channelFiles = index.all(includeTrash = true)
            )
        }
    }

    private fun metadataActorId(): String {
        val context = checkNotNull(appContext) { "Penyimpanan lokal tidak tersedia." }
        val prefs = context.getSharedPreferences("iocloud_metadata_sync_v1", Context.MODE_PRIVATE)
        return prefs.getString("actor_id", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("actor_id", it).commit()) { "Identitas perangkat gagal disimpan." }
        }
    }

    private fun metadataOutboxPreferences() =
        checkNotNull(appContext) { "Penyimpanan lokal tidak tersedia." }
            .getSharedPreferences("iocloud_metadata_outbox_v1", Context.MODE_PRIVATE)

    @Synchronized
    private fun enqueueMetadataEvent(event: ChannelMetadataEvent) {
        val prefs = metadataOutboxPreferences()
        val current = runCatching {
            val array = org.json.JSONArray(prefs.getString("events", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
        val retained = current.filter { raw ->
            val queued = ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + raw)
            queued?.entityId != event.entityId || queued.kind.startsWith("folder_") != event.kind.startsWith("folder_")
        }
        val array = org.json.JSONArray()
        (retained + event.toJson()).forEach(array::put)
        check(prefs.edit().putString("events", array.toString()).commit()) {
            "Antrean metadata gagal disimpan."
        }
    }

    @Synchronized
    private fun removeMetadataEvent(event: ChannelMetadataEvent) {
        val prefs = metadataOutboxPreferences()
        val current = runCatching {
            val array = org.json.JSONArray(prefs.getString("events", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
        val array = org.json.JSONArray()
        current.filter { raw ->
            val queued = ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + raw)
            queued?.entityId != event.entityId || queued.kind.startsWith("folder_") != event.kind.startsWith("folder_") || queued.updatedAt > event.updatedAt
        }.forEach(array::put)
        check(prefs.edit().putString("events", array.toString()).commit()) {
            "Antrean metadata gagal diperbarui setelah Telegram menerima perubahan."
        }
    }

    private fun scheduleMetadataRetry() {
        if (!metadataRetryScheduled.compareAndSet(false, true)) return
        metadataRetryExecutor.schedule({
            metadataRetryScheduled.set(false)
            flushMetadataOutbox()
        }, 30, java.util.concurrent.TimeUnit.SECONDS)
    }

    @Synchronized
    private fun flushMetadataOutbox() {
        if (metadataSendInFlight) return
        if (!mutableState.value.networkConnected || !mutableState.value.channelConnected) return
        val prefs = runCatching { metadataOutboxPreferences() }.getOrNull() ?: return
        val rawEvents = runCatching {
            val array = org.json.JSONArray(prefs.getString("events", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
        val event = rawEvents.firstNotNullOfOrNull {
            ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + it)
        } ?: return
        metadataSendInFlight = true
        sendMetadataEvent(event)
    }

    private fun publishMetadataEvent(event: ChannelMetadataEvent) {
        runCatching { enqueueMetadataEvent(event) }.onFailure {
            mutableState.value = mutableState.value.copy(
                syncMessage = it.message ?: "Antrean metadata gagal disimpan."
            )
            return
        }
        flushMetadataOutbox()
    }

    private fun sendMetadataEvent(event: ChannelMetadataEvent) {
        val activeClient = client ?: run {
            metadataSendInFlight = false
            scheduleMetadataRetry()
            return
        }
        val chatId = mutableState.value.channelChatId ?: run {
            metadataSendInFlight = false
            scheduleMetadataRetry()
            return
        }
        activeClient.send(TdApi.GetChat(chatId)) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
                metadataSendInFlight = false
                mutableState.value = mutableState.value.copy(
                    channelConnected = false,
                    channelChatId = null,
                    syncMessage = "Channel iOCLOUD tidak valid. Metadata menunggu verifikasi ulang."
                )
                return@send
            }
            verifyPublishPermission(chatId) { allowed, _ ->
                if (!allowed) {
                    metadataSendInFlight = false
                    mutableState.value = mutableState.value.copy(
                        syncMessage = "Izin mengirim metadata ke channel iOCLOUD tidak tersedia. Perubahan disimpan untuk dicoba lagi."
                    )
                    scheduleMetadataRetry()
                    return@verifyPublishPermission
                }
                val text = ChannelMetadataEvent.PREFIX + event.toJson()
                val content = TdApi.InputMessageText(
                    TdApi.FormattedText(text, emptyArray()),
                    null,
                    true
                )
                activeClient.send(TdApi.SendMessage(chatId, null, null, null, null, content)) { sendResult ->
                    if (sendResult !is TdApi.Message) {
                        metadataSendInFlight = false
                        val error = sendResult as? TdApi.Error
                        mutableState.value = mutableState.value.copy(
                            syncMessage = "Metadata belum tersinkron: ${error?.message ?: "Telegram belum menerima perubahan."}. Akan dicoba lagi."
                        )
                        scheduleMetadataRetry()
                    } else {
                        metadataSendInFlight = false
                        removeMetadataEvent(event)
                        mutableState.value = mutableState.value.copy(
                            syncMessage = "Perubahan metadata tersimpan di channel iOCLOUD."
                        )
                        flushMetadataOutbox()
                    }
                }
            }
        }
    }

    private fun publishFolderEvent(folder: VirtualFolder, kind: String = "folder_upsert") {
        val now = System.currentTimeMillis()
        val actor = metadataActorId()
        localIndex().markLocalFolderRevision(folder.id, now, actor)
        publishMetadataEvent(
            ChannelMetadataEvent(
                kind = kind,
                entityId = folder.id,
                name = folder.name.takeIf { kind == "folder_upsert" },
                createdAt = folder.createdAt,
                updatedAt = now,
                actorId = actor
            )
        )
    }

    private fun publishFileState(record: CloudFileRecord) {
        val now = System.currentTimeMillis()
        val actor = metadataActorId()
        localIndex().markLocalFileRevision(record.telegramMessageId, now, actor)
        publishMetadataEvent(
            ChannelMetadataEvent(
                kind = "file_state",
                entityId = record.telegramMessageId.toString(),
                telegramMessageId = record.telegramMessageId,
                name = record.fileName,
                folderId = record.folderId,
                deletedAt = record.deletedAt,
                updatedAt = now,
                actorId = actor
            )
        )
    }

    fun createVirtualFolder(name: String) {
        runCatching {
            val index = localIndex()
            val folder = index.createFolder(name)
            publishLocalIndex(index, "Folder berhasil dibuat.")
            publishFolderEvent(folder)
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "Folder gagal dibuat.") }
    }

    fun renameVirtualFolder(folderId: String, name: String) {
        runCatching {
            val index = localIndex()
            index.renameFolder(folderId, name)
            val folder = index.folders().first { it.id == folderId }
            publishLocalIndex(index, "Nama folder diperbarui.")
            publishFolderEvent(folder)
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "Folder gagal diubah.") }
    }

    fun deleteVirtualFolder(folderId: String) {
        runCatching {
            val index = localIndex()
            val folder = index.folders().first { it.id == folderId }
            index.deleteFolder(folderId)
            publishLocalIndex(index, "Folder dihapus.")
            publishFolderEvent(folder, "folder_delete")
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "Folder tidak dapat dihapus.") }
    }

    fun renameFile(fileId: String, name: String) {
        runCatching {
            val normalized = name.trim()
            require(normalized.isNotEmpty() && normalized.length <= 255) { "Nama file harus 1–255 karakter." }
            require(normalized.none { it == '/' || it == '\\' || it.code < 32 }) { "Nama file tidak boleh berisi pemisah folder atau karakter kontrol." }
            val index = localIndex()
            index.all(includeTrash = true).firstOrNull { it.id == fileId }
                ?: throw IllegalStateException("File tidak ditemukan.")
            index.renameFile(fileId, normalized)
            val renamed = index.all(includeTrash = true).first { it.id == fileId }
            publishLocalIndex(index, "Nama file diperbarui.")
            publishFileState(renamed)
        }.onFailure {
            mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "Nama file gagal diperbarui.")
        }
    }

    fun moveFileToFolder(fileId: String, folderId: String?) {
        runCatching {
            val index = localIndex()
            index.moveToFolder(fileId, folderId)
            val record = index.all(includeTrash = true).first { it.id == fileId }
            publishLocalIndex(index, "Lokasi file diperbarui.")
            publishFileState(record)
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "File gagal dipindahkan.") }
    }

    fun moveFileToTrash(fileId: String) {
        runCatching {
            val index = localIndex()
            index.moveToTrash(fileId)
            val record = index.all(includeTrash = true).first { it.id == fileId }
            publishLocalIndex(index, "File dipindahkan ke Sampah.")
            publishFileState(record)
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "File gagal dipindahkan.") }
    }

    fun expiredTrashFileIds(nowEpochMillis: Long = System.currentTimeMillis()): List<String> =
        runCatching { localIndex().expiredTrashFiles(nowEpochMillis).map { it.id } }.getOrDefault(emptyList())

    fun processExpiredTrash() {
        val expiredIds = expiredTrashFileIds()
        if (expiredIds.isEmpty()) return
        expiredIds.forEach(::permanentlyDeleteFile)
    }

    fun restoreFile(fileId: String) {
        runCatching {
            val index = localIndex()
            index.restore(fileId)
            val record = index.all(includeTrash = true).first { it.id == fileId }
            publishLocalIndex(index, "File dipulihkan.")
            publishFileState(record)
        }.onFailure { mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "File gagal dipulihkan.") }
    }

    fun permanentlyDeleteFile(fileId: String) {
        val activeClient = client ?: return
        val current = mutableState.value
        val chatId = current.channelChatId ?: return
        val record = current.channelFiles.firstOrNull { it.id == fileId } ?: return
        if (!current.channelConnected || record.deletedAt == null) return
        activeClient.send(TdApi.GetChat(chatId)) { chatResult ->
            val chat = chatResult as? TdApi.Chat
            if (chat == null || chat.id != chatId || !isExactChannel(chat)) {
                mutableState.value = mutableState.value.copy(
                    channelConnected = false,
                    channelChatId = null,
                    syncMessage = "Channel tidak valid. Penghapusan permanen dibatalkan."
                )
                return@send
            }
            activeClient.send(TdApi.DeleteMessages(chatId, longArrayOf(record.telegramMessageId), true)) { result ->
                if (result is TdApi.Ok) {
                    runCatching {
                        val index = localIndex()
                        index.permanentlyDelete(fileId)
                        val now = System.currentTimeMillis()
                        val actor = metadataActorId()
                        index.markLocalFileRevision(record.telegramMessageId, now, actor)
                        publishMetadataEvent(
                            ChannelMetadataEvent(
                                kind = "file_delete",
                                entityId = record.telegramMessageId.toString(),
                                telegramMessageId = record.telegramMessageId,
                                updatedAt = now,
                                actorId = actor
                            )
                        )
                        publishLocalIndex(index, "File dihapus permanen dari channel iOCLOUD dan perubahan dikirim ke perangkat lain.")
                    }.onFailure {
                        mutableState.value = mutableState.value.copy(syncMessage = it.message ?: "Pesan terhapus, tetapi indeks lokal gagal diperbarui.")
                    }
                } else {
                    val error = result as? TdApi.Error
                    mutableState.value = mutableState.value.copy(
                        syncMessage = "Penghapusan Telegram gagal: ${error?.message ?: "respons tidak dikenal"}"
                    )
                }
            }
        }
    }

    private fun finishChannelSync(fileIndex: LocalFileIndex, message: String, completed: Boolean = false) {
        val records = runCatching { fileIndex.all(includeTrash = true) }.getOrElse { emptyList() }
        val folders = runCatching { fileIndex.folders() }.getOrElse { emptyList() }
        mutableState.value = mutableState.value.copy(
            channelFiles = records,
            recentUploadIds = runCatching { fileIndex.recentUploadIds() }.getOrDefault(emptyList()),
            folders = folders,
            isSyncingFiles = false,
            isBackgroundHistorySync = false,
            backgroundHistorySyncCompleted = completed,
            syncIndexedFiles = records.size,
            initialFileSyncComplete = completed || mutableState.value.initialFileSyncComplete,
            syncMessage = message
        )
    }

    private fun toCloudFileRecord(message: TdApi.Message): CloudFileRecord? {
        val content = message.content ?: return null
        var backupSourceId: String? = null
        var backupVersion: Long? = null
        var backupSha256: String? = null
        val mediaCaption = when (content) {
            is TdApi.MessageDocument -> content.caption?.text
            is TdApi.MessagePhoto -> content.caption?.text
            is TdApi.MessageVideo -> content.caption?.text
            is TdApi.MessageAnimation -> content.caption?.text
            else -> null
        }.orEmpty()
        val capturedAt = Regex("(?m)^iOCLOUD_CAPTURE_TIME=(\\d+)$")
            .find(mediaCaption)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
        val (file, name, mimeType, thumbnailId) = when (content) {
            is TdApi.MessageDocument -> {
                val doc = content.document ?: return null
                val file = doc.document ?: return null
                val caption = content.caption?.text.orEmpty()
                backupSourceId = Regex("(?m)^Sumber: (.+)$").find(caption)?.groupValues?.getOrNull(1)?.trim()
                backupVersion = Regex("(?m)^Versi: (\\d+)$").find(caption)?.groupValues?.getOrNull(1)?.toLongOrNull()
                backupSha256 = Regex("(?m)^SHA-256: ([a-fA-F0-9]{64})$").find(caption)?.groupValues?.getOrNull(1)?.lowercase()
                Quadruple(file, doc.fileName?.takeIf { it.isNotBlank() } ?: ("file_" + message.id),
                    doc.mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
                    doc.thumbnail?.file?.id)
            }
            is TdApi.MessageVideo -> {
                val video = content.video ?: return null
                val file = video.video ?: return null
                Quadruple(file, video.fileName?.takeIf { it.isNotBlank() } ?: ("video_" + message.id + ".mp4"),
                    video.mimeType?.takeIf { it.isNotBlank() } ?: "video/mp4",
                    video.thumbnail?.file?.id)
            }
            is TdApi.MessageAudio -> {
                val audio = content.audio ?: return null
                val file = audio.audio ?: return null
                val title = listOf(audio.performer, audio.title)
                    .mapNotNull { it?.takeIf(String::isNotBlank) }
                    .joinToString(" - ")
                Quadruple(file, audio.fileName?.takeIf { it.isNotBlank() } ?: title.ifBlank { "audio_" + message.id },
                    audio.mimeType?.takeIf { it.isNotBlank() } ?: "audio/mpeg",
                    audio.albumCoverThumbnail?.file?.id)
            }
            is TdApi.MessageAnimation -> {
                val animation = content.animation ?: return null
                val file = animation.animation ?: return null
                Quadruple(file, animation.fileName?.takeIf { it.isNotBlank() } ?: ("animation_" + message.id + ".mp4"),
                    animation.mimeType?.takeIf { it.isNotBlank() } ?: "video/mp4",
                    animation.thumbnail?.file?.id)
            }
            is TdApi.MessageVoiceNote -> {
                val voice = content.voiceNote ?: return null
                val file = voice.voice ?: return null
                Quadruple(file, "voice_" + message.id + ".ogg",
                    voice.mimeType?.takeIf { it.isNotBlank() } ?: "audio/ogg", null)
            }
            is TdApi.MessageVideoNote -> {
                val note = content.videoNote ?: return null
                val file = note.video ?: return null
                Quadruple(file, "video_note_" + message.id + ".mp4", "video/mp4", note.thumbnail?.file?.id)
            }
            is TdApi.MessageSticker -> {
                val sticker = content.sticker ?: return null
                val file = sticker.sticker ?: return null
                val extension = when (sticker.format) {
                    is TdApi.StickerFormatWebp -> ".webp"
                    is TdApi.StickerFormatTgs -> ".tgs"
                    is TdApi.StickerFormatWebm -> ".webm"
                    else -> ".bin"
                }
                val mime = when (sticker.format) {
                    is TdApi.StickerFormatWebp -> "image/webp"
                    is TdApi.StickerFormatTgs -> "application/x-tgsticker"
                    is TdApi.StickerFormatWebm -> "video/webm"
                    else -> "application/octet-stream"
                }
                Quadruple(file, "sticker_" + message.id + extension, mime, sticker.thumbnail?.file?.id)
            }
            is TdApi.MessagePhoto -> {
                val photo = content.photo ?: return null
                val sizes = photo.sizes?.filterNotNull().orEmpty()
                val photoFile = sizes.maxByOrNull { it.width.toLong() * it.height.toLong() }?.photo ?: return null
                val thumb = sizes.filter { it.photo?.id != photoFile.id }
                    .minByOrNull { it.width.toLong() * it.height.toLong() }?.photo?.id
                Quadruple(photoFile, "photo_" + message.id + ".jpg", "image/jpeg", thumb)
            }
            else -> return null
        }
        if (file.id <= 0) return null
        return CloudFileRecord(
            id = "telegram:" + message.chatId + ":" + message.id,
            telegramMessageId = message.id,
            fileName = name,
            mimeType = mimeType,
            sizeBytes = file.size.coerceAtLeast(0L),
            telegramFileId = file.id,
            thumbnailFileId = thumbnailId?.takeIf { it > 0 && it != file.id },
            remoteUniqueId = file.remote?.uniqueId?.takeIf { it.isNotBlank() },
            durationSeconds = when (content) {
                is TdApi.MessageVideo -> content.video?.duration?.takeIf { it > 0 }
                is TdApi.MessageAudio -> content.audio?.duration?.takeIf { it > 0 }
                is TdApi.MessageAnimation -> content.animation?.duration?.takeIf { it > 0 }
                is TdApi.MessageVoiceNote -> content.voiceNote?.duration?.takeIf { it > 0 }
                is TdApi.MessageVideoNote -> content.videoNote?.duration?.takeIf { it > 0 }
                else -> null
            },
            createdAt = message.date.toLong(),
            capturedAt = capturedAt,
            backupSourceId = backupSourceId,
            backupVersion = backupVersion,
            backupSha256 = backupSha256
        )
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun saveConnectedChannel(chatId: Long) {
        val context = appContext
        if (context == null) {
            finishCreateFailure("Konteks aplikasi tidak tersedia untuk menyimpan identitas channel.")
            return
        }
        runCatching { TelegramCredentialsStore(context).saveIocloudChannelId(chatId) }
            .onFailure { finishCreateFailure(it.message ?: "Identitas channel gagal disimpan.") }
            .onSuccess {
                mutableState.value = mutableState.value.copy(
                    channelConnected = true, channelChatId = chatId,
                    hasMoreHistory = loadHistoryCursor(chatId) > 0L,
                    channelMessage = "Channel iOCLOUD terhubung dan izin pengiriman file terverifikasi.",
                    isCreatingChannel = false, isBusy = false
                )
                flushMetadataOutbox()
                refreshChannelFiles()
            }
    }

    private fun finishCreateFailure(message: String) {
        mutableState.value = mutableState.value.copy(
            channelConnected = false, channelChatId = null, channelMessage = message,
            isCreatingChannel = false, isBusy = false
        )
    }

    private fun setChannelUnavailable(message: String) = finishCreateFailure(message)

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

    // ---------------- Duplikat Telegram ----------------

    fun loadDuplicateChats() {
        val activeClient = client ?: return
        if (mutableState.value.stage != AuthStage.READY) return
        mutableState.value = mutableState.value.copy(duplicateBusy = true, duplicateMessage = "Memuat daftar chat akun Telegram…")
        val ids = linkedSetOf<Long>()
        fun readList(chatList: TdApi.ChatList, label: String, done: () -> Unit) {
            loadChatListPages(activeClient, chatList, label, { message ->
                mutableState.value = mutableState.value.copy(duplicateBusy = false, duplicateMessage = message)
            }) {
                activeClient.send(TdApi.GetChats(chatList, 2000)) { result ->
                    val chats = result as? TdApi.Chats
                    if (chats == null) {
                        mutableState.value = mutableState.value.copy(
                            duplicateBusy = false,
                            duplicateMessage = (result as? TdApi.Error)?.message ?: "Daftar chat Telegram tidak dapat dibaca."
                        )
                    } else {
                        chats.chatIds.forEach { chatId -> ids.add(chatId) }
                        done()
                    }
                }
            }
        }
        readList(TdApi.ChatListMain(), "utama") {
            readList(TdApi.ChatListArchive(), "arsip") {
                val loaded = mutableListOf<DuplicateChatItem>()
                val channels = mutableListOf<DuplicateChatItem>()
                val chatsToResolve = ids.toList()
                fun resolveAt(index: Int) {
                    if (index >= chatsToResolve.size) {
                        val prefs = appContext?.getSharedPreferences("iocloud_duplicate", Context.MODE_PRIVATE)
                        val selected = prefs?.getStringSet("sources", emptySet()).orEmpty()
                            .mapNotNull { it.toLongOrNull() }.toSet()
                        val target = prefs?.getLong("destination", 0L)?.takeIf { it != 0L }
                        mutableState.value = mutableState.value.copy(
                            duplicateSources = loaded.sortedBy { it.title.lowercase() },
                            duplicateDestinations = channels.sortedBy { it.title.lowercase() },
                            duplicateSelectedSourceIds = selected,
                            duplicateDestinationId = target?.takeIf { id -> channels.any { it.chatId == id } },
                            duplicateBusy = false,
                            duplicateMessage = "Ditemukan ${loaded.size} sumber dan ${channels.size} channel tujuan."
                        )
                        (loaded + channels).forEach { requestDuplicatePhoto(it.chatId) }
                        return
                    }
                    activeClient.send(TdApi.GetChat(chatsToResolve[index])) { result ->
                        val chat = result as? TdApi.Chat
                        if (chat == null) { resolveAt(index + 1); return@send }
                        val supergroup = chat.type as? TdApi.ChatTypeSupergroup
                        if (supergroup != null && supergroup.isChannel) {
                            channels += DuplicateChatItem(chat.id, chat.title.orEmpty(), "Channel")
                            loaded += DuplicateChatItem(chat.id, chat.title.orEmpty(), "Channel")
                            resolveAt(index + 1)
                        } else if (supergroup != null) {
                            loaded += DuplicateChatItem(chat.id, chat.title.orEmpty(), "Grup")
                            resolveAt(index + 1)
                        } else if (chat.type is TdApi.ChatTypeBasicGroup) {
                            loaded += DuplicateChatItem(chat.id, chat.title.orEmpty(), "Grup")
                            resolveAt(index + 1)
                        } else {
                            val privateType = chat.type as? TdApi.ChatTypePrivate
                            if (privateType == null) { resolveAt(index + 1); return@send }
                            activeClient.send(TdApi.GetUser(privateType.userId)) { userResult ->
                                val user = userResult as? TdApi.User
                                if (user?.type is TdApi.UserTypeBot) {
                                    loaded += DuplicateChatItem(chat.id, chat.title.orEmpty(), "Bot")
                                }
                                resolveAt(index + 1)
                            }
                        }
                    }
                }
                resolveAt(0)
            }
        }
    }

    private fun requestDuplicatePhoto(chatId: Long) {
        val activeClient = client ?: return
        activeClient.send(TdApi.GetChat(chatId)) { result ->
            val photo = (result as? TdApi.Chat)?.photo?.small ?: return@send
            val local = photo.local
            if (local?.isDownloadingCompleted == true && local.path.isNotBlank()) {
                updateDuplicatePhotoPath(chatId, local.path)
            } else if (photo.id > 0) {
                pendingDuplicatePhotoFiles[photo.id] = chatId
                activeClient.send(TdApi.DownloadFile(photo.id, 32, 0, 0, false)) { fileResult ->
                    (fileResult as? TdApi.File)?.let(::handleDuplicatePhotoFile)
                }
            }
        }
    }

    private fun handleDuplicateDownloadFile(file: TdApi.File) {
        val completion = pendingDuplicateDownloads[file.id] ?: return
        val local = file.local ?: return
        if (local.isDownloadingCompleted) {
            if (pendingDuplicateDownloads.remove(file.id, completion)) completion(file)
        } else if (!local.canBeDownloaded && !local.isDownloadingActive) {
            if (pendingDuplicateDownloads.remove(file.id, completion)) completion(file)
        }
    }

    private fun handleDuplicatePhotoFile(file: TdApi.File) {
        val chatId = pendingDuplicatePhotoFiles[file.id] ?: return
        val local = file.local ?: return
        if (local.isDownloadingCompleted && local.path.isNotBlank()) {
            pendingDuplicatePhotoFiles.remove(file.id)
            updateDuplicatePhotoPath(chatId, local.path)
        } else if (!local.canBeDownloaded && !local.isDownloadingActive) {
            pendingDuplicatePhotoFiles.remove(file.id)
        }
    }

    private fun updateDuplicatePhotoPath(chatId: Long, path: String) {
        val current = mutableState.value
        mutableState.value = current.copy(
            duplicateSources = current.duplicateSources.map { if (it.chatId == chatId) it.copy(photoPath = path) else it },
            duplicateDestinations = current.duplicateDestinations.map { if (it.chatId == chatId) it.copy(photoPath = path) else it }
        )
    }

    private var duplicateAnalysisGeneration = 0

    fun setDuplicateSourceSelected(chatId: Long, selected: Boolean) {
        val next = mutableState.value.duplicateSelectedSourceIds.toMutableSet().apply {
            if (selected) add(chatId) else remove(chatId)
        }
        mutableState.value = mutableState.value.copy(duplicateSelectedSourceIds = next)
        appContext?.getSharedPreferences("iocloud_duplicate", Context.MODE_PRIVATE)
            ?.edit()?.putStringSet("sources", next.map(Long::toString).toSet())?.apply()
        analyzeDuplicateSources(next)
    }

    private fun analyzeDuplicateSources(sourceIds: Set<Long>) {
        val generation = ++duplicateAnalysisGeneration
        if (sourceIds.isEmpty()) {
            mutableState.value = mutableState.value.copy(
                duplicateAnalysisBusy = false, duplicateAnalysisPhotoCount = 0,
                duplicateAnalysisVideoCount = 0, duplicateAnalysisScannedSources = 0
            )
            return
        }
        mutableState.value = mutableState.value.copy(
            duplicateAnalysisBusy = true, duplicateAnalysisPhotoCount = 0,
            duplicateAnalysisVideoCount = 0, duplicateAnalysisScannedSources = 0,
            duplicateMessage = "Menganalisis media dari sumber terpilih…"
        )
        val sources = sourceIds.toList()
        var photos = 0
        var videos = 0
        fun scan(index: Int) {
            if (generation != duplicateAnalysisGeneration) return
            if (index >= sources.size) {
                mutableState.value = mutableState.value.copy(
                    duplicateAnalysisBusy = false,
                    duplicateAnalysisPhotoCount = photos,
                    duplicateAnalysisVideoCount = videos,
                    duplicateAnalysisScannedSources = sources.size,
                    duplicateMessage = "Analisis selesai: ${photos + videos} media ditemukan."
                )
                return
            }
            collectDuplicateMessages(sources[index]) { messages, error ->
                if (generation != duplicateAnalysisGeneration) return@collectDuplicateMessages
                if (error == null) {
                    photos += messages.count { it.content is TdApi.MessagePhoto }
                    videos += messages.count { it.content is TdApi.MessageVideo }
                } else {
                    recordDuplicateError("Analisis sumber ${sources[index]} gagal: $error")
                }
                mutableState.value = mutableState.value.copy(
                    duplicateAnalysisPhotoCount = photos,
                    duplicateAnalysisVideoCount = videos,
                    duplicateAnalysisScannedSources = index + 1
                )
                scan(index + 1)
            }
        }
        scan(0)
    }

    fun setDuplicateDestination(chatId: Long) {
        mutableState.value = mutableState.value.copy(duplicateDestinationId = chatId)
        appContext?.getSharedPreferences("iocloud_duplicate", Context.MODE_PRIVATE)
            ?.edit()?.putLong("destination", chatId)?.apply()
    }

    fun createDuplicateChannel(title: String) {
        val name = title.trim()
        if (name.isBlank() || name.length > 128 || mutableState.value.stage != AuthStage.READY) {
            mutableState.value = mutableState.value.copy(duplicateMessage = "Nama channel harus berisi 1–128 karakter.")
            return
        }
        val activeClient = client ?: return
        mutableState.value = mutableState.value.copy(duplicateBusy = true, duplicateMessage = "Membuat channel tujuan…")
        activeClient.send(TdApi.CreateNewSupergroupChat(name, false, true, "Channel tujuan duplikasi iOCLOUD.", null, 0, false)) { result ->
            val chat = result as? TdApi.Chat
            if (chat == null) {
                mutableState.value = mutableState.value.copy(
                    duplicateBusy = false,
                    duplicateMessage = (result as? TdApi.Error)?.let { "Telegram (${it.code}): ${it.message}" }
                        ?: "Channel tujuan gagal dibuat."
                )
                return@send
            }
            val item = DuplicateChatItem(chat.id, chat.title.orEmpty(), "Channel")
            val current = mutableState.value
            mutableState.value = current.copy(
                duplicateDestinations = (current.duplicateDestinations.filterNot { it.chatId == chat.id } + item)
                    .sortedBy { it.title.lowercase() },
                duplicateDestinationId = chat.id,
                duplicateBusy = false,
                duplicateMessage = "Channel tujuan berhasil dibuat."
            )
            setDuplicateDestination(chat.id)
            requestDuplicatePhoto(chat.id)
        }
    }

    private data class DuplicateWorkBatch(val sourceChatId: Long, val messages: List<TdApi.Message>)

    fun startDuplicate() {
        val initial = mutableState.value
        val destinationId = initial.duplicateDestinationId
        val sources = initial.duplicateSelectedSourceIds.toList()
        if (initial.stage != AuthStage.READY || initial.duplicateBusy) return
        if (destinationId != null && destinationId in sources) {
            mutableState.value = initial.copy(duplicateMessage = "Channel tujuan tidak boleh dipilih sebagai sumber.")
            return
        }
        if (destinationId == null || sources.isEmpty()) {
            mutableState.value = initial.copy(duplicateMessage = "Pilih minimal satu sumber dan satu channel tujuan.")
            return
        }
        if (initial.duplicateDestinations.none { it.chatId == destinationId }) {
            mutableState.value = initial.copy(duplicateMessage = "Channel tujuan tidak ditemukan. Muat ulang daftar chat.")
            return
        }
        mutableState.value = initial.copy(
            duplicateStarted = true, duplicateBusy = true, duplicateProgress = 0,
            duplicateTotalMedia = 0, duplicateMovedMedia = 0, duplicateProcessedMedia = 0,
            duplicateSkippedMedia = 0, duplicateFailedMedia = 0, duplicateCurrentMedia = "",
            duplicateDownloadCompleted = 0, duplicateUploadCompleted = 0, duplicateQueueTotal = 0,
            duplicateDownloadBusy = false, duplicateUploadBusy = false,
            duplicateDownloadCurrent = "", duplicateUploadCurrent = "",
            duplicateCurrentSizeBytes = 0L, duplicateErrorDetails = emptyList(), duplicateSkipDetails = emptyList(),
            duplicateMessage = "Memeriksa sumber…"
        )
        verifyPublishPermission(destinationId) { allowed, permissionError ->
            if (!allowed) {
                mutableState.value = mutableState.value.copy(duplicateBusy = false)
                recordDuplicateError(permissionError ?: "Pemeriksaan izin channel tujuan gagal tanpa detail dari TDLib.")
                return@verifyPublishPermission
            }
            val database = runCatching { TelegramDuplicateDatabase(checkNotNull(appContext)) }.getOrElse {
                mutableState.value = mutableState.value.copy(duplicateBusy = false, duplicateMessage = it.message ?: "Database duplikasi gagal dibuka.")
                return@verifyPublishPermission
            }
            var startedAt = System.currentTimeMillis()
            mutableState.value = mutableState.value.copy(duplicateBusy = true, duplicateProgress = 0, duplicateTotalMedia = 0,
                duplicateMovedMedia = 0, duplicateProcessedMedia = 0, duplicateSkippedMedia = 0, duplicateFailedMedia = 0,
                duplicateErrorDetails = emptyList(), duplicateSkipDetails = emptyList(), duplicateCurrentMedia = "", duplicateCurrentSizeBytes = 0L, duplicatePerFileSeconds = 0L, duplicateElapsedSeconds = 0L,
                duplicateRemainingSeconds = 0L, duplicateEtaTimestamp = 0L, duplicateMessage = "Memeriksa seluruh sumber…")
            val work = mutableListOf<DuplicateWorkBatch>()
            fun collectSource(index: Int) {
                if (index >= sources.size) {
                    val total = work.sumOf { it.messages.size }
                    val transferTotal = work.sumOf { task ->
                        task.messages.count { message ->
                            val saved = database.get(task.sourceChatId, message.id, destinationId)
                            saved == null || saved.editDate != message.editDate
                        }
                    }
                    startedAt = System.currentTimeMillis()
                    mutableState.value = mutableState.value.copy(
                        duplicateTotalMedia = total,
                        duplicateQueueTotal = transferTotal,
                        duplicateDownloadCompleted = 0,
                        duplicateUploadCompleted = 0,
                        duplicateMessage = if (total == 0) "Tidak ada foto atau video pada sumber terpilih." else "Menyiapkan antrean $transferTotal media baru atau berubah dari $total media sumber…"
                    )
                    if (total == 0) {
                        database.close()
                        mutableState.value = mutableState.value.copy(duplicateBusy = false, duplicateProgress = 100)
                        return
                    }
                    fun processTask(taskIndex: Int) {
                        if (taskIndex >= work.size) {
                            database.close()
                            val final = mutableState.value
                            mutableState.value = final.copy(duplicateBusy = false, duplicateProgress = 100, duplicateCurrentMedia = "",
                                duplicateRemainingSeconds = 0L, duplicateEtaTimestamp = System.currentTimeMillis(),
                                duplicateMessage = "Selesai: ${final.duplicateMovedMedia} media dipindahkan, ${final.duplicateSkippedMedia} dilewati, ${final.duplicateFailedMedia} gagal.")
                            return
                        }
                        val task = work[taskIndex]
                        processDuplicateBatches(task.sourceChatId, destinationId, listOf(task.messages), 0, database) { moved, skipped, failed, label ->
                            val now = System.currentTimeMillis()
                            val old = mutableState.value
                            val processed = (old.duplicateProcessedMedia + moved + skipped + failed).coerceAtMost(old.duplicateTotalMedia)
                            val elapsed = ((now - startedAt) / 1000L).coerceAtLeast(0L)
                            val average = if (processed > 0) (elapsed.toDouble() / processed).toLong().coerceAtLeast(1L) else 0L
                            val remaining = (old.duplicateTotalMedia - processed).coerceAtLeast(0) * average
                            mutableState.value = old.copy(duplicateMovedMedia = old.duplicateMovedMedia + moved,
                                duplicateProcessedMedia = processed, duplicateSkippedMedia = old.duplicateSkippedMedia + skipped,
                                duplicateFailedMedia = old.duplicateFailedMedia + failed,
                                duplicateProgress = (processed * 100 / old.duplicateTotalMedia).coerceIn(0, 100),
                                duplicateCurrentMedia = label, duplicatePerFileSeconds = average, duplicateElapsedSeconds = elapsed,
                                duplicateRemainingSeconds = remaining, duplicateEtaTimestamp = if (remaining > 0L) now + remaining * 1000L else now,
                                duplicateMessage = "Memindahkan media…")
                            processTask(taskIndex + 1)
                        }
                    }
                    processTask(0)
                    return
                }
                mutableState.value = mutableState.value.copy(duplicateMessage = "Memeriksa sumber ${index + 1}/${sources.size}…")
                collectDuplicateMessages(sources[index]) { messages, error ->
                    if (error != null) {
                        recordDuplicateError("Sumber ${index + 1} (chat ${sources[index]}) gagal dibaca: $error")
                        collectSource(index + 1)
                    } else {
                        val media = messages.filter { it.content is TdApi.MessagePhoto || it.content is TdApi.MessageVideo }.sortedBy { it.id }
                        val batches = media.groupBy { it.mediaAlbumId.takeIf { album -> album != 0L } ?: -it.id }
                            .values.sortedBy { batch -> batch.minOfOrNull { it.id } ?: Long.MAX_VALUE }
                        batches.forEach { batch -> work += DuplicateWorkBatch(sources[index], batch) }
                        collectSource(index + 1)
                    }
                }
            }
            collectSource(0)
        }
    }

    private fun collectDuplicateMessages(sourceChatId: Long, callback: (List<TdApi.Message>, String?) -> Unit) {
        val activeClient = client ?: return callback(emptyList(), "Koneksi Telegram tidak tersedia.")
        val collected = mutableListOf<TdApi.Message>()
        fun page(cursor: Long) {
            activeClient.send(TdApi.GetChatHistory(sourceChatId, cursor, 0, 100, false)) { result ->
                val messages = (result as? TdApi.Messages)?.messages?.filterNotNull()
                if (messages == null) { callback(emptyList(), (result as? TdApi.Error)?.message ?: "Riwayat pesan tidak dapat dibaca."); return@send }
                collected += messages
                val next = messages.minOfOrNull { it.id } ?: 0L
                if (messages.size < 100 || next == 0L || (cursor != 0L && next >= cursor)) callback(collected.distinctBy { it.id }, null)
                else page(next)
            }
        }
        page(0L)
    }

    private fun processDuplicateBatches(sourceChatId: Long, destinationChatId: Long, batches: List<List<TdApi.Message>>,
        index: Int, database: TelegramDuplicateDatabase, onBatchComplete: (Int, Int, Int, String) -> Unit) {
        if (index >= batches.size) return
        val batch = batches[index].sortedBy { it.id }
        val existing = batch.map { database.get(sourceChatId, it.id, destinationChatId) }
        val changed = existing.anyIndexed { position, record -> record != null && record.editDate != batch[position].editDate }
        val firstMedia = batch.firstOrNull()
        val label = firstMedia?.let { (if (it.content is TdApi.MessageVideo) "Video" else "Foto") + " #" + it.id } ?: "Media"
        val sizeBytes = batch.sumOf { message ->
            when (val content = message.content) {
                is TdApi.MessageVideo -> content.video.video.size.toLong()
                is TdApi.MessagePhoto -> content.photo.sizes.maxOfOrNull { it.photo.size.toLong() } ?: 0L
                else -> 0L
            }
        }
        mutableState.value = mutableState.value.copy(duplicateCurrentMedia = label, duplicateCurrentSizeBytes = sizeBytes)
        if (existing.all { it != null } && !changed) {
            recordDuplicateSkip("$label dilewati: semua pesan pada sumber $sourceChatId sudah tercatat pernah berhasil disalin ke channel tujuan ini.")
            onBatchComplete(0, batch.size, 0, label)
            processDuplicateBatches(sourceChatId, destinationChatId, batches, index + 1, database, onBatchComplete)
            return
        }

        val toCopy = if (changed) batch else batch.filterIndexed { position, _ -> existing[position] == null }
        if (toCopy.isEmpty()) {
            onBatchComplete(0, existing.count { it != null }, 0, label)
            processDuplicateBatches(sourceChatId, destinationChatId, batches, index + 1, database, onBatchComplete)
            return
        }
        val activeClient = client ?: run {
            onBatchComplete(0, 0, toCopy.size, label)
            return
        }
        val context = appContext ?: run {
            recordDuplicateError("Cache sementara tidak tersedia untuk $label.")
            onBatchComplete(0, 0, toCopy.size, label)
            processDuplicateBatches(sourceChatId, destinationChatId, batches, index + 1, database, onBatchComplete)
            return
        }

        val temporaryFiles = mutableListOf<File>()
        val cachedMedia = mutableListOf<Pair<TdApi.Message, File>>()
        val alreadyPresent = if (changed) 0 else existing.count { it != null }
        val oldDestinationIds = if (changed) existing.filterNotNull()
            .map { it.destinationMessageId }.distinct().toLongArray() else longArrayOf()

        fun cleanupTemporaryFiles() {
            temporaryFiles.forEach { file ->
                if (file.exists() && !file.delete()) {
                    Log.w("iOCLOUD-Duplicate", "Cache sementara belum terhapus: ${file.absolutePath}")
                }
            }
            temporaryFiles.clear()
        }

        fun continueWithNextBatch(moved: Int, skipped: Int, failed: Int) {
            cleanupTemporaryFiles()
            onBatchComplete(moved, alreadyPresent + skipped, failed, label)
            processDuplicateBatches(sourceChatId, destinationChatId, batches, index + 1, database, onBatchComplete)
        }

        fun failBatch(detail: String, skipped: Boolean) {
            mutableState.value = mutableState.value.copy(
                duplicateDownloadBusy = false, duplicateUploadBusy = false,
                duplicateDownloadCurrent = "", duplicateUploadCurrent = ""
            )
            if (skipped) recordDuplicateSkip(detail) else recordDuplicateError(detail)
            continueWithNextBatch(0, if (skipped) toCopy.size else 0, if (skipped) 0 else toCopy.size)
        }

        fun sendCachedMedia() {
            mutableState.value = mutableState.value.copy(
                duplicateDownloadBusy = false, duplicateDownloadCurrent = "",
                duplicateUploadBusy = true, duplicateUploadCurrent = label,
                duplicateMessage = "Mengunggah media dari cache ke channel tujuan…"
            )
            if (cachedMedia.size != toCopy.size) {
                failBatch("$label gagal: jumlah file cache tidak sesuai dengan jumlah media sumber.", false)
                return
            }
            val inputContents = try {
                cachedMedia.map { (message, localFile) ->
                    when (val content = message.content) {
                        is TdApi.MessagePhoto -> {
                            val photoSize = content.photo.sizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
                            val inputPhoto = TdApi.InputPhoto(
                                TdApi.InputFileLocal(localFile.absolutePath), null, null, null,
                                photoSize?.width ?: 0, photoSize?.height ?: 0
                            )
                            TdApi.InputMessagePhoto(
                                inputPhoto, null, false, null, content.hasSpoiler
                            )
                        }
                        is TdApi.MessageVideo -> {
                            val inputVideo = TdApi.InputVideo(
                                TdApi.InputFileLocal(localFile.absolutePath), null, null, 0, null,
                                content.video.duration, content.video.width, content.video.height,
                                content.video.supportsStreaming
                            )
                            TdApi.InputMessageVideo(
                                inputVideo, null, false, null, content.hasSpoiler
                            )
                        }
                        else -> throw IllegalArgumentException("Jenis media sumber tidak didukung.")
                    }
                }.toTypedArray()
            } catch (error: Exception) {
                failBatch("$label gagal menyiapkan media untuk upload: ${error.localizedMessage ?: error.javaClass.simpleName}.", false)
                return
            }

            val sendFunction: TdApi.Function<*> = if (inputContents.size in 2..10) {
                TdApi.SendMessageAlbum(destinationChatId, null, null, null, inputContents)
            } else {
                TdApi.SendMessage(destinationChatId, null, null, null, null, inputContents.first())
            }
            activeClient.send(sendFunction) { sendResult ->
                val destinationMessages = when (sendResult) {
                    is TdApi.Messages -> sendResult.messages?.filterNotNull().orEmpty()
                    is TdApi.Message -> listOf(sendResult)
                    else -> emptyList()
                }
                if (destinationMessages.size != toCopy.size) {
                    val error = sendResult as? TdApi.Error
                    val reason = error?.let { "Telegram (${it.code}): ${it.message}" }
                        ?: "Telegram hanya mengembalikan ${destinationMessages.size} dari ${toCopy.size} pesan tujuan."
                    val sentIds = destinationMessages.map { it.id }.toLongArray()
                    if (sentIds.isNotEmpty()) activeClient.send(TdApi.DeleteMessages(destinationChatId, sentIds, true)) { }
                    failBatch("$label gagal diunggah ke channel tujuan: $reason", false)
                    return@send
                }

                fun saveNewMappings() {
                    try {
                        val records = toCopy.mapIndexed { position, source ->
                            val destination = destinationMessages[position]
                            TelegramDuplicateDatabase.Record(
                                sourceChatId, source.id, destinationChatId, destination.id,
                                source.editDate, source.mediaAlbumId
                            )
                        }
                        database.upsertAll(records)
                    } catch (error: Exception) {
                        val uploadedIds = destinationMessages.map { it.id }.toLongArray()
                        if (uploadedIds.isNotEmpty()) activeClient.send(TdApi.DeleteMessages(destinationChatId, uploadedIds, true)) { }
                        failBatch(
                            "$label sudah diunggah, tetapi pemetaan database gagal disimpan: ${error.localizedMessage ?: error.javaClass.simpleName}. Salinan baru dibersihkan agar tidak menjadi duplikat saat percobaan berikutnya.",
                            false
                        )
                        return
                    }
                    mutableState.value = mutableState.value.copy(
                        duplicateUploadCompleted = (mutableState.value.duplicateUploadCompleted + toCopy.size)
                            .coerceAtMost(mutableState.value.duplicateTotalMedia),
                        duplicateUploadBusy = false, duplicateUploadCurrent = ""
                    )
                    if (oldDestinationIds.isEmpty()) {
                        continueWithNextBatch(toCopy.size, 0, 0)
                    } else {
                        activeClient.send(TdApi.DeleteMessages(destinationChatId, oldDestinationIds, true)) { deleteResult ->
                            if (deleteResult !is TdApi.Ok) {
                                val error = deleteResult as? TdApi.Error
                                recordDuplicateError(error?.let {
                                    "Media baru $label sudah tersimpan, tetapi salinan lama gagal dihapus (${it.code}): ${it.message}"
                                } ?: "Media baru $label sudah tersimpan, tetapi Telegram gagal mengonfirmasi penghapusan salinan lama.")
                            }
                            continueWithNextBatch(toCopy.size, 0, 0)
                        }
                    }
                }

                // Upload first, persist the new mapping, then remove the previous destination
                // copy. The original source messages are never deleted.
                saveNewMappings()
            }
        }

        mutableState.value = mutableState.value.copy(
            duplicateDownloadBusy = true, duplicateUploadBusy = false,
            duplicateDownloadCurrent = label, duplicateUploadCurrent = "",
            duplicateMessage = "Mengunduh media ke cache sementara…"
        )
        lateinit var downloadNext: (Int) -> Unit
        downloadNext = { position ->
            if (position >= toCopy.size) {
                sendCachedMedia()
            } else {
                val source = toCopy[position]
                val sourceFile = when (val content = source.content) {
                    is TdApi.MessagePhoto -> content.photo.sizes.maxByOrNull {
                        it.width.toLong() * it.height.toLong()
                    }?.photo
                    is TdApi.MessageVideo -> content.video.video
                    else -> null
                }
                if (sourceFile == null || sourceFile.id == 0) {
                    failBatch("$label gagal: Telegram tidak menyediakan file foto/video untuk pesan ${source.id}.", false)
                } else {
                    fun copyDownloadedFile(downloadedFile: TdApi.File) {
                        val local = downloadedFile.local
                        val sourcePath = local?.path?.takeIf { it.isNotBlank() }
                        val downloaded = sourcePath?.let(::File)
                        if (local?.isDownloadingCompleted != true || downloaded?.isFile != true || downloaded.length() <= 0L) {
                            failBatch(
                                "$label gagal diunduh: Telegram belum menyediakan file lokal lengkap untuk pesan ${source.id}.",
                                local?.canBeDownloaded == false
                            )
                            return
                        }
                        runCatching {
                            val directory = File(context.cacheDir, "iocloud/duplicate-temp")
                            check(directory.exists() || directory.mkdirs()) { "Folder cache sementara gagal dibuat." }
                            val extension = when (val content = source.content) {
                                is TdApi.MessageVideo -> content.video.fileName.orEmpty()
                                    .substringAfterLast('.', "mp4").lowercase()
                                    .takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp4"
                                else -> "jpg"
                            }
                            val target = File(directory, "duplicate_${sourceChatId}_${source.id}_${UUID.randomUUID()}.$extension")
                            downloaded.copyTo(target, overwrite = false)
                            check(target.isFile && target.length() > 0L) { "Salinan cache sementara kosong." }
                            temporaryFiles += target
                            cachedMedia += source to target
                            val current = mutableState.value
                            mutableState.value = current.copy(
                                duplicateDownloadCompleted = (current.duplicateDownloadCompleted + 1).coerceAtMost(current.duplicateTotalMedia),
                                duplicateDownloadBusy = true,
                                duplicateDownloadCurrent = "Unduhan selesai: ${source.id}",
                                duplicateMessage = "Mengunduh media ke cache sementara…"
                            )
                            downloadNext(position + 1)
                        }.onFailure { error ->
                            failBatch(
                                "$label gagal menyiapkan cache pesan ${source.id}: ${error.localizedMessage ?: error.javaClass.simpleName}.",
                                false
                            )
                        }
                    }

                    val local = sourceFile.local
                    if (local?.isDownloadingCompleted == true && local.path.isNotBlank()) {
                        copyDownloadedFile(sourceFile)
                    } else if (local?.canBeDownloaded != true) {
                        failBatch(
                            "Pesan ${source.id} di chat $sourceChatId dilewati: Telegram tidak mengizinkan file ini diunduh (canBeDownloaded=false).",
                            true
                        )
                    } else {
                        val completion: (TdApi.File) -> Unit = { downloadedFile ->
                            copyDownloadedFile(downloadedFile)
                        }
                        pendingDuplicateDownloads[sourceFile.id] = completion
                        activeClient.send(TdApi.DownloadFile(sourceFile.id, 32, 0L, 0L, true)) { downloadResult ->
                            val downloadedFile = downloadResult as? TdApi.File
                            if (downloadedFile == null) {
                                pendingDuplicateDownloads.remove(sourceFile.id, completion)
                                val error = downloadResult as? TdApi.Error
                                failBatch(
                                    error?.let { "Unduhan pesan ${source.id} gagal (${it.code}): ${it.message}" }
                                        ?: "Unduhan pesan ${source.id} gagal: respons TDLib ${downloadResult.javaClass.simpleName}.",
                                    false
                                )
                            } else {
                                // DownloadFile may return before the file is complete.
                                // Wait for UpdateFile before copying it into the temporary cache.
                                handleDuplicateDownloadFile(downloadedFile)
                            }
                        }
                    }
                }
            }
        }

        lateinit var checkCopyPermission: (Int) -> Unit
        checkCopyPermission = { position ->
            if (position >= toCopy.size) {
                downloadNext(0)
            } else {
                val source = toCopy[position]
                activeClient.send(TdApi.GetMessageProperties(sourceChatId, source.id)) { propertiesResult ->
                    val properties = propertiesResult as? TdApi.MessageProperties
                    if (properties == null) {
                        val error = propertiesResult as? TdApi.Error
                        failBatch(error?.let {
                            "Pemeriksaan izin pesan ${source.id} gagal (${it.code}): ${it.message}"
                        } ?: "Pemeriksaan izin pesan ${source.id} mengembalikan ${propertiesResult.javaClass.simpleName}.", false)
                    } else if (!properties.canBeCopied) {
                        // Respect Telegram content protection: never use download/re-upload
                        // to bypass a message marked as non-copyable by Telegram.
                        failBatch(
                            "Pesan ${source.id} di chat $sourceChatId dilewati: Telegram menyatakan pesan ini tidak dapat disalin (canBeCopied=false).",
                            true
                        )
                    } else {
                        checkCopyPermission(position + 1)
                    }
                }
            }
        }
        checkCopyPermission(0)
    }

    private inline fun <T> List<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean {
        forEachIndexed { index, item -> if (predicate(index, item)) return true }
        return false
    }

    private fun send(function: TdApi.Function<*>) {
        val activeClient = client ?: run {
            setError("Koneksi Telegram belum diinisialisasi.")
            return
        }
        val generation = clientGeneration
        mutableState.value = mutableState.value.copy(isBusy = true, message = "Mengirim permintaan ke Telegram…")
        activeClient.send(function) { result ->
            if (generation != clientGeneration) return@send
            if (result is TdApi.Error) {
                val message = "Telegram (${result.code}): ${result.message}"
                if (function is TdApi.SetTdlibParameters) {
                    markClientFailed(generation, message)
                } else {
                    mutableState.value = mutableState.value.copy(message = message, isBusy = false)
                }
            } else if (result is TdApi.Ok) {
                if (function is TdApi.SetTdlibParameters &&
                    mutableState.value.stage == AuthStage.INITIALIZING
                ) {
                    mutableState.value = mutableState.value.copy(
                        message = "Parameter tersimpan. Menunggu status autentikasi Telegram…",
                        isBusy = true
                    )
                    armInitializationTimeout(generation)
                } else {
                    mutableState.value = mutableState.value.copy(isBusy = false)
                }
            }
        }
    }

    private fun setError(message: String) {
        markClientFailed(clientGeneration, message)
    }

    private const val CHANNEL_TITLE = "iOCLOUD"
    private const val MAX_UPLOAD_BYTES = 2_000_000_000L
}