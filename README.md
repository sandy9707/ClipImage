# ClipImage

> 极简、无后台、零网络权限的 Android 剪贴板图片双向桥接工具。  
> A minimal, offline, zero-background Android utility for bidirectional image-clipboard workflows.

---

## 为什么做这个工具（Background & Motivation）

如今很多现代输入法和跨设备同步工具（如跨屏协同、剪贴板同步、云剪贴板等）已经支持在设备间直接传输文字和图片，但在日常使用 Android 时仍有两个高频痛点：

1. **部分应用不支持直接粘贴剪贴板图片**：比如在微信聊天框里可以直接粘贴剪贴板图片，但在 QQ 等部分应用中无法直接粘贴剪贴板里的图片，必须先把剪贴板里的图片保存成文件/相册照片再发送。
2. **手机截图与本地图片无法直接进入剪贴板**：大多数手机系统的截图默认只保存到相册，并不写入系统剪贴板；或者相册里的图片需要通过「分享」才能中转给其他设备/剪贴板工具。

**ClipImage** 专为解决这两个场景而设计，把「图片 ↔ 剪贴板」的双向流转压缩成最直接的两个动作，不常驻后台、不监听剪贴板历史、不申请任何联网权限。

---

## 核心功能（Features）

| 功能 | 触发方式 | 说明 |
| --- | --- | --- |
| **分享写入剪贴板** | 在任意 App 中对图片点击「分享」→ 选择 **复制到剪贴板** | 自动读取流并转存到应用私有目录，通过 `FileProvider` 安全写入系统剪贴板，避免原 App 临时 URI 授权失效导致无法粘贴。 |
| **Input 选图写入剪贴板** | 打开 ClipImage → 点击 **Input · 从相册写入剪贴板** | 调用系统原生 Photo Picker（Android 13+ 零相册读取权限）选取图片并写入剪贴板。 |
| **Save 保存剪贴板到本地** | 打开 ClipImage → 点击 **Save · 保存剪贴板图片到本地** | 读取当前系统剪贴板中的图片，保存到本地相册 `Pictures/ClipImage/`（Android 10+ 通过 `MediaStore` 零权限写入）。 |
| **剪贴板图片实时预览** | 打开或切回 ClipImage 主界面 | 自动检测并预览当前剪贴板中的图片缩略图、分辨率、格式与体积。 |

---

## 隐私与权限设计（Privacy & Permissions）

- **无 `INTERNET` 权限**：应用清单中未声明网络权限，纯本地运行。
- **无后台服务**：无常驻进程、无无障碍服务、无剪贴板后台监听。
- **最小权限**：
  - Android 10+（API 29+）选图与保存相册均**无需存储权限**。
  - 仅在 Android 8–9（API 26–28）保留 `WRITE_EXTERNAL_STORAGE`（`maxSdkVersion="28"`）用于保存图片到相册。

---

## 下载与安装（Download）

前往 GitHub [Releases](../../releases) 页面下载最新打包好的 `ClipImage-v1.0.0.apk` 直接安装即可（支持 Android 8.0 / API 26 及以上设备）。

---

## 本地构建（Build from Source）

### 环境要求
- JDK 17
- Android SDK（`compileSdk 36`, `targetSdk 36`, `minSdk 26`）
- Gradle 9.4+ / Android Gradle Plugin 9.2+

### 编译命令
```bash
# 在项目根目录配置 local.properties 指向本机 Android SDK
echo "sdk.dir=/path/to/Android/sdk" > local.properties

# 编译 Debug APK
./gradlew assembleDebug
```
产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

---

## 开源协议（License）

本项目基于 [MIT License](LICENSE) 开源。
