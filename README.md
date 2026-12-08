# R2 Player

浏览 AList（挂 R2 等存储）里的视频，用 ExoPlayer 播放的 Android App。

## 代码结构

| 文件 | 内容 |
| --- | --- |
| `MainActivity.kt` | 主界面布局、屏幕方向、返回键、全屏时的系统栏 |
| `PlayerViewModel.kt` | 播放器和全部主界面状态（转屏不丢）：目录加载、播放列表快照、错误重试、自动连播 |
| `VideoPanel.kt` | 播放器面板：控制条、进度条、锁屏、缓冲/出错/未播放浮层 |
| `PlayerGestures.kt` | 播放器手势（单击、双击、快进快退、亮度、音量）和反馈浮层 |
| `LibraryPane.kt` | 目录列表：路径条、排序、搜索、下拉刷新、空状态、缩略图 |
| `AListRepository.kt` | AList API：列目录、取播放地址、登录与 token 缓存 |
| `ThumbnailStore.kt` | 缩略图：内存 LRU、磁盘缓存、AList 缩略图、远程截帧 |
| `SettingsActivity.kt` / `AppSettings.kt` | 设置页和本地配置 |
| `UpdateActivity.kt` / `UpdateManager.kt` | 应用内更新（GitHub Release） |

## 构建与发布

本机不编译，构建和发布都在 GitHub Actions 上跑（仓库 `xiu14/r2-android-player`，workflow `.github/workflows/r2player-build.yml`）。入口脚本会把工作区（包括未提交的改动）快照推到 `ci/r2player` 分支触发构建：

```bash
# 跑单测并打正式签名的 release 包，APK 下载到 artifacts/apk/app-release.apk
bash scripts/r2player-gha-build.sh

# 只跑指定 Gradle 任务，报告下载到 artifacts/ci-reports/<run id>/
bash scripts/r2player-gha-build.sh gradle :app:testReleaseUnitTest

# 发布新版本：先改 gradle.properties 的 r2VersionCode / r2VersionName 并提交，工作区要干净
bash scripts/r2player-gha-build.sh publish --changelog-file notes.md
```

- 签名：本机用 `keystore.properties` + `r2player-release.jks`（都不入库）；CI 用仓库 Secrets `R2_KEYSTORE_BASE64`、`R2_KEYSTORE_PASSWORD`、`R2_KEY_ALIAS`、`R2_KEY_PASSWORD`。
- 发布会建 Release `v<versionName>`，挂上 `r2player-v<versionName>.apk` 和 `version.json` 并设为 latest；App 从 `https://github.com/xiu14/r2-android-player/releases/latest/download/version.json` 检查更新。
- 仓库是公开的：快照里有什么，GitHub 上就有什么，推之前确认没有密钥文件（密钥类文件都在 `.gitignore` 里）。
