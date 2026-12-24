package com.github.gitlqr.agpcompat

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.diagnostic.ControlFlowException
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.OrderRootType
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.StandardFileSystems
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.util.io.URLUtil
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 修复新版 Android Studio 同步老版本 AGP（如 AGP 3.x）工程时，
 * AAR 依赖只挂载了 AndroidManifest.xml / res 而漏挂 jars/classes.jar 导致代码标红的问题。
 */
object LegacyAarClassesFixer {

    private const val NOTIFICATION_GROUP_ID = "AGP Compat"
    private const val GRADLE_LIBRARY_PREFIX = "Gradle:"
    private const val TRANSFORMS_1_MARKER = "/transforms-1/files-1.1/"
    private const val TRANSFORMS_2_MARKER = "/transforms-2/files-2.1/"
    private const val AAR_DIR_MARKER = ".aar/"
    private const val EMPTY_RESULT_MESSAGE = "No missing classes.jar found in legacy AGP AAR libraries."

    private val FIX_STATE_KEY = Key.create<FixState>("com.github.gitlqr.agpcompat.aar.fix.state")
    private val LOG = Logger.getInstance(LegacyAarClassesFixer::class.java)

    /**
     * 异步扫描并在 EDT WriteAction 中补全缺失的 AAR classes.jar 及内嵌 libs 下的 jar。
     *
     * @param project 当前打开的工程
     * @param notifyWhenEmpty 未发现缺失项时是否仍弹出通知（手动触发时为 true，自动触发时为 false）
     */
    fun fixAsync(project: Project, notifyWhenEmpty: Boolean) {
        if (project.isDisposed) return

        val state = getOrCreateFixState(project)
        if (notifyWhenEmpty) {
            state.pendingNotifyWhenEmpty.set(true)
        }
        if (!state.inProgress.compareAndSet(false, true)) {
            state.rerunRequested.set(true)
            return
        }

        val effectiveNotifyWhenEmpty = state.pendingNotifyWhenEmpty.getAndSet(false) || notifyWhenEmpty
        try {
            ApplicationManager.getApplication().executeOnPooledThread {
                var handedOffToEdt = false
                try {
                    if (project.isDisposed) return@executeOnPooledThread

                    val snapshots = ReadAction.compute<List<LibrarySnapshot>, RuntimeException> {
                        if (project.isDisposed) return@compute emptyList()
                        val table = LibraryTablesRegistrar.getInstance().getLibraryTable(project)
                        table.libraries.mapNotNull { lib ->
                            val name = lib.name ?: return@mapNotNull null
                            if (!name.startsWith(GRADLE_LIBRARY_PREFIX)) return@mapNotNull null
                            LibrarySnapshot(name, lib.getUrls(OrderRootType.CLASSES).toList())
                        }
                    }

                    val pendingPatches = snapshots.mapNotNull { snapshot ->
                        findMissingJars(snapshot)
                    }

                    if (pendingPatches.isEmpty()) {
                        notifyEmptyIfNeeded(project, effectiveNotifyWhenEmpty)
                        return@executeOnPooledThread
                    }

                    // 在后台线程提前刷新 VFS，确保 WriteAction 挂载时 VFS 节点可见，且避免 EDT 磁盘 I/O
                    val localFs = LocalFileSystem.getInstance()
                    pendingPatches.forEach { patch ->
                        patch.missingEntries.forEach { entry ->
                            localFs.refreshAndFindFileByIoFile(entry.file)
                        }
                    }

                    ApplicationManager.getApplication().invokeLater({
                        try {
                            if (project.isDisposed) return@invokeLater
                            val result = applyPatchesOnEdt(project, pendingPatches)
                            if (result.fixedLibraries > 0) {
                                LOG.info(
                                    "Attached ${result.attachedJars} JAR(s) to ${result.fixedLibraries} legacy AAR library(ies) " +
                                        "in project '${project.name}'."
                                )
                                notify(
                                    project,
                                    "Attached ${result.attachedJars} JAR(s) to ${result.fixedLibraries} legacy AAR library(ies).",
                                    NotificationType.INFORMATION
                                )
                            } else {
                                notifyEmptyIfNeeded(project, effectiveNotifyWhenEmpty)
                            }
                        } finally {
                            finishAndMaybeRerun(project, state)
                        }
                    }, project.disposed)
                    handedOffToEdt = true
                } finally {
                    if (!handedOffToEdt) {
                        finishAndMaybeRerun(project, state)
                    }
                }
            }
        } catch (t: Throwable) {
            state.inProgress.set(false)
            throw t
        }
    }

