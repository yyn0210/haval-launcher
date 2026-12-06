# CI 与发布流水线

本仓库是 Android（Gradle）工程，构建环境事实见 `README.md`「构建环境」一节。两条流水线都显式固定了 JDK 与 Android SDK 版本，避免 runner 镜像漂移导致构建结果变化。

| 项 | 固定值 | 依据 |
|---|---|---|
| JDK | Temurin **17** | AGP 7.4.2 最低要求 JDK 11，README 记录 JDK 17 已验证 |
| Gradle | **7.6.1**（wrapper） | `gradle/wrapper/gradle-wrapper.properties` |
| AGP | **7.4.2** | `build.gradle` |
| compileSdk / minSdk / targetSdk | **28 / 28 / 28**（hvacguard minSdk 22） | `app/build.gradle`、`hvacguard/build.gradle` |
| Android Platform | `platforms;android-28` | `compileSdk 28` |
| build-tools（AGP 用） | `build-tools;30.0.3` | AGP 7.4.2 默认值（`android.buildToolsVersion`） |
| build-tools（apksigner 用） | `build-tools;35.0.0` | `gradle.properties` 的 `launcher.buildTools` 约定 |

Runner 统一使用 `ubuntu-latest`。为此 `app/build.gradle` / `hvacguard/build.gradle` 的签名任务改为按宿主系统选择 `apksigner`（Windows 用 `apksigner.bat` + `cmd /c`，Linux/macOS 用 shell 脚本），并在 `launcher.buildTools` 指向的目录无效时回退到 SDK 默认 build-tools。

## 1. CI（`.github/workflows/ci.yml`）

- **触发**：所有分支 `push`；所有 `pull_request`；`workflow_dispatch` 手动重跑。
- **并发**：同一 ref 的新提交会取消上一次运行（`concurrency.cancel-in-progress`）。
- **步骤**：
  1. 安装 JDK 17、Android SDK（`platform-tools` + `platforms;android-28` + 两个 build-tools）。
  2. `gradle/actions/setup-gradle` 提供 Gradle 依赖缓存与构建缓存。
  3. 编译两个模块并跑单测：`:app:assembleDebug :hvacguard:assembleDebug :app:testDebugUnitTest`。
  4. lint：`:app:lint :hvacguard:lint`（仓库当前配置 `abortOnError false`、`checkReleaseBuilds false`，因此 lint 只产出报告不阻断；报告作为 artifact 上传）。
  5. 上传单测报告、lint 报告、debug APK。
- **不需要任何 Secrets**，fork 的 PR 也能跑。

## 2. Release（`.github/workflows/release.yml`）

- **触发**：
  - `push` tag：`v*`（如 `v1.2.3`）。
  - `workflow_dispatch`：`tag` 可留空；`dry_run` 默认 `true`，只构建并留存 workflow artifact，**不创建** GitHub Release。
- **版本号**：
  - tag 匹配 `v?<major>.<minor>.<patch>` 时，通过 `-Plauncher.versionName` / `-Plauncher.versionCode` 注入 `versionName=<major>.<minor>.<patch>`、`versionCode=<major>*10000+<minor>*100+<patch>`（与仓库现有 `versionName 1.0.1` / `versionCode 10001` 的编号方式一致）。
  - 其它 tag / 空 tag：沿用 `app/build.gradle` 的默认值。
- **步骤**：构建 →（有密钥时）平台签名并校验 → 汇总产物到 `dist/` → 生成 Release 说明（变更列表 + 构建信息 + SHA256 + 签名信息）→ 上传 artifact → 创建/更新 GitHub Release。
- **产物**：
  - `H6Launcher-<tag>-platform.apk`、`hvacguard-<tag>-platform.apk`（已配置签名密钥）
  - 或 `H6Launcher-<tag>-unsigned.apk`、`hvacguard-<tag>-unsigned.apk`（未配置签名密钥，Release 说明会显式标注）
  - `SHA256SUMS.txt`、`release-notes.md`
- **权限**：job 内 `permissions: contents: write`，用内置 `GITHUB_TOKEN` 调 `gh release create/upload`，无需额外 token。

### 签名密钥（仓库 Secrets）

仓库现有签名方式不是 keystore，而是 AOSP platform 证书：`apksigner sign --key platform.pk8 --cert platform.x509.pem`。流程按此实现，两项 Secrets 必须同时配置：

| Secret | 内容 | 生成方式（在持有密钥的机器上执行，勿入库） |
|---|---|---|
| `PLATFORM_PK8_BASE64` | `platform.pk8` 的 Base64 | PowerShell：`[Convert]::ToBase64String([IO.File]::ReadAllBytes('.\platform.pk8'))`<br>bash：`base64 -w0 platform.pk8` |
| `PLATFORM_CERT_BASE64` | `platform.x509.pem` 的 Base64 | PowerShell：`[Convert]::ToBase64String([IO.File]::ReadAllBytes('.\platform.x509.pem'))`<br>bash：`base64 -w0 platform.x509.pem` |

- 两项都未配置：Release 仍可完成，但只产出 unsigned APK，说明中标注「不可直接安装」。
- 只配置其中一项：流水线在 `Validate signing secrets` 步骤直接失败，避免误发半签名产物。
- 密钥只在 runner 的 `$RUNNER_TEMP` 下临时落盘（`umask 077`），job 结束随 runner 销毁，不进入仓库和 artifact。

> 注意：platform 证书就是车机系统签名密钥，泄露等于可签发系统级应用。建议仓库管理员在 GitHub 上限制 Secrets 可见范围，并只在受保护 tag 上使用。

## 3. 本地复现

CI 用到的命令可直接在本机执行（Windows PowerShell，`ANDROID_HOME` 指向 SDK）：

```powershell
.\gradlew.bat --no-daemon :app:assembleDebug :hvacguard:assembleDebug :app:testDebugUnitTest
.\gradlew.bat --no-daemon :app:lint :hvacguard:lint
```

模拟 Release 构建（不签名）：

```powershell
.\gradlew.bat --no-daemon -Plauncher.versionName=1.2.3 -Plauncher.versionCode=10203 :app:assembleRelease :hvacguard:assembleRelease
```

签名为可选步骤，需要真实的 `platform.pk8` / `platform.x509.pem`：

```powershell
.\gradlew.bat --no-daemon `
  -Plauncher.platformKey=D:/keys/platform.pk8 `
  -Plauncher.platformCert=D:/keys/platform.x509.pem `
  -Plauncher.buildTools=D:/Android/Sdk/build-tools/35.0.0 `
  :app:signReleaseApk :app:verifyReleaseSignature :hvacguard:signReleaseApk :hvacguard:verifyReleaseSignature
```

## 4. 常见问题

| 现象 | 原因 / 处理 |
|---|---|
| `apksigner not found` | `launcher.buildTools` 指向不存在的目录。CI 显式传 `-Plauncher.buildTools=$ANDROID_HOME/build-tools/35.0.0`；本地留空则回退到 `android.buildToolsVersion`。 |
| 车机安装失败（签名不一致） | 产物不是 platform 签名，或换了证书。确认 Secrets 配置的是与车机相同的 platform 证书。 |
| Release 没有创建 | 手动触发的 `dry_run` 默认为 `true`；或 `tag` 为空；或 tag 在远端不存在（`gh release create --verify-tag` 会失败）。 |
| Gradle 下载慢/失败 | `settings.gradle` 优先走阿里云镜像，其次 `google()` / `mavenCentral()`；如镜像不可达可临时调整仓库顺序。 |
