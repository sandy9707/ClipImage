# ClipImage

> 极简、无后台、零网络权限的 Android 剪贴板图文双向桥接工具。  
> **官方下载页**：https://sandy9707.github.io/ClipImage/

---

## 为什么做这个工具（Background & Motivation）

如今很多现代输入法和跨设备同步工具（如跨屏协同、剪贴板同步等）已经支持在设备间直接传输文字和图片，但在日常使用 Android 时仍有两个高频痛点：

1. **部分应用不支持直接粘贴剪贴板图片**：比如在微信聊天框里可以直接粘贴剪贴板图片，但在 QQ 等部分应用中无法直接粘贴剪贴板里的图片，必须先把剪贴板里的图片保存成文件/相册照片再发送。
2. **手机截图与本地图片无法直接进入剪贴板**：大多数手机系统的截图默认只保存到相册，并不写入系统剪贴板；或者相册里的图片需要通过「分享」才能中转给其他设备/剪贴板工具。
3. **跨设备文字微调不便**：电脑同步过来的长段文字，在手机上往往只想框选其中几句复制，或微调几个字后再回传电脑。

**ClipImage** 专为解决这些场景而设计：把系统剪贴板抽象成**一个统一卡片**，不常驻后台、不主动抢占电脑剪贴板、不申请任何联网权限。

---

## 核心功能（Features）

| 功能 | 触发方式 | 说明 |
| --- | --- | --- |
| **统一剪贴板实时视图** | 打开 App / 前台自动监听 / 右上角「刷新」 | 图文共用同一个卡片，前台通过 `OnPrimaryClipChangedListener` 实时感知变化并自动刷新；非图文内容仅作只读展示，绝不写回剪贴板。 |
| **分享写入剪贴板** | 在任意 App 中对图片点击「分享」→ 选择 **复制到剪贴板** | 64 KB 流式直拷写入私有 `FileProvider` 并写入剪贴板，避免原 App 临时 URI 授权失效。 |
| **Input 选图写入剪贴板** | 点击 **Input · 从相册写入剪贴板** | 调用系统原生 Photo Picker（Android 13+ 零相册权限），毫秒级流式写入剪贴板。 |
| **Save 保存剪贴板到本地** | 点击 **Save · 保存剪贴板图片到本地** | 读取当前剪贴板图片并保存到本地相册 `Pictures/ClipImage/`（Android 10+ 通过 `MediaStore` 零权限写入）。 |
| **文字自由框选与编辑写回** | 默认长按框选 / 点击编辑 / 收起键盘自动写回 | 默认支持像网页一样长按自由框选片段；点击进入编辑态，收起键盘或点「完成并写回」即自动写回剪贴板。 |

---

## 隐私与权限设计（Privacy & Permissions）

- **无 `INTERNET` 权限**：应用清单中未声明网络权限，纯本地运行。
- **无后台服务**：无常驻进程、无无障碍服务、无剪贴板后台监听。
- **最小权限**：
  - Android 10+（API 29+）选图与保存相册均**无需存储权限**。
  - 仅在 Android 8–9（API 26–28）保留 `WRITE_EXTERNAL_STORAGE`（`maxSdkVersion="28"`）用于保存图片到相册。

---

## 下载与安装（Download）

- **普通用户推荐（官方下载页）**：https://sandy9707.github.io/ClipImage/
- **GitHub Releases**：前往 [Releases](../../releases) 下载最新 `ClipImage-v1.1.0.apk`（支持 Android 8.0 / API 26 及以上设备）。

---

## 本地构建（Build from Source）

```bash
# 在项目根目录配置 local.properties 指向本机 Android SDK
echo "sdk.dir=/path/to/Android/sdk" > local.properties

# 编译 Debug APK
./gradlew assembleDebug
```

---

## 开源协议（License）

本项目基于 [MIT License](LICENSE) 开源。