    private fun finishAndMaybeRerun(project: Project, state: FixState) {
        state.inProgress.set(false)
        if (!project.isDisposed && state.rerunRequested.getAndSet(false)) {
            val rerunNotify = state.pendingNotifyWhenEmpty.getAndSet(false)
            fixAsync(project, rerunNotify)
        }
    }

    private fun getOrCreateFixState(project: Project): FixState {
        project.getUserData(FIX_STATE_KEY)?.let { return it }
        synchronized(project) {
            return project.getUserData(FIX_STATE_KEY) ?: FixState().also {
                project.putUserData(FIX_STATE_KEY, it)
            }
        }
    }

    private fun hasJarRoot(urls: Collection<String>): Boolean {
        return urls.any { it.startsWith(StandardFileSystems.JAR_PROTOCOL_PREFIX) }
    }

    private fun extractAarRootDir(classUrl: String): File? {
        if (!classUrl.startsWith(StandardFileSystems.FILE_PROTOCOL_PREFIX)) return null

        val normalizedPath = FileUtil.toSystemIndependentName(VfsUtilCore.urlToPath(classUrl))

        val t1Idx = normalizedPath.indexOf(TRANSFORMS_1_MARKER)
        if (t1Idx >= 0) {
            val searchFrom = t1Idx + TRANSFORMS_1_MARKER.length
            val aarMarkerIdx = normalizedPath.indexOf(AAR_DIR_MARKER, searchFrom)
            if (aarMarkerIdx < 0) return null

            val hashStartIdx = aarMarkerIdx + AAR_DIR_MARKER.length
            if (hashStartIdx >= normalizedPath.length) return null

            val hashEndIdx = normalizedPath.indexOf('/', hashStartIdx)
            val aarRootPath = if (hashEndIdx < 0) normalizedPath else normalizedPath.substring(0, hashEndIdx)
            return File(aarRootPath).takeIf { it.isDirectory }
        }

        val t2Idx = normalizedPath.indexOf(TRANSFORMS_2_MARKER)
        if (t2Idx >= 0) {
            // transforms-2/files-2.1/<hash>/<unpacked-dir>/(AndroidManifest.xml|res|...)
            val hashStartIdx = t2Idx + TRANSFORMS_2_MARKER.length
            val hashEndIdx = normalizedPath.indexOf('/', hashStartIdx)
            if (hashEndIdx < 0 || hashEndIdx + 1 >= normalizedPath.length) return null

            val dirStartIdx = hashEndIdx + 1
            val dirEndIdx = normalizedPath.indexOf('/', dirStartIdx)
            val aarRootPath = if (dirEndIdx < 0) normalizedPath else normalizedPath.substring(0, dirEndIdx)
            return File(aarRootPath).takeIf { it.isDirectory }
        }

        return null
    }

    private fun collectAarJars(aarRootDir: File): List<File> {
        val jars = LinkedHashMap<String, File>()

        val primaryJar = File(aarRootDir, "jars/classes.jar").takeIf { it.isFile }
            ?: File(aarRootDir, "classes.jar").takeIf { it.isFile }
        if (primaryJar != null) {
            jars[FileUtil.toSystemIndependentName(primaryJar.absolutePath)] = primaryJar
        }

        listOf(File(aarRootDir, "jars/libs"), File(aarRootDir, "libs")).forEach { libsDir ->
            if (!libsDir.isDirectory) return@forEach
            libsDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".jar", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?.forEach { jarFile ->
                    jars[FileUtil.toSystemIndependentName(jarFile.absolutePath)] = jarFile
                }
        }

        return jars.values.toList()
    }

