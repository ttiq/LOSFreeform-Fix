# LOS 小窗跨应用修复 / LOSFreeform Fix

**版本 1.0.0-alpha01 · 实验性源码工程 · 不可直接刷入此源码 ZIP**

环境：LineageOS 23.x / Android 16 (API 36)，Magisk + 已可正常运行的 LSPosed（用户环境为 2.2.2），LOSFreeform 官方项目对应包名 `com.xiaochuang.freeform`。仅针对已识别的 LOS 虚拟显示器；不修改 LOSFreeform 本体、Worker、系统分区或 LSPosed 框架。

## 实现

- 传统 Xposed 加载入口 `assets/xposed_init`；作用域 `android`（System Framework）。无网络权限、后台服务或额外 Root 权限请求。
- 按 LOS 23.0、23.2 源码核对 `ActivityStarter.startActivityInner(...)` 11 参数签名，在常规启动分配之前调整 Intent flags 和 ActivityOptions。`DisplayInfo.ownerPackageName == com.xiaochuang.freeform` 且 `type == 5` 才认定来源为 LOS 小窗。来源 Activity 缺失时只接受明确的 callerDisplayId，不猜测前台应用。
- 普通跨包跳转：请求 Display 0、Fullscreen (1)、NEW_TASK，清除 LAUNCH_ADJACENT 和窗口 bounds；原始 URI、extra、授权 flags 保留。不额外设置 MULTIPLE_TASK/CLEAR_TASK，不启动第二次 Intent。
- `resolveReusableTask(boolean)` 只阻止被选中的来源 Task 或根 Activity 属于其他应用的 Task；让系统正常查找、复用和迁移正确目标 Task，不直接强行 reparent。目标已在其他小窗时，实际迁移仍依赖系统启动模式及 LOS 的窗口生命周期处理，尚未验证。
- 保留同包跳转、显式 Task/TaskFragment/RootTask、LOS 主动小窗操作、系统权限控制器/应用选择器/文档选择器、请求返回结果、PiP/语音等特殊启动。
- 仅限 API 36，关键签名检查失败则不挂 Hook；异常尽量保留原始行为，日志限量且不输出完整 Intent、URI、取件码或 extras。不绕过 Android 的 BAL、组件权限或 URI 授权检查。

## 先构建，再安装（任选一种方式）

### A. GitHub Actions（无需本地 Android Studio）

1. 解压源码 ZIP，创建自己的 GitHub 仓库（可设私有）。把解压后的项目根目录所有文件和隐藏目录 `.github` 一并提交到 `main` 分支。
2. 在仓库 Actions 页面启用 Actions；运行 **Build LOSFreeform Fix**（首次 push 也会触发）。
3. 仅当工作流全部成功后，在该次构建的 Artifacts 中下载 `LOSFreeform-Fix-v1.0.0-alpha01` 并解压。应包含 APK、Magisk ZIP、SHA256SUMS.txt。CI 尚未在当前环境执行。

### B. 本地编译

安装 JDK 17、Gradle 8.13、Android SDK platform 36 / build-tools 36.0.0，并设置 `ANDROID_HOME` 或 `local.properties`；首次构建需要访问 Google Maven/Gradle 仓库。

```bash
bash build.sh
```

Windows 可直接执行 `gradle :app:assembleDebug`，再 `python package.py`。若使用 Android Studio，也可打开项目根目录，构建 debug APK，再运行打包脚本。

输出：

- `dist/LOSFreeform-Fix-v1.0.0-alpha01.apk`
- `dist/LOSFreeform-Fix-v1.0.0-alpha01-Magisk.zip`
- `dist/SHA256SUMS.txt`

APK 是 Android Gradle Plugin 的 debug 签名产物。不同 CI 构建机器的 debug 签名可能不同；升级时可能需要先禁用旧模块并卸载重启，再安装新版本，或在自己的电脑保留同一个 debug keystore。此源码未附签名私钥。

### 安装（APK 推荐）

1. 安装真正编译生成的 APK。或者使用 Magisk → 模块 → 从本地安装，选择构建生成的 `-Magisk.zip`（仅在已开机 Android 16 下）。ZIP 只是用 `pm install` 安装独立 APK 的包装，不替换 LSPosed，不包含启动时 Root 脚本。两种方式选一种即可。
2. 打开 LSPosed → 模块 → LOS 小窗跨应用修复 → 启用 → 仅勾选系统框架（android）。原有 LOSFreeform 模块保持原状。
3. 完整重启。打开 LSPosed 日志搜索 `[LOSFreeformFix]`；应看到 `hooks installed`，但这仅证明注册 Hook，不证明路由成功。
4. 模块 APK 的界面是说明页，不显示实时状态或可调开关。启停由 LSPosed 管理。

