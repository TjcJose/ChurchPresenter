# 录音 Tab 设计（Audio Recorder）

> 状态：设计定稿（按确认方案执行）  
> 日期：2026-12-14  
> 目标：在主界面 Tab 区新增「录音」功能，把声音录制到本地音频文件。

## 1. 背景与调研

### 1.1 现状（本项目）
- 当前**没有**“录音到文件”功能（全库无 `MediaRecorder` / `AudioRecord` / 写 wav 的业务代码）。
- 已有可复用基础设施：
  - `shared-ui/.../utils/FfmpegBinary.kt`：已打包/定位 ffmpeg（`path` / `isAvailable` / `recheck()`，支持 Windows/macOS/Linux）。
  - `shared-ui/.../utils/CommandResult.kt`：`CommandRunner` + `readCommandOutput`（短命令执行/枚举抽象），测试夹具 `FakeCommandRunner`。
  - `canvas-engine` 已用 ffmpeg 做 dshow/avfoundation 设备与格式枚举（`CameraEnumeration.kt` / `WindowsCameras.kt` / `MacCameras.kt` / `CameraFormat.kt`），但仅覆盖**视频**设备；音频设备枚举需新写（复用同一模式）。
- 现有与音频相关但非录音：`MediaViewModel`（音视频播放）、DeckLink 采集卡音频直通（JNI）、bible-engine STT（接收外部转写文本，不采麦克风）。

### 1.2 obs-studio 参考（仅录音到文件链路）
参考 `obsproject/obs-studio`（master）：

| 阶段 | obs 实现 | 关键文件 |
|---|---|---|
| 采集 | Windows WASAPI 输入/环回；macOS CoreAudio；Linux Pulse/ALSA/PipeWire | `plugins/win-wasapi/win-wasapi.cpp`, `enum-wasapi.cpp` |
| 混音 | libobs 音频图，默认 48kHz/立体声 | libobs `audio-io` |
| 编码 | FFmpeg 音频编码器：默认 `ffmpeg_aac` 128kbps（64–1024）；另有 opus/pcm_s16le/s24le/f32le/alac/flac | `plugins/obs-ffmpeg/obs-ffmpeg-audio-encoders.c` |
| 混流写文件 | `ffmpeg-mux`：独立 muxer 进程经管道收包写容器，**边录边写**（崩溃不丢已录） | `plugins/obs-ffmpeg/obs-ffmpeg-mux.c/.h`, `ffmpeg-mux/` |

**取舍**：不移植 libobs（C/JNI、体积与依赖大）。本项目已自带 ffmpeg，采用 **ffmpeg CLI 子进程**完成“采集 + 编码 + 封装 + 边录边写”——一条命令即一条录音链路，天然边写边存；停止时优雅收尾。

### 1.3 Audio Record Wizard / NowSmart Audio Recorder 参考（操作模型）
Audio Record Wizard 已更名为 NowSmart Audio Recorder（nowsmart.com）。可确认的模型：
- 来源：系统声音 / 麦克风 / 两者混合；格式：MP3 / WAV / OGG / FLAC。
- 交互（经典 ARW 范式）：**Record / Pause / Stop** 三态按钮 + 时长/状态 + 来源/格式/保存位置选择；进阶有定时、热键、静音分段、修剪合并（非 MVP）。
- 本地离线，不上传。

## 2. 目标与范围

### 2.1 目标（P0 / MVP）
- 新增独立 **「录音」Tab**（控制面板，不投影，不接 `live-output`）。
- 录制**音频输入设备**的声音到本地文件（Windows 优先）。典型场景是**调音台/USB 声卡**进来的主混音（如 Allen & Heath **Qu-16** 通过 USB 接电脑），也兼容麦克风/其他声卡。
- 设备/格式/保存位置可选；**记住上次选择的设备**（调音台设备名固定时下次直接可用）。
- 按钮 **录制 / 暂停 / 继续 / 停止**（ARW 三态）；显示录音时长与状态。
- **边录边写**，停止后文件立即可用；录音中异常退出尽量保住已录部分。
- 默认：**MP3 128kbps，48kHz，立体声**，保存到 `~/.churchpresenter/Recordings/`。

