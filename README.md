# 准心 PitchHit

> 一款安卓端发声音准训练 App：对着麦克风唱 do·re·mi·fa·so·la·si，App 实时识别音高并与标准音比对，以「射箭靶心」游戏化方式给出音准偏差反馈。

---

## 目录

1. [项目简介](#项目简介)
2. [技术架构](#技术架构)
3. [目录结构](#目录结构)
4. [核心功能清单](#核心功能清单)
5. [环境要求](#环境要求)
6. [快速开始](#快速开始)
7. [已知构建命令](#已知构建命令)
8. [注意事项（已知坑）](#注意事项已知坑)
9. [相关文档](#相关文档)

---

## 项目简介

「准心 PitchHit」把「唱准一个音」变成「射中靶心」的快感。核心能力是把麦克风采集的人声 PCM 音频实时转换为基频（F0），映射为音名与八度，再与 do/re/mi/fa/so/la/si 七声标准音比对，输出音分偏差与「音准 / 合格 / 偏高 / 偏低」判定。

项目采用「**Go 引擎 + gomobile AAR + Kotlin/Compose UI**」架构：把「重计算、纯函数、可单元测试」的音高识别算法放进 Go，编译成 `.aar` 供安卓调用；把「设备相关」的音频采集、UI、权限留在 Kotlin。算法一次编写，桌面端可测试、安卓端可复用。

---

## 技术架构

```
┌───────────────────────────────────────────────────────────────┐
│              安卓应用层（Kotlin / Jetpack Compose）              │
│                                                               │
│  MainActivity ── PitchScreen（靶心仪表 / 音高指针 UI）            │
│                      │                                        │
│  PitchViewModel（判定状态机：Combo / 得分 / 生命 / 防抖）          │
│                      │                                        │
│  AudioRecorder（AudioRecord 44.1kHz 单声道 PCM16 → float32）    │
│                      │                                        │
└──────────────────────┼────────────────────────────────────────┘
                       │  JNI（gomobile 自动生成，bridge.Bridge）
┌──────────────────────┼────────────────────────────────────────┐
│               Go 引擎层（编译为 pitch.aar）                      │
│                                                               │
│  bridge（bridge.go）：句柄管理 + []byte 传 PCM + JSON 返回        │
│                      │                                        │
│  pitch 包：                                                    │
│   ├─ detector.go  主逻辑（go-yinfft + 自相关融合 + 频率硬校验）     │
│   ├─ yinfft.go    go-yinfft 专业库封装（源自 Essentia，MIT）      │
│   ├─ yin.go       自研 YIN + 自相关（降级兜底）                   │
│   ├─ note.go      频率 ↔ 音名 ↔ 音分映射                        │
│   └─ standard.go  七声标准音 + 音准判定（25/50 音分阈值）          │
└───────────────────────────────────────────────────────────────┘
```

**数据流**：麦克风 PCM16 采样 → 归一化为 float32 小端字节 → 经 JNI 传入 `bridge.ProcessPCM` → `PitchDetector.Process` 分帧识别基频 → JSON 返回 `{frequency, noteName, cents, ...}` → ViewModel 用 `JudgeTuning` 比对标准音 → 判定状态机 → Compose UI 靶心反馈。

---

## 目录结构

```
music/
├── engine/                          # Go 音高识别引擎
│   ├── go.mod / go.sum              # module trainer/engine，go 1.27
│   ├── pitch/                       # 核心算法包
│   │   ├── detector.go              # PitchDetector 主逻辑（融合 + 硬校验）
│   │   ├── yinfft.go                # go-yinfft 专业库封装
│   │   ├── yin.go                   # 自研 YIN + 自相关（降级兜底）
│   │   ├── note.go                  # 频率 ↔ 音名 ↔ 音分 映射
│   │   ├── standard.go              # 七声标准音表 + 音准判定
│   │   └── *_test.go                # 单元测试（17 个测试函数）
│   ├── bridge/
│   │   ├── bridge.go                # gomobile JNI 导出接口（句柄 + JSON + []byte）
│   │   └── bridge_test.go           # 契约测试（12 个：JSON 字段/静音语义/边界值）
│   ├── cmd/pitchdemo/
│   │   └── main.go                  # 命令行 Demo（读 WAV 逐帧识别）
│   ├── gen_vocal_wav.py             # 生成模拟人声 WAV（颤音/包络/泛音/噪声）
│   ├── pitch.aar                    # gomobile 编译产物（4 ABI + Bridge.class）
│   ├── pitch-sources.jar            # AAR 附带源码 jar
│   ├── pitchdemo.exe                # 已编译的 Demo 可执行文件
│   ├── test_a4.wav                  # 合成 440Hz+谐波测试音频
│   └── vocal_*.wav                  # 模拟人声测试音频（颤音/噪声/音阶序列）
│
├── app/                             # 安卓工程（Android Studio 打开）
│   ├── settings.gradle.kts          # rootProject "PitchHit"
│   ├── build.gradle.kts             # AGP 8.5.2 + Kotlin 2.0.21
│   ├── gradle.properties
│   ├── gradle/wrapper/              # Gradle 8.7 wrapper（阿里云镜像分发）
│   ├── PitchHit-debug.apk           # 已构建的调试包
│   ├── PitchHit-release.apk         # 正式签名包（1.5）
│   └── app/
│       ├── build.gradle.kts         # minSdk 26 / compileSdk 34 / ABI 四架构
│       ├── libs/pitch.aar           # 引用的 Go 引擎 AAR
│       └── src/
│           ├── main/
│           │   ├── AndroidManifest.xml  # RECORD_AUDIO 权限
│           │   └── java/com/pitchhit/app/
│           │       ├── MainActivity.kt          # 入口 + 权限申请 + 页面导航 + 星级落盘
│           │       ├── audio/AudioRecorder.kt   # AudioRecord 采集 + PCM 转换
│           │       ├── vm/PitchViewModel.kt     # 判定状态机 + 句柄管理 + 历史/结算挂钩
│           │       ├── vm/SessionSummary.kt     # 本局结算聚合（准确率/偏差定位/建议）
│           │       ├── ui/PitchScreen.kt        # 靶心仪表 Compose UI（含结算弹窗）
│           │       ├── level/                   # 关卡数据（6 章 60 关）+ 星级持久化
│           │       ├── achievement/             # 成就系统（10 个成就）
│           │       └── history/                 # 历史记录（逐音持久化 + 记录墙）
│           └── test/java/com/pitchhit/app/vm/
│               └── SessionSummaryTest.kt        # 结算聚合单元测试（14 个用例）
│
└── docs/                            # 文档
    ├── 音准训练App技术方案.md         # 9 章技术方案
    ├── 游戏化产品设计方案.md           # 游戏化设计
    ├── 测试指南.md                    # 测试文档
    └── 模拟人声验证报告.md            # 引擎鲁棒性验证（颤音/噪声/音阶）

scripts/
├── verify.sh                        # 一键验证：测试 + 构建 + APK 完整性校验
├── build-release.sh                 # 正式签名包构建 + 校验
└── push-to-github.sh                # 推送仓库（令牌不落盘，推送前拦截签名材料）
```

---

## 核心功能清单

| 功能 | 说明 |
|------|------|
| 实时音高识别 | 麦克风 PCM 实时提取基频（F0），主算法 go-yinfft + 自相关倍频交叉验证 |
| 音名/八度映射 | 频率 → 最近半音（C=0…B=11）+ 八度 + 音分偏差（十二平均律，A4=440Hz） |
| 七声标准音判定 | do/re/mi/fa/so/la/si 七声标准音，支持「移动 do」任意调性（C…B）+ 八度切换 |
| 音准偏差反馈 | 音分偏差 cents，阈值 25/50：`|cents|≤25` 音准、`≤50` 合格、否则偏高/偏低 |
| 游戏化判定 | 完美(≤5)/音准(≤25)/合格(≤50)/脱靶(>50) 四态 + 滞回防抖稳定判定 |
| 发声时长引导 | 实时进度条显示「已保持 X / 0.6 秒」，静音/换音自动清零，明确回答「要唱多久」 |
| 连击 / 得分 / 生命 | Combo 连击、得分（150/100/60）、生命值 3 颗、前 2 次脱靶新手保护 |
| 方向反馈 | 明确提示偏高/偏低及程度（`↑ 偏高了，放松一点` / `↓ 偏低了，再高一点` / `✓ 命中靶心`） |
| 标准音试听 | 点选目标音/调性/八度即自动播放对应标准音（无需单独试听按钮） |
| 历史记录 | 逐音记录（时间/目标音/唱名/频率/音分/判定），SharedPreferences 持久化，可查看/清空 |
| 历史重听对比 | 点任意记录回放「标准音 / 你当时唱的音（按频率合成）」+ A/B 连听，偏差刻度定位、八度提示，并给出宋大叔式「先听后唱、按部就班」唱法建议 |
| 本局结算 | 停止练习后弹结算：得分、准确率、最高连击、平均偏差、整体偏高/偏低倾向、最准与最需练的音、训练建议 |
| 关卡系统 | 6 大章 60 关（单音→双音→音阶→移动 do→八度→实战曲目），通关按准确率评 1~3 星并持久化 |
| 成就系统 | 10 个成就，4 档稀有度，SharedPreferences 持久化 |
| 命令行 Demo | `pitchdemo` 读 WAV 逐帧识别 + 判定，零 CGO 依赖 |
| 自动化测试 | Go 侧 29 个（引擎 17 + bridge 契约 12）＋ Kotlin 侧 138 个（判定链路 17 + 核心链路验收 8 + 音高数学 11 + 结算 14 + 防抖状态机 8 + 半音诊断 9 + 滑窗切分 7 + 轨迹 7 + 显示平滑 7 + 波形 7 + PCM 契约 6 + 播放器生命周期 9 + 历史对比/建议 7 + 进步分析 6 + 自检信号 4 + 按钮状态 5 + 游戏数据完整性 4 + 首次引导 2） |
| 自助体检 | 页内分别验证原生引擎（合成 440Hz 走 JNI）、扬声器（600ms 纯音）、麦克风（实时电平与峰值），一眼定位故障环节 |
| 进步趋势 | 历史页「📈 趋势」：命中率、平均偏差、偏差折线、七声短板排行与针对性建议；成就横幅 3.5 秒自动收起，底部开始按钮固定不遮挡 |
| 首次引导 | 首次启动三步图文引导：听标准音 → 保持 0.6 秒 → 看结果与自检；可跳过，完成后不再打扰 |
| 隐私 | 音频仅本地处理，不上传服务器 |

---

## 环境要求

| 组件 | 版本 / 路径 | 说明 |
|------|-------------|------|
| Go | 1.27.5（`D:/dev/go1.27.5.windows-amd64/go`） | 引擎编译与测试 |
| gomobile / gobind | 已装于 GOPATH/bin | 编译 AAR |
| Android SDK | `D:\dev\android-sdk`（platforms;android-34、build-tools;34.0.0） | APK 构建 + gomobile |
| Android NDK | 27.2.12479018 + cmake 3.22.1 | gomobile 交叉编译 |
| JDK | 21 | Gradle 构建 |
| Gradle | 8.7（wrapper，阿里云镜像分发） | 安卓构建 |
| Android Gradle Plugin | 8.5.2 | `app/build.gradle.kts` |
| Kotlin | 2.0.21（含 `kotlin.plugin.compose`） | Compose 编译 |
| 最低系统 | Android 8.0（API 26） | `minSdk` |

---

## 快速开始

### 1. 构建 Go 引擎并运行测试

```bash
export GOROOT="D:/dev/go1.27.5.windows-amd64/go"
export GOPATH="D:/dev/go1.27.5.windows-amd64/gopath"
export GOTOOLCHAIN=local          # 防止系统默认 go1.25.1 污染
cd engine
go test ./...
```

### 2. 编译 AAR（gomobile bind）

需要 `ANDROID_HOME` 与 `ANDROID_NDK_HOME`。gomobile 是 Windows 可执行文件，请在 **PowerShell** 下执行（Git Bash 下 `go` 会找不到）：

```powershell
$env:ANDROID_HOME = "D:\dev\android-sdk"
$env:ANDROID_NDK_HOME = "D:\dev\android-sdk\ndk\27.2.12479018"
$env:PATH = "$env:ANDROID_HOME\platform-tools;$env:PATH"
$env:GOROOT = "D:\dev\go1.27.5.windows-amd64\go"
$env:GOPATH = "D:\dev\go1.27.5.windows-amd64\gopath"
$env:GOTOOLCHAIN = "local"

cd D:\wokebuddy\music\engine
# 若 go.mod 缺少 tool 指令，先补上（仅需一次）
go get -tool golang.org/x/mobile/cmd/gobind
# 编译 AAR
gomobile bind -target=android -o pitch.aar trainer/engine/bridge
```

产物 `pitch.aar` 生成在 `engine/` 下，需复制到 `app/app/libs/pitch.aar` 供安卓工程引用。

### 3. 构建 APK

```powershell
$env:ANDROID_HOME = "D:\dev\android-sdk"
$env:JAVA_HOME = "D:\dev\jdk-21"   # 替换为实际 JDK 21 路径

cd D:\wokebuddy\music\app
# 方式一：使用 Gradle wrapper
.\gradlew.bat assembleDebug
# 方式二：使用本地 Gradle（绕过 wrapper）
D:\dev\gradle-8.7\bin\gradle.bat assembleDebug
```

产物：`app/PitchHit-debug.apk`（Gradle 原始输出在 `app/app/build/outputs/apk/debug/app-debug.apk`）。

### 4. 跑命令行 Demo

```bash
cd engine
# 仅识别音高，逐帧输出频率/音名
./pitchdemo.exe test_a4.wav

# 以 C 大调 do=C4 为目标音，输出音准判定
./pitchdemo.exe test_a4.wav do 0 4
```

用法：`pitchdemo <input.wav> [solfege] [key_root] [octave]`
- `solfege`：do/re/mi/fa/so/la/si（可选，不传则仅识别音高）
- `key_root`：0=C, 1=C#, 2=D, …, 11=B（默认 0）
- `octave`：八度，默认 4

支持的输入：PCM 8/16/24/32-bit 整数 WAV，单/双声道（多声道取第一声道），44.1kHz 最佳（自动重采样）。

---

## 已知构建命令

```bash
# Go 单元测试（引擎 15 + bridge 契约 12）。注意：git bash 下 export PATH 不生效，
# 必须用 go.exe 全路径，否则会落到系统的 go1.25.1
cd engine && GOROOT="D:/dev/go1.27.5.windows-amd64/go" \
  GOPATH="D:/dev/go1.27.5.windows-amd64/gopath" GOTOOLCHAIN=local \
  "D:/dev/go1.27.5.windows-amd64/go/bin/go.exe" test ./... -count=1

# Kotlin 单元测试（18 个测试类共 138 个用例）
cd app && gradlew.bat testDebugUnitTest

# 编译 AAR：gomobile bind（PowerShell，需 ANDROID_HOME + ANDROID_NDK_HOME）
gomobile bind -target=android -o pitch.aar trainer/engine/bridge

# 构建 APK：wrapper 或本地 gradle（PowerShell）
gradlew.bat assembleDebug

# 命令行 Demo
pitchdemo <wav> [solfege] [key_root] [octave]
```

---

## 一键验证

改动引擎或 UI 后，用一条命令完成「测试 → 构建 → 交付物校验」：

```bash
bash scripts/verify.sh          # 全量：Go 测试 + Kotlin 单测 + 构建 debug APK + APK 校验
bash scripts/verify.sh --fast   # 快速：仅 Go 测试 + 校验现有 APK（跳过构建）
bash scripts/build-release.sh   # 构建正式签名包 → 项目根目录 PitchHit-release.apk
```

脚本依次检查：

| 阶段 | 检查内容 |
|------|---------|
| Go 测试 | `engine/pitch` 17 项 + `engine/bridge` 契约 12 项 |
| Kotlin 测试 | 138 项（汇总全部 `TEST-*.xml`，断言 `failures=0 errors=0`） |
| APK 校验 | 包名、入口 `MainActivity`、`RECORD_AUDIO` 权限、minSdk 26 / targetSdk 34、四 ABI、v2 签名、dex 内 `bridge.Bridge` 与 `go.Seq`、4 个 `libgojni.so` |

CI 与本地同口径：`.github/workflows/verify.yml` 在 push / PR 时跑 `go vet` + Go 测试 + Kotlin 单测 + debug 包构建，并把用例数写进 Job Summary、把测试报告与 APK 作为 artifact 上传。

### 正式包签名

`app/app/signing.properties` + `app/app/release.keystore` 为本项目自带的**本地开发密钥**（密码明文仅用于本机出包验证）。正式上架前请替换为自有密钥，**不要公开仓库或分享 keystore**；更换后只改 `signing.properties` 即可，脚本无需改动。当前版本 `1.5 (code 6)`。

**关键约定**：脚本内一律使用 `go.exe` 绝对路径与 `cygpath` 转换后的 Windows 路径——Git Bash 的 `/d/...` 形式无法被 aapt/apksigner 等原生工具识别。

---

## 推送到 GitHub

首次推送（仓库需先在 GitHub 上建好，**不要**勾选 README/gitignore/LICENSE，避免远端有内容挡住首次推送）：

```bash
# 方式一：用一次性访问令牌（推完立刻从 .git/config 移除，不会进 git log）
GITHUB_TOKEN=ghp_xxxxxxxx bash scripts/push-to-github.sh https://github.com/<用户名>/pitchhit

# 方式二：本机已有可用凭据（Git Credential Manager 已登录）
bash scripts/push-to-github.sh https://github.com/<用户名>/pitchhit

# 远端已有内容且确认覆盖
bash scripts/push-to-github.sh https://github.com/<用户名>/pitchhit --force
```

脚本会先做三件体检再推：分支与 HEAD 摘要、未提交改动提示、**是否误把 `release.keystore` / `signing.properties` 纳入版本管理**（命中即中止）。

### 哪些东西不进仓库

| 排除项 | 原因 |
| --- | --- |
| `release.keystore`、`signing.properties` | 签名私钥 + 明文口令，泄露即可被签出假冒包。换机器出包时自行放入，构建脚本会读取 |
| `*.apk` | 交付物，用 `scripts/build-release.sh` 现场生成；要分发请用 GitHub Releases |
| `build/`、`.gradle/`、`local.properties` | 构建产物与本机路径 |
| `engine/pitch.aar`、`pitch-sources.jar`、`pitchdemo.exe` | gomobile 编译产物，用 `gomobile bind` 现场生成（`app/app/libs/pitch.aar` 作为已定版依赖保留，保证 clone 后可直接构建 App） |
| `.workbuddy/` | 本地会话记忆与缓存 |

**若密钥已经推上去过**：仅删除文件无用（历史里还在），必须用 `git filter-repo` 重写历史并立即吊销旧密钥。

---

## 注意事项（已知坑）

1. **GOROOT 污染**：系统 `PATH` 默认的 `go` 是 1.25.1，与本项目要求的 1.27.5 不一致。每次运行 `go` 前必须显式 `export GOROOT/GOPATH`（并建议 `GOTOOLCHAIN=local`）覆盖，否则会编译/运行在错误版本上。

2. **gomobile 需 tool 指令**：新版 `gomobile bind` 要求 `go.mod` 中声明 `tool golang.org/x/mobile/cmd/gobind`。若缺少，用 `go get -tool golang.org/x/mobile/cmd/gobind` 添加（项目 `engine/go.mod` 已含此指令）。

3. **gomobile 必须在 PowerShell 下运行**：gomobile 是 Windows exe，Git Bash 环境下 `go` 会被错误解析找不到。务必用 PowerShell 并设置 Windows 风格路径的 `PATH`/`ANDROID_HOME`/`ANDROID_NDK_HOME`。

4. **阿里云镜像**：Gradle wrapper 的 `distributionUrl` 与 Maven 仓库均已指向阿里云镜像（`settings.gradle.kts`、`gradle-wrapper.properties`），并设置 `validateDistributionUrl=false` 加速下载。如网络环境不同可相应调整。

5. **sdkmanager.bat 路径坑**：`sdkmanager.bat` 需要 Windows 风格路径的 `JAVA_HOME`，用 PowerShell 而非 cmd/heredoc 设置。

6. **Kotlin 版本**：`kotlin.plugin.compose` 需要 Kotlin 2.0.21（1.9.x 无此插件），否则 Compose 编译失败。

7. **gomobile JNI 边界限制**：gomobile 只支持基础类型（int/float/double/string/[]byte 等），不支持 `[]float32`、struct、error、map。因此桥接层约定：PCM 用 `[]byte` 传（float32 小端序列化）、结果用 JSON 字符串返回、检测器实例用 int 句柄管理（见 `engine/bridge/bridge.go`）。

8. **Java 类型映射**：Go 的 `int` 在 Java 侧映射为 `long`。调用时 `Bridge.newDetector(long, long)`、`Bridge.judgeTuning(long, String, long, double)` 等需传 `Long`。

9. **首次 `gradlew` 会下载 Gradle 发行版**：wrapper 的 `distributionUrl` 指向阿里云（8.7，约 130MB），首次联网构建需等下载完成；完全离线的机器直接用 `D:\dev\gradle-8.7\bin\gradle.bat` 构建（效果一致）。

---

## 相关文档

- [音准训练App技术方案](docs/音准训练App技术方案.md) — 9 章技术方案（架构 / 算法原理 / 判定逻辑 / 里程碑 / 风险）
- [游戏化产品设计方案](docs/游戏化产品设计方案.md) — 游戏化设计（靶心隐喻 / 关卡 / 成就 / 视觉风格）
- [测试指南](docs/测试指南.md) — 测试现状与测试方法
- [模拟人声验证报告](docs/模拟人声验证报告.md) — 引擎在颤音/噪声/音阶序列下的鲁棒性验证结果
- [专项测试报告](docs/专项测试报告.md) — 核心功能专项测试：逐版本缺陷记录、判定链路验收、残余风险与真机验证步骤
- [发布说明 1.5](docs/发布说明-1.5.md) — 本版变化、验证数据与已知限制（可直接用作 GitHub Release 正文）

---

## 许可证

[MIT](LICENSE) © 2026 aka

可自由使用、修改与再分发，保留版权声明与许可声明即可。**注意**：仓库不含 `release.keystore` 与 `signing.properties`，
自行分发安装包请使用你自己的密钥签名（详见上文「推送到 GitHub」一节）。
