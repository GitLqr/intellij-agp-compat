English | [简体中文](README.zh-CN.md)

# intellij-agp-compat

A lightweight compatibility plugin for Android Studio / IntelliJ IDEA that fixes dependency indexing issues when syncing legacy Android Gradle Plugin (AGP 3.x) projects in newer IDE versions (such as Android Studio Iguana 2023.2+).

## What Problem It Solves

When syncing legacy AGP 3.x projects in newer Android Studio versions, remote Maven `@aar` and local `.aar` libraries often only have `AndroidManifest.xml` / `res` attached in the IDE library model, missing the extracted `jars/classes.jar` (and embedded `libs/*.jar`) inside Gradle's `transforms-1` / `transforms-2` cache. As a result, references to classes from those AARs appear unresolved in the editor.

This plugin automatically scans Gradle AAR libraries after Gradle Sync and attaches missing `classes.jar` and `libs/*.jar` directly from Gradle's existing transform cache:

- **Zero Project Intrusion**: No changes to project `build.gradle` files, and zero impact on CLI / CI builds.
- **Zero Disk Duplication**: References existing `classes.jar` files in Gradle's cache directly without copying anything into `build/`.
- **Preserves Sources & Javadoc**: Patches `CLASSES` roots in place on the original library, keeping `SOURCES` and `JAVADOC` navigation intact.
- **Safe for Modern AGP**: Skips libraries that already have any `jar://` root or use modern `transforms-3`+ caches.

## Installation

### Option 1: Custom Plugin Repository (Recommended, Supports Auto-Updates)

1. Open Android Studio: `Settings` -> `Plugins` -> click the gear icon -> `Manage Plugin Repositories...`
2. Add the repository URL:
   ```text
   https://raw.githubusercontent.com/GitLqr/intellij-agp-compat/main/updatePlugins.xml
   ```
3. Switch to the `Marketplace` tab, search for **`AGP Compat`**, click `Install`, and restart the IDE.

### Option 2: Install from Disk (GitHub Releases)

1. Download the latest `intellij-agp-compat-x.y.z.zip` from [Releases](https://github.com/GitLqr/intellij-agp-compat/releases).
2. Open Android Studio: `Settings` -> `Plugins` -> click the gear icon -> `Install Plugin from Disk...`, select the downloaded `.zip` file, and restart the IDE.

## Usage

- **Automatic**: Runs automatically after Gradle Sync finishes and once when a project opens. A lightweight notification is shown only when missing JARs are actually attached (silent on healthy/modern projects).
- **Manual**: Trigger anytime from `Tools` -> `Fix Legacy AAR Classes`.

## Build & Release

### Local Build

```bash
./gradlew buildPlugin
```

If Android Studio (e.g. Iguana) is already installed locally, pass `-PlocalIdePath` to build against it without downloading the IntelliJ Platform SDK:

```bash
./gradlew buildPlugin -PlocalIdePath="/Applications/Android Studio Iguana.app/Contents"
```

The distribution archive is generated at `build/distributions/intellij-agp-compat-<version>.zip`.

### Publish a New Release

Push a `v`-prefixed tag to trigger GitHub Actions, which automatically builds the plugin, creates a GitHub Release, and updates `updatePlugins.xml`:

```bash
git tag v1.0.0
git push origin v1.0.0
```

## Support / Donate

If this plugin helps you, feel free to buy me a coffee to support continued development. Thank you!

![wechat](https://cdn.jsdelivr.net/gh/GitLqr/LQRWeChat@master/screenshots/wechat_pay.png)
![alipay](https://cdn.jsdelivr.net/gh/GitLqr/LQRWeChat@master/screenshots/alipay.png)

![](https://cdn.jsdelivr.net/gh/FullStackAction/PicBed@resource/image/FSA_QR_bottom.png)
