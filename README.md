# PageForge · 页匠

一个 Android 上的本地 PDF 阅读与编辑工具：打开、整理页面、批注、导出、填表和签名，全部在设备上完成。

[![Build](https://github.com/Hrism37/PageForge/actions/workflows/build.yml/badge.svg)](https://github.com/Hrism37/PageForge/actions/workflows/build.yml)

## 功能

**阅读**
- 单页 / 双页 / 连续滚动三种排版，手势缩放、双击放大、平移
- 缩略图侧栏、文档大纲、全文搜索并定位到命中位置
- 夜间模式、自动裁边、屏幕旋转锁定、屏幕常亮
- 记住每份文档的阅读位置与上次使用的排版
- 从文件管理器、其他应用的「打开方式」与分享菜单直接接收 PDF

**平板**
- 宽度足够时缩略图 / 大纲 / 批注面板常驻左栏，阅读区与面板并排
- 页面网格自动增加列数，双页排版默认左右对开
- 未保存就退出会提示保存或放弃

**页面整理**
- 旋转、删除、复制、插入空白页、移动页面顺序
- 从另一个 PDF 导入页面，或把选中的页面提取成新文档

**批注**
- 高亮、下划线、删除线、手写笔迹、便签，可选颜色与笔迹粗细
- 橡皮擦、撤销 / 重做，批注列表可跳转到对应页面

**导出**
- 导出为图片（按页面或整篇）、提取文字、压缩体积
- 加水印、加页码、另存副本、系统分享、打印

**表单与签名**
- 列出可填写字段并就地填写，支持压平表单
- 手写签名，签名可放置到页面任意位置

**加密**
- 设置与移除打开密码，配置所有者密码与打印 / 复制 / 修改权限

## 构建

本项目只在 GitHub Actions 里构建，不在本地执行 Gradle。工作流 `.github/workflows/build.yml` 在推送到 `main` / `master`、打 `v*` 标签、以及 Pull Request 时触发：

- 工具链固定为 JDK 17（Temurin）和 Gradle 8.9 wrapper，构建前用 `gradle/actions/wrapper-validation` 校验 wrapper
- debug 与 release 两个 APK 都会构建，产物以 `pageforge-debug` / `pageforge-release` 名称上传，保留 30 天
- 打 `v*` 标签时，构建完成后再创建一个 GitHub Release 并附上两个 APK

## 签名

release 签名完全由 CI 环境变量驱动。仓库 secrets 需要配置四个名字：`PF_KEYSTORE_B64`、`PF_KEYSTORE_PASSWORD`、`PF_KEY_ALIAS`、`PF_KEY_PASSWORD`。工作流把 base64 的 keystore 解码到 runner 的临时目录并导出 `PF_KEYSTORE_PATH` 等变量；`app/build.gradle.kts` 只有在四个变量都不为空时才创建签名配置，否则 release 构建产物不签名。

Fork 或未配置这些 secrets 的仓库仍然能构建成功，只是得到的是未签名的 release APK，可以安装但无法覆盖其它签名的安装，也不能直接上架。

## 技术栈

- Kotlin 2.0.21、AGP 8.7.3、Gradle 8.9
- Jetpack Compose（compose-bom 2024.12.01），Material 3
- PDFBox-Android 2.0.27.0 负责解析、渲染与写入
- compileSdk / targetSdk 35，minSdk 24，Java 17

## 许可

Apache License 2.0，见 [LICENSE](LICENSE)。

---

## English

PageForge is a local PDF reader and editor for Android: open a document, reorder pages, annotate, export, fill forms and sign — all on device.

Features: single/two-page/continuous reading with pinch zoom, double-tap zoom, search, outline and thumbnails; night mode, auto crop, rotation lock and per-document reading position; page rotate/delete/duplicate/insert/move, page import and extraction; highlight, underline, strikeout, ink and note annotations with undo and redo; image and text export, compression, watermark, page numbers, share and print; form field filling and flattening; signature drawing and placement; document open-password and permission settings.

On tablets the thumbnail, outline and annotation panels stay pinned beside the reading area, the page grid widens, and two-page layout opens side by side.

Builds run only in GitHub Actions — never locally. Pushing to a branch, opening a pull request or tagging `v*` triggers the workflow, which builds debug and release APKs, uploads them as artifacts, and publishes a GitHub Release on tags.

Release signing comes from CI environment variables (`PF_KEYSTORE_PATH`, `PF_KEYSTORE_PASSWORD`, `PF_KEY_ALIAS`, `PF_KEY_PASSWORD`). Without them the release APK is built unsigned, so forks work but produce unsigned output.

Stack: Kotlin 2.0.21, Jetpack Compose, PDFBox-Android 2.0.27.0, minSdk 24, targetSdk 35.

License: Apache-2.0.
