package top.apricityx.workshop

import android.app.Application
import java.io.File
import top.apricityx.workshop.workshop.DownloadedFileInfo

class DownloadCenterTaskFinalizer(
    application: Application,
    private val publicExportManager: WorkshopPublicExportManager = WorkshopPublicExportManager(application),
    private val modLibraryRepository: ModLibraryRepository = ModLibraryRepository(application),
    private val previewImageCache: WorkshopPreviewImageCache = WorkshopPreviewImageCache(application),
) {
    suspend fun finalizeSuccessfulDownload(
        task: DownloadCenterTaskUiState,
        stagingDir: File,
        downloadedFiles: List<DownloadedFileInfo>,
        log: suspend (String) -> Unit,
    ): FinalizedDownloadArtifacts {
        log("开始整理下载结果。stagingDir=${stagingDir.absolutePath} files=${downloadedFiles.size}")
        val metadata = readWorkshopDownloadMetadata(stagingDir)
        val resolvedItemTitle = metadata?.title?.takeIf(String::isNotBlank) ?: task.itemTitle
        val version = resolveWorkshopModVersion(metadata)
        log("解析元数据完成。resolvedItemTitle=$resolvedItemTitle")
        val exportFiles = renameSinglePayloadToModId(stagingDir, downloadedFiles, task.publishedFileId)
        log("导出文件准备：input=${downloadedFiles.size} export=${exportFiles.size}（单文件按 mod ID 命名）")
        val exportedFiles = publicExportManager.exportDownloadedFiles(
            gameTitle = task.gameTitle,
            itemTitle = resolvedItemTitle,
            versionId = "",
            stagingDir = stagingDir,
            files = exportFiles,
            log = log,
        )
        log("公共导出完成。exportedFiles=${exportedFiles.size}")
        val previewImagePath = cachePreviewImage(
            task = task,
            previewImageUrl = metadata?.previewImageUrl,
            log = log,
        )
        log("封面缓存阶段结束。previewImagePath=${previewImagePath ?: "<none>"}")
        syncModLibrary(
            task = task,
            itemTitle = resolvedItemTitle,
            description = metadata?.description.orEmpty(),
            version = version,
            previewImagePath = previewImagePath,
            previewImageUrl = metadata?.previewImageUrl.orEmpty(),
            exportedFiles = exportedFiles,
            log = log,
        )
        log("模组库同步阶段结束。")
        return FinalizedDownloadArtifacts(
            itemTitle = resolvedItemTitle,
            exportedFiles = exportedFiles,
        )
    }

    private suspend fun cachePreviewImage(
        task: DownloadCenterTaskUiState,
        previewImageUrl: String?,
        log: suspend (String) -> Unit,
    ): String? {
        log("开始缓存模组封面。previewImageUrl=${previewImageUrl ?: "<none>"}")
        return runCatching {
            previewImageCache.cachePreviewImage(
                appId = task.appId,
                publishedFileId = task.publishedFileId,
                imageUrl = previewImageUrl,
            )
        }.fold(
            onSuccess = { path ->
                log("模组封面缓存完成。path=${path ?: "<none>"}")
                path
            },
            onFailure = { error ->
            log("模组封面缓存失败：${error.summary()}")
            null
            },
        )
    }

    private suspend fun syncModLibrary(
        task: DownloadCenterTaskUiState,
        itemTitle: String,
        description: String,
        version: WorkshopModVersion,
        previewImagePath: String?,
        previewImageUrl: String,
        exportedFiles: List<ExportedDownloadFile>,
        log: suspend (String) -> Unit,
    ) {
        log("开始同步模组库索引。exportedFiles=${exportedFiles.size}")
        val result = runCatching {
            modLibraryRepository.upsertDownloadedMod(
                appId = task.appId,
                publishedFileId = task.publishedFileId,
                gameTitle = task.gameTitle,
                itemTitle = itemTitle,
                description = description,
                previewImagePath = previewImagePath,
                previewImageUrl = previewImageUrl,
                versionId = version.versionId,
                versionUpdatedAtMillis = version.updatedAtMillis,
                files = exportedFiles,
            )
        }
        if (result.isSuccess) {
            log("模组库索引更新完成。")
        } else {
            log("模组库索引更新失败：${result.exceptionOrNull()?.summary() ?: "未知错误"}")
        }
    }
    /** 单文件结果重命名为 `<modId>.<原扩展名>`（如 2128885110.zip）。多文件/失败原样返回。 */
    private fun renameSinglePayloadToModId(
        stagingDir: File,
        files: List<DownloadedFileInfo>,
        publishedFileId: ULong,
    ): List<DownloadedFileInfo> {
        if (files.size != 1) return files
        val only = files.first()
        val src = File(stagingDir, only.relativePath.replace('/', File.separatorChar))
        if (!src.isFile) return files
        val ext = src.name.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 8 }
        val newName = if (ext != null) "$publishedFileId.$ext" else "$publishedFileId"
        if (src.name == newName) return files
        return runCatching {
            val dst = File(stagingDir, newName)
            if (dst.exists()) dst.delete()
            if (!src.renameTo(dst)) { src.copyTo(dst, overwrite = true); src.delete() }
            if (dst.isFile) listOf(DownloadedFileInfo(newName, dst.length(), System.currentTimeMillis())) else files
        }.getOrElse { files }
    }
}

data class FinalizedDownloadArtifacts(
    val itemTitle: String,
    val exportedFiles: List<ExportedDownloadFile>,
)

private fun Throwable.summary(): String =
    message ?: this::class.simpleName ?: "未知错误"
