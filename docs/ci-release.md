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

Runner 统一使用 `ubuntu-latest`。为此 `app/build.gradle` / `hvacguard/build.gradle` 的签名任务按宿主系统选择 `apksigner`（Windows 用 `apksigner.bat` + `cmd /c`，Linux/macOS 用 shell 脚本）；`launcher.buildTools` 指向的目录里没有 apksigner 时回退到 SDK 默认 build-tools，并打印一条 `logger.lifecycle` 说明回退（不会静默使用与 `gradle.properties` 不同的版本）。回退判断比较的是 `found.parentFile.canonicalPath` 与 `configuredDir.canonicalPath`，不是路径字符串前缀——`/opt/android` 与 `/opt/android-sdk` 这类前缀关系不会误判。

## 1. CI（`.github/workflows/ci.yml`）

- **触发**：所有分支 `push`；所有 `pull_request`；`workflow_dispatch` 手动重跑。
- **并发**：同一 ref 的新提交会取消上一次运行（`concurrency.cancel-in-progress`）。
- **步骤**：
  1. 安装 JDK 17、Android SDK（`platform-tools` + `platforms;android-28` + 两个 build-tools）。
  2. `gradle/actions/setup-gradle` 提供 Gradle 依赖缓存与构建缓存。
  3. 编译 debug **与 unsigned release**（两个模块）并跑单测：`:app:assembleDebug :app:assembleRelease :hvacguard:assembleDebug :hvacguard:assembleRelease :app:testDebugUnitTest`。release-only 的构建问题在 CI 就暴露，不必等打 tag。
  4. lint：`:app:lint :hvacguard:lint`（仓库当前配置 `abortOnError false`、`checkReleaseBuilds false`，因此 lint 只产出报告不阻断；报告作为 artifact 上传）。
  5. 上传单测报告、lint 报告、debug APK。
- **不需要任何 Secrets**，fork 的 PR 也能跑。

## 2. Release（`.github/workflows/release.yml`）

- **触发**：
  - `push` tag：`v*`。
  - `workflow_dispatch`：
    - `tag` 输入会**检出该 tag 指向的提交**（`ref: ${{ inputs.tag || github.ref }}`），并用它推导版本号；构建 job 在构建前断言 HEAD 等于该 tag 的 commit，发布 job 发布前再比对一次产物 commit，不一致直接失败。
    - `dry_run` 默认 `true`：只构建并留存 workflow artifact，**不创建** GitHub Release，且允许无签名冒烟。显式传 `dry_run=false` 但没给 tag（也不是 tag 触发）时直接失败，避免"构建成功但其实没发布"的误解。
- **版本号**（tag 必须形如 `v<major>.<minor>.<patch>` 或 `<major>.<minor>.<patch>`，`minor`/`patch` 必须 < 100）：
  - `versionCode = major*10000 + minor*100 + patch`，两个包相同（与现有 `1.0.1 → 10001` 口径一致）。
  - `app`：`versionName = <major>.<minor>.<patch>-systemuid`（维持现有惯例，如 `1.2.3-systemuid`）。
  - `hvacguard`：`versionName = <major>.<minor>.<patch>`，`versionCode` 与主包相同（独立包名，互不冲突；便于 Release 说明里只有一个版本口径）。
  - 空 tag（仅 `workflow_dispatch` dry-run）：沿用两个模块 `build.gradle` 的默认版本号。
  - **`v*` 但不匹配 `X.Y.Z` 的 tag 直接失败**（如 `v1.2`、`v1.2.3-rc1`），不会静默回退默认 `10001`，避免已发过高 versionCode 后新包版本号倒退、车机无法升级。
