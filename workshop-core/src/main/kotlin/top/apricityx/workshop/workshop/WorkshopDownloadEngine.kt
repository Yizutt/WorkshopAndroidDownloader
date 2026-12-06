package top.apricityx.workshop.workshop

import top.apricityx.workshop.steam.protocol.CmServer
import top.apricityx.workshop.steam.protocol.OkHttpSteamCmSession
import top.apricityx.workshop.steam.protocol.SessionContext
import top.apricityx.workshop.steam.protocol.SteamCmSession
import top.apricityx.workshop.steam.protocol.SteamDirectoryClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import top.apricityx.workshop.steam.protocol.newDefaultOkHttpClient
import java.io.File
import java.time.Instant

class WorkshopDownloadEngine(
    private val resolver: PublishedFileResolver,
    private val directDownloader: DirectWorkshopDownloader,
    private val ugcWorkshopDownloader: UgcWorkshopDownloader,
) {
    fun download(request: WorkshopDownloadRequest): Flow<DownloadEvent> = channelFlow {
        request.outputDir.mkdirs()
        val logFile = File(request.outputDir, "download.log").apply {
            parentFile?.mkdirs()
            writeText("")
        }
        val metadataFile = File(request.outputDir, "metadata.json")
        val completedFiles = linkedMapOf<String, DownloadedFileInfo>()

        suspend fun emitEvent(event: DownloadEvent) {
            if (event is DownloadEvent.FileCompleted) {
                completedFiles[event.file.relativePath] = event.file
            }
            send(event)
        }

        suspend fun emitLog(message: String) {
            runCatching {
                logFile.parentFile?.mkdirs()
                logFile.appendText("[${Instant.now()}] $message\n")
            }
            send(DownloadEvent.LogAppended(message))
        }

        try {
            send(DownloadEvent.StateChanged(DownloadState.Resolving))
            emitLog("Resolving workshop metadata for app=${request.appId} publishedFileId=${request.publishedFileId}")

            val resolved = resolver.resolve(request.appId, request.publishedFileId)
            runCatching { metadataFile.parentFile?.mkdirs(); metadataFile.writeText(resolved.metadataJson) }
            emitLog("Metadata saved to ${metadataFile.name}")

            when (resolved) {
                is ResolvedWorkshopItem.DirectUrlItem -> {
                    send(DownloadEvent.StateChanged(DownloadState.Downloading))
                    emitLog("Using file_url direct download path")
                    directDownloader.download(request, resolved, ::emitEvent, ::emitLog)
                }

                is ResolvedWorkshopItem.UgcManifestItem -> {
                    send(DownloadEvent.StateChanged(DownloadState.Connecting))
                    emitLog("Using UGC manifest path manifest=${resolved.manifestId} depot=${resolved.depotId}")
                    ugcWorkshopDownloader.download(request, resolved, ::emitEvent, ::emitLog)
                }
            }

            val files = completedFiles
                .values
                .sortedBy(DownloadedFileInfo::relativePath)
                .ifEmpty { discoverFiles(request.outputDir) }
            send(DownloadEvent.StateChanged(DownloadState.Success))
            emitLog("Download finished with ${files.size} discovered files")
            send(DownloadEvent.Completed(files))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val failureMessage = error.userVisibleDownloadFailureMessage()
            send(DownloadEvent.LogAppended("Download failed: $failureMessage"))
            send(DownloadEvent.StateChanged(DownloadState.Failed))
            send(DownloadEvent.Failed(failureMessage))
        }
    }

    /** 直接下载某个游戏 depot（游戏本体/DLC 内容）：复用 UGC depot 拉取管线。 */
    fun downloadDepot(
        appId: UInt,
        depotId: UInt,
        manifestId: ULong,
        title: String,
        outputDir: File,
    ): Flow<DownloadEvent> = channelFlow {
        outputDir.mkdirs()
        val logFile = File(outputDir, "download.log").apply { parentFile?.mkdirs(); runCatching { writeText("") } }
        suspend fun emitLog(message: String) {
            runCatching { logFile.parentFile?.mkdirs(); logFile.appendText("[${Instant.now()}] $message\n") }
            send(DownloadEvent.LogAppended(message))
        }
        try {
            send(DownloadEvent.StateChanged(DownloadState.Connecting))
            emitLog("Depot download app=$appId depot=$depotId manifest=$manifestId")
            ugcWorkshopDownloader.download(
                request = WorkshopDownloadRequest(appId = appId, publishedFileId = 0uL, outputDir = outputDir),
                item = ResolvedWorkshopItem.UgcManifestItem(manifestId = manifestId, depotId = depotId, title = title, metadataJson = ""),
                emit = { send(it) },
                log = { emitLog(it) },
            )
            val files = discoverFiles(outputDir)
            emitLog("Depot download finished. files=${files.size}")
            send(DownloadEvent.Completed(files))
            send(DownloadEvent.StateChanged(DownloadState.Success))
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            emitLog("Depot download failed: ${error.message}")
            send(DownloadEvent.Failed(error.message ?: "depot download failed"))
            send(DownloadEvent.StateChanged(DownloadState.Failed))
        }
    }

    companion object {
        fun createDefault(
            client: OkHttpClient = newDefaultOkHttpClient(),
            sessionFactory: () -> SteamCmSession = { OkHttpSteamCmSession(client) },
            sessionConnector: suspend (SteamCmSession, List<CmServer>) -> SessionContext = { session, servers ->
                session.connectAnonymous(servers)
            },
            maxConcurrentChunks: Int = UgcWorkshopDownloader.DEFAULT_MAX_CONCURRENT_CHUNKS,
            allowPublicCdnFallbackOnSessionFailure: Boolean = true,
            publishedFileLanguage: String? = null,
        ): WorkshopDownloadEngine {
            val directoryClient = SteamDirectoryClient(client)
            return WorkshopDownloadEngine(
                resolver = PublishedFileResolver(
                    client = client,
                    json = Json { ignoreUnknownKeys = true },
                    language = publishedFileLanguage,
                ),
                directDownloader = DirectWorkshopDownloader(client),
                ugcWorkshopDownloader = UgcWorkshopDownloader(
                    client = client,
                    directoryClient = directoryClient,
                    maxConcurrentChunks = maxConcurrentChunks,
                    sessionFactory = sessionFactory,
                    sessionConnector = sessionConnector,
                    allowPublicCdnFallbackOnSessionFailure = allowPublicCdnFallbackOnSessionFailure,
                ),
            )
        }
    }
}

private fun discoverFiles(root: File): List<DownloadedFileInfo> {
    if (!root.exists()) {
        return emptyList()
    }

    return root.walkTopDown()
        .filter { it.isFile }
        .filterNot { it.name == "metadata.json" || it.name == "download.log" || it.extension == "tmp" || it.extension == "part" }
        .filterNot { it.toRelativeString(root).startsWith(".chunks") }
        .map {
            DownloadedFileInfo(
                relativePath = it.toRelativeString(root).replace(File.separatorChar, '/'),
                sizeBytes = it.length(),
                modifiedEpochMillis = it.lastModified(),
            )
        }
        .toList()
}
