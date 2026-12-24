package com.github.gitlqr.agpcompat

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent

/**
 * Tools 菜单手动触发入口：立即扫描并补全当前工程老版本 AGP AAR 缺失的 classes.jar。
 */
class FixLegacyAarClassesAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        LegacyAarClassesFixer.fixAsync(project, notifyWhenEmpty = true)
    }
}
