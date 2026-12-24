[English](README.md) | 简体中文

# intellij-agp-compat

一款面向 Android Studio / IntelliJ IDEA 的轻量级兼容插件，用于修复较新版 IDE（如 Android Studio Iguana 2023.2+）同步老版本 AGP（如 AGP 3.x）工程时的依赖索引异常。

## 解决什么问题

在新版 Android Studio 中同步老版本 AGP 3.x 工程时，远程 Maven `@aar` 与本地 `.aar` 依赖在 IDE 模型里往往只挂载了 `AndroidManifest.xml` / `res`，漏掉了 Gradle `transforms-1` / `transforms-2` 缓存中已经解压好的 `jars/classes.jar`（及内嵌 `libs/*.jar`），导致编辑器中大量引用标红无法跳转。

本插件在 Gradle Sync 完成后自动扫描工程中的 Gradle AAR 依赖，直接从已有 `transforms-1` / `transforms-2` 解压目录补全 `classes.jar` 与 `libs/*.jar`：

- **零工程侵入**：无需修改项目 `build.gradle`，不影响命令行 / CI 构建。
- **零磁盘拷贝**：直接引用 Gradle 缓存中的 `classes.jar`，不往项目 `build/` 目录复制文件。
- **保留源码与文档**：在原 Library 上原地补全 `CLASSES`，完整保留原有 `SOURCES` 与 `JAVADOC` 跳转。
- **现代 AGP 零干预**：已挂载任意 `jar://` 根路径或使用 `transforms-3` 及以上缓存的依赖将直接跳过。

## 安装方式

### 方式一：通过自定义插件仓库安装（推荐，支持自动更新）

1. 打开 Android Studio：`Settings` -> `Plugins` -> 点击右上角齿轮图标 -> `Manage Plugin Repositories...`
2. 添加以下仓库地址：
   ```text
   https://raw.githubusercontent.com/GitLqr/intellij-agp-compat/main/updatePlugins.xml
   ```
3. 回到 `Marketplace` 标签页搜索 **`AGP Compat`** 并点击 `Install`，安装后重启 IDE 即可。

### 方式二：离线安装（GitHub Releases）

1. 前往 [Releases](https://github.com/GitLqr/intellij-agp-compat/releases) 下载最新版本的 `intellij-agp-compat-x.y.z.zip`。
2. 打开 Android Studio：`Settings` -> `Plugins` -> 点击右上角齿轮图标 -> `Install Plugin from Disk...`，选择下载的 `.zip` 文件并重启 IDE。

## 使用说明

- **自动修复**：每次 Gradle Sync 完成或打开项目时自动检查并补全，仅在实际修补了依赖时弹出轻量通知（对正常现代 AGP 项目零打扰）。
- **手动触发**：可随时通过菜单栏 `Tools` -> `Fix Legacy AAR Classes` 手动执行一次检查与补全。

## 本地构建与发版

### 本地构建

```bash
./gradlew buildPlugin
```

如果本机已安装 Android Studio（如 Iguana），可以通过 `-PlocalIdePath` 直接复用本地 IDE 作为编译目标，免去下载平台包：

```bash
./gradlew buildPlugin -PlocalIdePath="/Applications/Android Studio Iguana.app/Contents"
```

构建产物位于 `build/distributions/intellij-agp-compat-<version>.zip`。

### 发布新版本

推送 `v` 前缀的标签即可触发 GitHub Actions 自动构建、发布 Release 并更新 `updatePlugins.xml`：

```bash
git tag v1.0.0
git push origin v1.0.0
```

## 打赏支持

最后，如果觉得本项目对您有用，请随意打赏，鼓励我继续创作，谢谢啦。

![wechat](https://cdn.jsdelivr.net/gh/GitLqr/LQRWeChat@master/screenshots/wechat_pay.png)
![alipay](https://cdn.jsdelivr.net/gh/GitLqr/LQRWeChat@master/screenshots/alipay.png)

![](https://cdn.jsdelivr.net/gh/FullStackAction/PicBed@resource/image/FSA_QR_bottom.png)