### 2.2 非目标（后续）
- P1：Windows 系统声音（WASAPI loopback）+ 麦克风/系统混合；OGG/FLAC；打开文件夹/最近录音。
- P2：VU 电平表、静音自动分段、定时/热键、录音列表与回放、修剪/合并/转码。

## 3. 用户界面（Tab 面板）

纯控制面板，单卡片纵向布局（风格对齐现有 tab，Material3 / shared-ui 组件）：

- **来源**：`输入设备`（P0，默认）/ `系统声音(loopback)` / `输入设备+系统声音混合`（后两者按平台能力灰显；P1 开放）。
  - “输入设备”覆盖调音台、USB 声卡、麦克风等所有录音端点；**教会场景默认选调音台**（如 Qu-16）。
- **设备**：音频输入设备下拉 + 刷新；含“默认设备”。枚举出系统可用的录音端点（Windows 上 Qu-16 通常显示为 USB 音频设备名，如 `Digital Audio Interface (Qu-16)`，以实际枚举为准）。**自动记忆上次设备**。
- **格式**：MP3 / WAV（P0）/ OGG / FLAC（P1）；码率（MP3 128/192/256/320 kbps，默认 128）。
- **保存到**：目录选择（默认 `~/.churchpresenter/Recordings/`，记忆上次）；文件名可编辑（默认规则见 §4.4）。
- **主控区（状态机）**：
  - `Idle`：**[● 录制]**；来源/格式/设备可编辑。
  - `Recording`：红点 + 计时 `HH:MM:SS` + **[⏸ 暂停] [■ 停止]**；来源/格式锁定。
  - `Paused`：计时暂停 + **[● 继续] [■ 停止]**。
  - `Stopping`：禁用 + “正在保存…”。
  - `Error`：`reason`（ffmpeg 不可用/设备不可用/片段未保存/录制失败/合并失败）→ 一句本地化文案；技术细节作小字。
- **状态栏**：当前输出文件路径；最近一次录音“打开所在文件夹”。

## 4. 录音引擎设计

### 4.1 总体方案
- 可执行文件：`FfmpegBinary.path`；可用性：`FfmpegBinary.isAvailable`（不可用则提示，指向现有 ffmpeg 设置/打包说明）。
- 枚举（短命令）：复用 `CommandRunner` / `readCommandOutput`。
- 录音（长驻进程）：`ProcessBuilder(command).redirectErrorStream(true)` 启动 ffmpeg；**独立线程 drain stderr** 防阻塞（不能复用 `readCommandOutput` 的“读完再等退出”模式）；记录 pid/开始时间/分段文件。
- 注入点：`RecordingProcessFactory`（便于测试 fake 进程/脚本）。

### 4.2 命令构建（纯函数，单测重点）
`(AudioRecordingRequest, osName, ffmpegPath) -> List<String>`，按 OS/来源/格式生成**参数列表**（不用 shell 拼接，规避设备名空格/中文/括号）。

示例（Windows 输入设备，dshow；调音台/USB 声卡/麦克风均同一路径）：
```
ffmpeg -hide_banner -loglevel info -y -f dshow -i audio="<设备名>" -vn -c:a libmp3lame -b:a 128k -ar 48000 -ac 2 "<out.mp3>"
```
> 说明：Qu-16 通过 USB 作为音频接口接入 Windows 时，会暴露为一个录音端点（常见名如 `Digital Audio Interface (Qu-16)`，以实际枚举为准）。录制它与录麦克风在 ffmpeg 侧**完全一致**，只是设备名不同；因此 P0 只要做通“按设备名选输入设备”，就天然覆盖调音台。

- Windows 系统声音（P1）：WASAPI loopback `-f wasapi -i "<loopback设备>"`（先探测 `ffmpeg -devices`/`-list_devices` 能力）；探测不到则禁用并提示。
- macOS 麦克风：`-f avfoundation -i ":<audioIndex>"`（系统声音需虚拟声卡，P1+）。
- Linux：`-f pulse -i default`（备选 `alsa`）。
- 混合（P1）：双输入 + `-filter_complex amix=inputs=2:duration=longest:normalize=0`。