- **签名**：沿用仓库现有方式——`apksigner sign --key platform.pk8 --cert platform.x509.pem`，密钥来自仓库 Secrets，解码到 `$RUNNER_TEMP/platform-keys`（`umask 077`，job 结束随 runner 销毁），构建后执行 `signReleaseApk` + `verifyReleaseSignature`（app 与 hvacguard 各一次）。
- **签名断言**（仅配了密钥时）：解析两个 APK 的 `Signer #1 certificate SHA-256 digest`，断言 `app` 与 `hvacguard` 同一证书（hvacguard 的 provider 用 signature 级权限，不同证书会导致车机调用失败）；若配置了 `EXPECTED_APK_CERT_SHA256`，再与期望值比对，不配则跳过。
- **产物与 Release**：
  - `H6Launcher-<tag>-platform.apk`、`hvacguard-<tag>-platform.apk`（签名成功时）
  - 或 `-unsigned.apk`（仅 dry-run / 无 tag 构建）
  - 附 `SHA256SUMS.txt`、`release-notes.md`；说明含：上一 tag → 当前 tag 的提交列表（最多 100 条非 merge 提交，首个版本也不会把全仓库历史铺满）、构建信息（两个包的版本号/commit/JDK/Gradle/AGP/SDK；其中 commit 为实际检出/构建提交，与发布前一致性校验同源）、apksigner 证书摘要、SHA256、安装提示
  - **重跑幂等**：Release 已存在时，先列出已有资产，删除**本工作流实际产出的文件名**（`H6Launcher-*-platform.apk`、`H6Launcher-*-unsigned.apk`、`hvacguard-*-platform.apk`、`hvacguard-*-unsigned.apk`、`SHA256SUMS.txt`）且本次 `dist/` 里没有的条目（避免 platform/unsigned 残留），再覆盖上传并更新说明；人工挂到 Release 的其它附件不动。若目标是草稿 Release，会显式 `--draft=false` 转为正式发布。列表请求失败（`gh release view --json assets` 非 0）会直接失败，不会静默跳过清理。
- **权限与凭据**：
  - 拆成 `build` / `publish` 两个 job。workflow 顶层 `permissions: contents: read`，只有 `publish` job 单独声明 `contents: write` 并注入 `GH_TOKEN`；构建步骤执行仓库代码，跑在只读 token 下。
  - 产物经 `actions/upload-artifact` / `download-artifact`（`release-apks`）在两个 job 间传递；`publish` 重新检出 tag，并比对 build job 记录的产物 commit 与 `refs/tags/<tag>^{commit}`，不一致则拒绝发布。
  - 两个 job 的 checkout 都使用 `persist-credentials: false`，token 不写入 runner 的 `.git/config`。

### 签名密钥（仓库 Secrets）

仓库现有签名方式不是 keystore，而是 AOSP platform 证书：`apksigner sign --key platform.pk8 --cert platform.x509.pem`。流程按此实现：

| Secret | 必需 | 内容 | 生成方式（在持有密钥的机器上执行，勿入库） |
|---|---|---|---|
| `PLATFORM_PK8_BASE64` | 正式发布必需 | `platform.pk8` 的 Base64 | PowerShell：`[Convert]::ToBase64String([IO.File]::ReadAllBytes('.\platform.pk8'))`<br>bash：`base64 -w0 platform.pk8` |
| `PLATFORM_CERT_BASE64` | 正式发布必需 | `platform.x509.pem` 的 Base64 | PowerShell：`[Convert]::ToBase64String([IO.File]::ReadAllBytes('.\platform.x509.pem'))`<br>bash：`base64 -w0 platform.x509.pem` |
| `EXPECTED_APK_CERT_SHA256`（Secret 或仓库变量 `vars.EXPECTED_APK_CERT_SHA256`） | 可选 | 车机平台证书的 SHA-256 指纹 | 从 `apksigner verify --print-certs` 输出的 `Signer #1 certificate SHA-256 digest` 复制 |