## 实机验证（尚未执行）

建议先在备用设备测试；提前备份并确保 ADB、Root 或恢复途径可用。系统框架 Hook 存在系统服务崩溃/重启风险。

先关闭已有目标 APP 的小窗；创建浏览器 LOS 小窗。操作前后分别采集：

```bash
adb shell dumpsys activity activities > before.txt
adb shell dumpsys display > displays.txt
# 在小窗点击普通 APP 深链，再采集：
adb shell dumpsys activity activities > after.txt
adb logcat -d -s LSPosed-Bridge
```

也可在 LSPosed 管理器直接导出日志。`displays.txt` 可能含应用或设备信息，`dumpsys activity` 可能包含私人链接或参数；分享前请脱敏。

预期 `[LOSFreeformFix] route ... display N -> 0; fullscreen NEW_TASK`。在 activity dumps 中核对目标 Activity/Task 是否属于 Display 0、fullscreen 且 Task ID 不同于浏览器；浏览器仍在原虚拟显示器。分别测试：

| 场景 | 预期 |
|---|---|
| 浏览器小窗 → 飞猫盘（未运行） | 新独立主屏 Task、原小窗保留 |
| 浏览器小窗 → 飞猫盘（已有全屏任务） | 优先复用合适 Task、传递原深链 |
| Worker 30 秒重开 | 不额外制造 MULTIPLE_TASK 实例；原 app 的 launchMode 仍可能影响行为 |
| 小窗 → 普通其他 APK | 同样规则 |
| 浏览器自身设置 | 留在小窗 |
| 选择文件、权限、登录返回结果 | 保留必要系统流程 |
| LOS 主动创建小窗、恢复、缩放、挂起 | 不拦截 |
| 主屏正常跳转、投屏/其他虚拟屏 | 不改变 |
| 目标已在另一个 LOS 小窗 | 检查系统是否迁移到主屏、LOS 悬浮容器是否正常回收 |

## 回退

优先在 LSPosed 中禁用本模块、重启，再卸载 APK。如果 UI 无法使用而 ADB 和 Root 仍可用，可尝试 `adb shell su -c 'pm disable-user --user 0 io.github.losfreeformfix'` 后重启；也可以在恢复环境禁用 LSPosed 对应的 Magisk 模块（将真实 LSPosed 模块目录中的 `disable` 标记文件创建后重启，会暂停全部 Xposed 模块）。先核对目录名，不删除系统文件或 LSPosed 数据库。删除 Magisk 安装包装不会自动卸载独立 APK。

## 验证与已知限制

当前交付仅源码：环境缺 Android SDK、Gradle，网络 DNS 无法访问依赖；未进行真实 Android 编译、签名、安装或 Android 16 实机验证。已在 JDK 环境执行 22 项纯 Java 策略断言，并检查 XML、Shell 和 Python 语法。策略测试并非 Xposed 运行测试。

- 不保证所有 APK 及所有启动方式：返回结果的 Activity、特殊 Task 启动、未知来源或非指定 LOS 包名的虚拟屏会跳过。若浏览器通过后台上下文且未提供 callerDisplayId，路由不会触发。
- 系统保留后台启动限制、原始 app manifest launchMode/documentLaunchMode、其他模块 Hook、显示策略等。不能保证目标复用及其他小窗的自动关闭；若原 Task 已混入第三方 Activity，应先手动恢复干净的浏览器小窗。
- 本模块不修改 Worker 的 visibilityState、WebSocket 或定时器策略；即使浏览器小窗仍可见，浏览器也可能限制后台 JS。需要单独验证。
- 无设置开关（第一版以 LSPosed 启停），无目标 APK 白名单；仅对 LOS 虚拟屏所有者严格识别。

## 参考源码

- LOSFreeform: https://github.com/baipinaaa/los-freeform （项目 README、app/build.gradle.kts）
- LOS 23.0 ActivityStarter: https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/services/core/java/com/android/server/wm/ActivityStarter.java
- LOS 23.2 ActivityStarter: https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.2/services/core/java/com/android/server/wm/ActivityStarter.java
- LOS 23.0 TaskLaunchParamsModifier: https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/services/core/java/com/android/server/wm/TaskLaunchParamsModifier.java
- Xposed API: https://api.xposed.info/reference/packages.html
- Magisk module format: https://topjohnwu.github.io/Magisk/guides.html

本工程独立编写，没有直接复制 LOSFreeform 源码；`xposed-api-stub` 只是编译期接口声明，实际执行依赖设备上的 LSPosed API。不得将 stub 当作运行框架。