**格式/编码映射**（对齐 obs）：
| 格式 | 编码 | 备注 |
|---|---|---|
| MP3（默认） | `libmp3lame` | 128/192/256/320 kbps，兼容最好 |
| WAV | `pcm_s16le` | 无损；分段拼接最稳 |
| FLAC（P1） | `flac` | 无损压缩 |
| OGG（P1） | `libvorbis` | 开源 |

默认 `-ar 48000 -ac 2`。

### 4.3 生命周期（边录边写）
- **开始**：校验 ffmpeg/输出目录 → 按 §4.4 生成文件名（冲突去重）→ 起 ffmpeg → drain stderr → `Recording` + 计时开始。
- **停止**：向 ffmpeg stdin 写 `q\n`（优雅收尾，写容器尾）→ 等待退出（超时则 `destroyForcibly`）→ 校验文件存在且 size>0 → `Idle`/`Error`。不硬杀（避免容器尾损坏）。
- **异常退出**：非 0 退出 → `Error`（`reason` 映射成一句用户能看懂的本地化文案；stderr 尾行只作为一行小字 `detail`，不整段怼到界面）；文件已落盘则提示“已保存部分录音”。
- **崩溃恢复**：边录边写，意外退出保住截至当时数据（mp3/wav/flac 通常可播放）。

### 4.4 默认文件名规则（已确认）
- **格式**：`yyyy.MM.dd.<周几><时段>`（日期用点分隔，`yyyy.MM.dd`）。
- **周几**：`周一`…`周日`（本地日期的星期）。
- **时段**（按本地时间判定）：
  - `上午`：`08:00 <= 时间 < 12:00`
  - `下午`：`12:00 <= 时间 < 18:00`
  - `晚上`：`18:00 <= 时间 < 次日 08:00`（含 18:00 以后至次日 07:59:59，三档无空洞；凌晨归入“晚上”）
- **重名**：若目标文件已存在，在**时段后追加数字**，从 `2` 开始递增，扩展名不变：
  - `2026.12.14.周一上午.mp3`
  - `2026.12.14.周一上午2.mp3`
  - `2026.12.14.周一上午3.mp3` …
- **扩展名**随所选格式（`.mp3` / `.wav` / `.flac` / `.ogg`）。

示例（2026-12-14 周一）：09:30 → `2026.12.14.周一上午.mp3`；12:00 → `2026.12.14.周一下午.mp3`；19:20 → `2026.12.14.周一晚上.mp3`；06:45 → `2026.12.14.周一晚上.mp3`（凌晨归“晚上”）。

落点：`engine/RecordingFileNamer.kt` 纯函数 `(now: LocalDateTime, outputDir: File, extension: String, exists: (File)->Boolean) -> File`，便于单测注入时钟与文件系统。

### 4.5 暂停/继续（P0，分段拼接）
ffmpeg CLI 无通用暂停，采用**分段-拼接**（跨平台可靠）：
- 暂停 = 优雅停当前 ffmpeg（写 `q`）→ 段文件 `*.part001.<ext>` 落盘；计时暂停。
- 继续 = 起新段 `*.part002.<ext>`。
- 停止 = 收尾当前段 → 仅 1 段则直接 rename 为最终名；多段用 ffmpeg concat demuxer（`-f concat -safe 0 -i list.txt -c copy`）**无损拼接**为最终文件，再删除分段。拼接失败则保留分段并报错。
- 约束：暂停期间锁定格式/编码参数（保证分段可 `-c copy` 拼接）；MVP 主推 mp3/wav。

### 4.6 设备枚举
新建 `AudioDeviceCatalog`（纯函数 + `CommandRunner`，可测）：
- Windows：`ffmpeg -list_devices true -f dshow -i dummy` 解析音频设备（`(audio)` / `Alternative name`），过滤视频。
- macOS：`ffmpeg -f avfoundation -list_devices true -i ""` 解析 audio 设备索引+名。
- Linux：`pactl list short sources` → 回退 `arecord -L` / `ffmpeg -sources pulse`；失败则提供“默认设备”。

模型：`data class AudioInputDevice(val id: String, val label: String, val kind: Mic|Loopback|Default)`。

### 4.7 时长
本地 `System.nanoTime()` / 协程 ticker 累计（暂停不计），与 ffmpeg 输出解耦。VU 电平 P2。