- **tag 正式发布必须有密钥**：未配置（或只配一半）时，tag 触发的发布在 `Validate signing secrets` 步骤直接失败，不会发出 unsigned 的"正式 Release"。**这是首次打 tag 的前置条件**，请先配好两个 Secrets。
- `workflow_dispatch` 且 `dry_run=true` 时允许无密钥，产出 unsigned APK 仅用于冒烟与产物检查。
- 只配置其中一项：无论何种触发方式都直接失败，避免半签名产物。
- 密钥只在 runner 的 `$RUNNER_TEMP` 下临时落盘（`umask 077`），job 结束随 runner 销毁，不进入仓库和 artifact。`.gitignore` 已兜底忽略 `platform.pk8`、`platform.x509.pem`、`*.jks`、`*.keystore`、`*.p12`。

> 注意：platform 证书就是车机系统签名密钥，泄露等于可签发系统级应用。建议仓库管理员在 GitHub 上限制 Secrets 可见范围，并只在受保护 tag 上使用。

## 3. 本地复现

CI 用到的命令可直接在本机执行（Windows PowerShell，`ANDROID_HOME` 指向 SDK）：

```powershell
.\gradlew.bat --no-daemon :app:assembleDebug :app:assembleRelease :hvacguard:assembleDebug :hvacguard:assembleRelease :app:testDebugUnitTest
.\gradlew.bat --no-daemon :app:lint :hvacguard:lint
```

模拟 tag `v1.2.3` 的 Release 构建（不签名，两个包的版本号与流水线一致）：

```powershell
.\gradlew.bat --no-daemon `
  "-Plauncher.versionName=1.2.3-systemuid" "-Plauncher.versionCode=10203" `
  "-Plauncher.hvacguard.versionName=1.2.3" "-Plauncher.hvacguard.versionCode=10203" `
  :app:assembleRelease :hvacguard:assembleRelease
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
| tag 发布失败：未配置签名密钥 | 正式 tag 发布强制要求 platform 密钥。配置 `PLATFORM_PK8_BASE64` / `PLATFORM_CERT_BASE64`；仅做无签名验证请用 `workflow_dispatch` + `dry_run=true`。 |
| tag 发布失败：tag 不符合 `X.Y.Z` | 流水线不再静默回退默认版本号。改用 `v1.2.3` 形式，或先修 tag。 |
| tag 发布失败：versionCode 回退/碰撞 | `minor`/`patch` 必须 < 100；公式 `major*10000+minor*100+patch` 不做额外映射。 |
| `workflow_dispatch` 填了 tag 但构建的不是该 tag | 现在会检出该 tag，并在构建前断言 HEAD、发布前比对产物 commit 与该 tag commit；不一致会直接报错。 |
| `apksigner not found` | `launcher.buildTools` 与 SDK 默认 build-tools 下都没有 apksigner。CI 显式传 `-Plauncher.buildTools=$ANDROID_HOME/build-tools/35.0.0`；本地留空则回退到 `android.buildToolsVersion`（会打印回退日志）。 |
| 车机安装失败（签名不一致） | 产物不是 platform 签名，或换了证书。确认 Secrets 配置的是与车机相同的 platform 证书；可配置 `EXPECTED_APK_CERT_SHA256` 让流水线提前拦下。 |
| Release 没有创建 | 手动触发的 `dry_run` 默认为 `true`；或 tag 为空（`dry_run=false` 且无 tag 现在会直接失败）；或 tag 在远端不存在（`gh release create --verify-tag` 会失败）。 |
| 重跑后 Release 里混着旧产物 | 已处理：发布前只删除 `H6Launcher-*-platform.apk` / `H6Launcher-*-unsigned.apk` / `hvacguard-*-platform.apk` / `hvacguard-*-unsigned.apk` / `SHA256SUMS.txt` 中本次 `dist/` 之外的旧资产，其它附件保留；若目标是草稿会转为正式。如仍异常，请检查 `gh release view --json assets` 输出。 |
| Gradle 下载慢/失败 | `settings.gradle` 优先走阿里云镜像，其次 `google()` / `mavenCentral()`；如镜像不可达可临时调整仓库顺序。 |