    private fun toJarRootUrl(jarFile: File): String {
        val normalized = FileUtil.toSystemIndependentName(jarFile.absolutePath)
        return StandardFileSystems.JAR_PROTOCOL_PREFIX + normalized + URLUtil.JAR_SEPARATOR
    }

    private fun findMissingJars(snapshot: LibrarySnapshot): PendingPatch? {
        // 只要该 Library 已挂载任意 jar:// 根路径，说明当前 AS 与 AGP 兼容正常，直接跳过零干预
        if (hasJarRoot(snapshot.classUrls)) return null

        val existingUrls = snapshot.classUrls.toSet()
        val aarRootDirs = LinkedHashMap<String, File>()

        for (url in snapshot.classUrls) {
            val rootDir = extractAarRootDir(url) ?: continue
            aarRootDirs[FileUtil.toSystemIndependentName(rootDir.absolutePath)] = rootDir
        }
        if (aarRootDirs.isEmpty()) return null

        val missingEntries = mutableListOf<MissingJarEntry>()
        for (rootDir in aarRootDirs.values) {
            for (jarFile in collectAarJars(rootDir)) {
                val jarUrl = toJarRootUrl(jarFile)
                if (jarUrl !in existingUrls) {
                    missingEntries.add(MissingJarEntry(jarFile, jarUrl))
                }
            }
        }

        return if (missingEntries.isEmpty()) {
            null
        } else {
            PendingPatch(snapshot.libraryName, missingEntries)
        }
    }

    private fun applyPatchesOnEdt(project: Project, patches: List<PendingPatch>): FixResult {
        var fixedLibraries = 0
        var attachedJars = 0

        WriteAction.run<Throwable> {
            if (project.isDisposed) return@run

            val table = LibraryTablesRegistrar.getInstance().getLibraryTable(project)
            for (patch in patches) {
                val library = table.getLibraryByName(patch.libraryName) ?: continue
                val currentUrls = library.getUrls(OrderRootType.CLASSES).toSet()
                if (hasJarRoot(currentUrls)) continue
                val urlsToAdd = patch.missingEntries
                    .map { it.jarRootUrl }
                    .filter { it !in currentUrls }

                if (urlsToAdd.isEmpty()) continue

                val model = library.modifiableModel
                var committed = false
                try {
                    urlsToAdd.forEach { url ->
                        model.addRoot(url, OrderRootType.CLASSES)
                    }
                    model.commit()
                    committed = true
                    fixedLibraries++
                    attachedJars += urlsToAdd.size
                } catch (e: Throwable) {
                    if (e is ControlFlowException) throw e
                    LOG.warn("Failed to attach JARs to library '${patch.libraryName}'", e)
                } finally {
                    if (!committed) {
                        Disposer.dispose(model)
                    }
                }
            }
        }

        return FixResult(fixedLibraries, attachedJars)
    }

    private fun notifyEmptyIfNeeded(project: Project, notifyWhenEmpty: Boolean) {
        if (notifyWhenEmpty) {
            notify(project, EMPTY_RESULT_MESSAGE, NotificationType.INFORMATION)
        }
    }

    private fun notify(project: Project, content: String, type: NotificationType) {
        if (project.isDisposed) return
        NotificationGroupManager.getInstance()
            .getNotificationGroup(NOTIFICATION_GROUP_ID)
            .createNotification("AGP Compat", content, type)
            .notify(project)
    }

    private class FixState {
        val inProgress = AtomicBoolean(false)
        val rerunRequested = AtomicBoolean(false)
        val pendingNotifyWhenEmpty = AtomicBoolean(false)
    }

    private data class LibrarySnapshot(
        val libraryName: String,
        val classUrls: List<String>
    )

    private data class MissingJarEntry(
        val file: File,
        val jarRootUrl: String
    )

    private data class PendingPatch(
        val libraryName: String,
        val missingEntries: List<MissingJarEntry>
    )

    private data class FixResult(
        val fixedLibraries: Int,
        val attachedJars: Int
    )
}