### 4.8 实时电平波形（已实现，P0）
录制命令里插入一条**通过型**滤镜链（不影响输出文件），向 stderr 打印每帧峰值电平（dBFS）：
```
-af asetnsamples=n=1024:p=1,astats=metadata=1:reset=1,ametadata=mode=print
...
[Parsed_ametadata_1 @ ...] lavfi.astats.Overall.Peak_level=-18.063656
```
- `asetnsamples=n=1024:p=1`：把输入重切成 1024 采样（~21ms@48k）一帧。**必须**——实测 dshow 采集按 ~500ms 大缓冲送帧，`astats` 每秒只报 ~1.8 次；加 `asetnsamples` 后升到 ~37.8 次/秒。`p=1` 仅会在停止时给末帧补 ≤21ms 零，录音内容本身不变。
- `astats=metadata=1:reset=1`：逐帧统计，`reset=1` 保证每帧独立。
- `ametadata=mode=print`：把每帧 `lavfi.astats.Overall.Peak_level=<dB>` 打到 stderr。
- `RecordingProcess` 的 stderr 排空线程解析 `Peak_level=` → `(dB+60)/60` 归一化到 0..1（`-inf` 静音 → 0），每帧追加进 `recentLevels`（滚动 100 个样本 ≈ 2.6 秒窗口，~38 样本/秒）。UI 用 Compose `Canvas` 画绿色竖条波形：**固定槽宽、左右居中镜像**、最新样本在最右、旧样本向左滑出——像音频编辑器的波形；停止后保留最后一次波形，Idle 显示一条细基准线。

> 教训：`ebur128`（momentary）每 ~100ms 打一行、且积分 ~400ms，波形偏迟钝；`astats=reset=1` 直接输出在 ffmpeg 9.x 里只在滤镜结束打印一次，都不能用于实时波形。`astats+ametadata` 需配 `asetnsamples` 才有足够采样率。已实测 dshow 录音链路（麦克风 3s → 41KB mp3，exit 0，151 行电平）。


## 5. 模块与代码结构

### 5.1 新模块 `:audio-recorder`（单模块，包内分层）
对齐 `:dictionary`/`:web`：`cp.jvm-module` + `cp.compose` + `cp.test-home` + `java-test-fixtures`，依赖 `sharedUi/coreModels/strings/icons/settings/theme`。

```
audio-recorder/
  build.gradle.kts
  src/main/kotlin/org/churchpresenter/audiorecorder/
    AudioRecorderTab.kt                 # Compose 面板（ARW 三态按钮 + 表单）
    AudioRecorderViewModel.kt           # 状态持有、协程调度、设置读写
    engine/
      AudioRecorder.kt                  # 状态机 Idle/Recording/Paused/Stopping/Error
      FfmpegRecordingCommand.kt         # 纯函数：命令构建
      AudioDeviceCatalog.kt             # 设备枚举与解析（CommandRunner）
      RecordingFileNamer.kt             # 默认名/冲突去重/分段命名（§4.4）
      RecordingProcess.kt               # 进程启动/排空/优雅停止(q)/超时强杀
      RecordingModels.kt                # Request/State/Device/Format 枚举
  src/test/kotlin/.../
    FfmpegRecordingCommandTest.kt
    AudioDeviceCatalogTest.kt
    AudioRecorderStateMachineTest.kt
    RecordingFileNamerTest.kt
```

### 5.2 接入点（精确改动）

