package com.github.gitlqr.agpcompat

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * 项目打开时兜底检查一次老版本 AGP AAR 依赖，防止上次同步后尚未补全 classes.jar。
 */
class AgpCompatStartupActivity : ProjectActivity {

    override suspend fun execute(project: Project) {
        LegacyAarClassesFixer.fixAsync(project, notifyWhenEmpty = false)
    }
}
