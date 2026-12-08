# LOS 小窗跨应用修复 alpha02（独立 LSPosed APK）

Android 16 / API 36，包名 `io.github.losfreeformfix`，versionCode 2。仅系统框架作用域。
不包含 Magisk 模块，不修改原 LOSFreeform 或 VirtualStage，不需要 Termux、ADB、联网权限或后台服务来获取日志。

## GitHub 编译（已有 ttiq/LOSFreeform-Fix 仓库）

1. 将 `LOSFreeform-Fix-v1.0.0-alpha02-SOURCE.zip` 原样上传到仓库根目录，不必解压或覆盖旧源码。
2. 将配套 `android-alpha02.yml` 的全部内容复制到仓库 `.github/workflows/android.yml` 并提交。
3. 在 Actions 选择 `Build LOSFreeform Fix alpha02 APK`（与旧工作流区分），运行工作流，成功后下载同名 Artifact，解压得到 APK 和 SHA256SUMS.txt。
4. 如仍有旧 build.yml 自动编译，忽略或停用旧工作流，不要下载 alpha01 产物。

也可以解压本工程，用 JDK 17、Gradle 8.13、Android SDK API 36 运行 `bash build.sh`，其自带 workflow 可用于独立源码仓库。

## 安装

APK 是 Gradle debug 签名。由于 CI 机器签名可能不同，若出现签名不一致，先在 LSPosed 禁用旧模块，卸载旧 APK，再装新版并重新启用系统框架作用域。原 LOSFreeform/VirtualStage 保持不变。重启后确认日志出现 `INIT 1.0.0-alpha02 core hooks installed`。

## 复现和导出

1. 小窗打开浏览器，触发飞猫盘链接；再测试其他应用的跨包启动；同包跳转作为对照。
2. LSPosed → 日志 → 模块日志，搜索 `LOSFreeformFix`；最好使用右上角导出/分享按钮发送完整日志。不要只截取启动成功一行。
3. 每次请求使用 `#编号` 关联：`BEGIN` 包名、来源判断、UID、Intent scheme（仅协议名）、flags、ActivityOptions、来源 Task；`DISPLAYS` 显示器 ID、类型、所有者、名称、当前顶层应用及 Task；`SKIP` 具体跳过原因；`ROUTE` 修改请求；`REUSE` 候选任务；`PARAMS` 系统计算落点；`DELIVER` 现有 Activity 收到新 Intent；`END` 最终观察到的 Task/显示器/模式/返回值；`REQUEST_NO_INNER` 请求未到达核心 Hook；`ERROR` 阶段及反射符号名（不输出完整异常消息）。
4. 诊断默认开启；每分钟最多 600 条普通诊断、30 条异常，下一分钟恢复。日志含包名、UID、显示器名称，请按需检查后分享。不会记录完整 URI、路径、查询参数、extras、取件码或剪贴板。

## 行为和局限

已确认 LOS 所有者 `com.xiaochuang.freeform`、虚拟显示器 type 5 的普通跨应用启动：请求 Display 0、Fullscreen 1、NEW_TASK。保留 URI、授权 flags 和原有 Intent；不强制添加 CLEAR_TASK/MULTIPLE_TASK。防止复用来源或根包名不符的 Task。来源 Activity 缺失时，先用 callerDisplayId；若没有，则尝试精确包名+UID 匹配唯一显示器焦点任务的顶层 Activity，且请求显示器无冲突。此推断仍不是确定的调用来源，只对已确认 LOS 显示器使用；多重匹配不处理。未识别虚拟显示器（含 VirtualStage）、显式 Task/RootTask/Fragment、来源 root anchor、同包、结果返回和必要系统交互均保留并写日志。

不直接迁移 Task，不绕过权限/BAL；最终是否全屏由系统决定，已有其他小窗任务是否能迁移仍需实机验证。核心签名不匹配则不安装 Hook，异常尽量回退。此源码经过主机策略测试，未在此环境 Android SDK 编译、签名或实机运行。首次测试请确保有恢复途径；异常时禁用本模块并重启。
