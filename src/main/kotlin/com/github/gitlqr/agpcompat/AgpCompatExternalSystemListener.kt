package com.github.gitlqr.agpcompat

import com.intellij.openapi.externalSystem.service.project.manage.ProjectDataImportListener
import com.intellij.openapi.project.Project

/**
 * 监听 Gradle 等 External System Sync 完成事件，自动补全老版本 AGP AAR 缺失的 classes.jar。
 */
class AgpCompatExternalSystemListener(private val project: Project) : ProjectDataImportListener {

    override fun onFinalTasksFinished(projectPath: String?) {
        LegacyAarClassesFixer.fixAsync(project, notifyWhenEmpty = false)
    }
}