| 文件 | 改动 |
|---|---|
| `settings.gradle.kts` | `include(":audio-recorder")` |
| `composeApp/build.gradle.kts` | `implementation(projects.audioRecorder)` |
| `shared-ui/src/main/kotlin/org/churchpresenter/sharedui/models/Tabs.kt` | 枚举新增 `RECORDING`（工具类 tab，放 `MEDIA` 附近；不放 dev-only 尾部） |
| `shared-ui/src/main/kotlin/org/churchpresenter/sharedui/models/TabLabels.kt` | `Tabs.RECORDING -> Res.string.tab_recording` + import |
| `strings`（`*/composeResources/values*/strings.xml` 全 locale） | `tab_recording` 及面板文案（录制/暂停/继续/停止/来源/麦克风/系统声音/混合/格式/码率/保存到/文件名/正在保存/打开文件夹/无可用设备/ffmpeg 不可用…） |
| `composeApp/.../tabs/TabSection.kt` | `tabIcon` 加 `Tabs.RECORDING -> Icons.Filled.RadioButtonChecked`（与 STT 的 `Mic` 区分）+ import |
| `composeApp/.../TabPanesWiring.kt` | `when(tab)` 加 `Tabs.RECORDING -> AudioRecorderTabPane()` + `AudioRecorderTabPane()` 函数 + import |
| `composeApp` ViewModel 装配（`MainDesktopScope`/state） | 创建并持有 `audioRecorderViewModel`；窗口/作用域销毁时优雅停止录音 |
| `settings/.../AppSettings.kt` | 新增 `val audioRecordingSettings: AudioRecordingSettings = AudioRecordingSettings()` |
| `settings` 新建 `AudioRecordingSettings.kt` | `@Serializable data class AudioRecordingSettings(source, deviceId, format, bitrateKbps, sampleRate, outputDirectory, lastFileName)` 全默认 |
| `settings` 测试 | round-trip / 默认值（缺字段向后兼容） |

不改：`live-output` / `OutputLayers.kt` / `LegacyProgram.kt` / `PresenterScreen` / `Presenting`（不投影）；`canvas-engine`（不混入音频录制）。

## 6. 关键风险与对策
- **未 finalize 损坏**：stdin `q` 优雅停；超时再强杀；停后校验 size>0；默认 mp3/wav。
- **Windows 系统声音**：依赖 ffmpeg 是否含 `wasapi`，能力探测后再开放（P1）；MVP 仅麦克风。
- **设备名特殊字符**：参数列表传参，不拼 shell。
- **长录音阻塞**：独立进程 + stderr drain 线程；UI 只收状态。
- **暂停拼接**：concat demuxer `-c copy`，暂停期间锁定编码参数；失败保留分段。
- **状态一致**：单状态机串行（主线程/单协程）；进程退出回调切回 UI 线程。
- **退出清理**：ViewModel/scope 销毁时优雅停止，防孤儿 ffmpeg。
- **隐私**：纯本地、不上传。

## 7. 测试计划
- 单元：`FfmpegRecordingCommandTest`（win/mac/linux × 来源 × 格式 × 中文/空格设备名）；`RecordingFileNamerTest`（08:00/12:00/18:00 边界、凌晨归晚上、重名递增）；`AudioRecorderStateMachineTest`（状态转换/非0退出/重复开始拒绝/停止超时）。
- 枚举解析：`AudioDeviceCatalogTest` 用 `FakeCommandRunner` 喂 dshow/avfoundation/pactl 样本。
- Compose UI：按钮随状态显隐/禁用、格式锁定、错误文案。
- 截图 golden：Idle/Recording（**仅 macOS 录制，Windows 不重录**）。
- 手工（Windows）：麦克风录 mp3/wav 可播、时长正确；停止后立即可开；录音中强杀 app 文件可播；中文设备名可录。

## 8. 分期
- **P0**：模块 + Tab 接入 + 麦克风 + MP3/WAV + 录制/暂停/继续/停止 + 设备选择 + 保存目录/文件名 + 时长 + 边录边写 + 设置记忆 + 单测。
- **P1**：Windows 系统声音 loopback + 混合；OGG/FLAC；打开文件夹/最近录音。
- **P2**：VU 电平、静音分段、定时/热键、录音列表与回放。

## 9. 已确认决策
- 按本设计方案落地（P0：**输入设备录音，优先覆盖 Qu-16 调音台/USB 声卡** + MP3/WAV + 录制/暂停/继续/停止 + 设备选择 + 保存目录；系统声音/混合 P1）。
- 独立「录音」Tab（默认可见）。
- 默认 MP3 128kbps / 48kHz / 立体声 / `~/.churchpresenter/Recordings/`。
- 暂停采用分段拼接；记住上次所选设备。
- 平台 Windows 优先；mac/linux 保留同一抽象与命令构建/单测覆盖。
- 默认文件名：`yyyy.MM.dd.<周几><时段>`；时段 `上午 08:00-11:59 / 下午 12:00-17:59 / 晚上 18:00-次日07:59`；重名在时段后追加数字（从 2 起）。
