# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概述

AutoSprite 是一款 Android 自动点击应用，通过无障碍服务 API 在用户指定的屏幕位置执行自动点击。应用使用悬浮窗在其他应用前台运行时提供即时控制。

**重要：** 此仓库最初使用 Flutter 脚手架创建，但 Dart 层已被移除。没有 `lib/` 目录、没有 `pubspec.yaml`，也没有 Dart 代码。所有逻辑位于 [`android/`](android/) 目录下的原生 Kotlin/Android 代码中。`.metadata` 文件是 Flutter 脚手架残留，不应手动编辑。

## 构建 / 运行 / 测试

所有命令在 `android/` 目录下执行。

```bash
# 构建 Debug APK
cd android && .\gradlew.bat assembleDebug

# 构建 Release APK（默认使用 debug 签名）
cd android && .\gradlew.bat assembleRelease

# 安装到已连接的设备/模拟器（构建完成后）
adb install android\app\build\outputs\apk\debug\app-debug.apk

# 运行 Lint 检查
cd android && .\gradlew.bat lint

# 运行单元测试（当前无测试用例）
cd android && .\gradlew.bat test
```

## 架构

```
MainActivity            ← 主界面：管理点击点位（RecyclerView + FAB）
  ├── PointAdapter      ← RecyclerView 适配器，渲染点击点位列表项
  └── 启动→ PickPositionActivity → 结果返回→ MainActivity

PickPositionActivity    ← 全屏透明覆盖层；用户触摸/拖动选择屏幕坐标，确认或取消

AutoClickAccessibilityService  ← 无障碍服务单例。
    通过 dispatchGesture() 在配置的位置注入点击手势。
    每个点位有自己基于 Handler 的重复 Runnable 调度。
    通过 companion object 的 instance 获取单例引用。

FloatingWindowService   ← 前台服务。绘制系统级悬浮窗，包含每个点位的独立开关
    按钮和全局开始/停止按钮。通过静态单例引用与 AccessibilityService 通信。

ClickPoint              ← 数据类：id、x、y、intervalMs、enabled、label
ClickPointStorage       ← SharedPreferences 持久化 + Gson JSON 序列化
```

### 数据流

1. 用户点击 FAB → `PickPositionActivity` 以透明全屏覆盖形式打开
2. 用户触摸屏幕 → 捕获坐标 → 确认 → 通过 `ActivityResult` 返回 `MainActivity`
3. `MainActivity` 将 `ClickPoint` 列表以 JSON 格式保存到 `SharedPreferences`，并同步到 `AutoClickAccessibilityService`
4. `FloatingWindowService` 从 Intent 读取点位数据（JSON 字符串 extra）并渲染开关按钮
5. `AutoClickAccessibilityService` 在 `Handler` 上按各点位的间隔时间调度重复的 `dispatchGesture()` 调用

### 关键权限

| 权限 | 用途 |
|---|---|
| `BIND_ACCESSIBILITY_SERVICE` | 通过 `dispatchGesture()` 注入点击手势 |
| `SYSTEM_ALERT_WINDOW` | 在其他应用上层绘制悬浮控制窗口 |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | 保持悬浮窗服务存活 |
| `POST_NOTIFICATIONS` | 服务运行时显示持久通知 |

两项权限须由用户通过系统设置手动授权；主界面会在权限缺失时显示提示卡片。

## 技术栈

- **语言：** Kotlin
- **构建：** Gradle Kotlin DSL，AGP 9.0.1
- **目标：** compileSdk 36，minSdk 24，targetSdk 36
- **依赖库：** AndroidX（Core KTX、AppCompat、RecyclerView、ConstraintLayout）、Material Components、Gson 2.12.1、ViewBinding
- **Java 版本：** 17

## 项目文件结构（重要文件）

- [AndroidManifest.xml](android/app/src/main/AndroidManifest.xml) — Activity、Service、权限声明
- [build.gradle.kts](android/app/build.gradle.kts) — 应用模块配置（versionCode 2，versionName "1.1.0"）
- [accessibility_service_config.xml](android/app/src/main/res/xml/accessibility_service_config.xml) — 无障碍服务配置
- [activity_main.xml](android/app/src/main/res/layout/activity_main.xml) — 主界面布局
- [item_click_point.xml](android/app/src/main/res/layout/item_click_point.xml) — RecyclerView 列表项布局
