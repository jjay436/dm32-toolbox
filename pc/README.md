# DM32 工具箱 · PC 版（Java Swing）

手机版（`../` 那个 Android App）的桌面版，同一套协议、同一套固件清单、同一套主题与语言。
纯 Java 17 + Swing，除了串口库 `lib/jSerialComm-2.11.0.jar` 不带任何第三方依赖，双击 bat 就能开。

作者 **BD7MSL**。当前版本 **0.21**（对应 Android 2.20.x 的功能面）。

## 跑起来

```
java -jar dm32-pc.jar
```

Windows 上直接双击 `启动DM32.bat`（默认用 `javaw`，不留黑窗）。
没装 JDK 的话装一个 JRE 17 就行：<https://adoptium.net/>。

**不想装 Java** 就用 exe 版：`DM32-Toolbox.exe` 自带运行时，解压双击即用（整包约 69 MB，压缩后约 25 MB）。
下载：<https://github.com/jjay436/dm32-toolbox/releases/tag/v0.21-pc>（`DM32-Toolbox-0.21-win64.zip`）。
自己打：`make-exe.ps1`（需要 JDK 17，因为 jpackage / jlink 只在 JDK 里）。

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-17'; .\make-exe.ps1
# 产物 dist\DM32-Toolbox\DM32-Toolbox.exe
```

## 能做什么

- **认电台**：选串口 → 点连接，自动握手（`0x52`，DTR/RTS 四态扫描）、识别固件族与版本，读到就出码表，不用单独「打开串口」。
- **码表**：信道 / 区域 / 联系人 / 接收组 / DTMF / **APRS** 六个页签，左列表右详情；OpenDMR 系按 OpenGD77 布局解析，RadioFoundry 系与各家 fork 按其树结构解析；改完写回电台并回读核对。
- **APRS**：8 条台站（偏移 `0x1588`，每条 64 字节，magic `0x4152/0x4153`），可新建、可改、可写回。
- **卫星**：读电台卫星库、写 TLE、按 NORAD 查 CelesTrak 补星历。
- **备份 / 写回**：整机备份、信道备份、单区备份；写回前自动留保底快照，写完给电台发重启。
- **固件**：七家（HK6B / RadioFoundry / OpenDMR / DM32 中文优化版 / NXDN-P25 / WaveX / DM32Mayhem），在线拉最新版本、直链、本地文件；刷前两道确认，程序区写前强制先备份。
- **仿真报告**：不插电台也能把「能不能刷、能不能用」过一遍 —— 8 项 × 7 家 = 56 项（清单条目 / 取件实测 / 直链与 SHA-256 / 刷写通道 / 码表族与基址 / 编解码往返 / 整片写入仿真 / 专属功能）。
- **外观**：10 套主题（默认 / 海洋 / 暗夜 / 樱花 / 终端 / …，圆角随主题变）、4 档界面材质（玻璃 / 云母 / 实色）、6 种语言（简中 / 繁中 / 英 / 日 / 西 / 印尼）。

## 目录

```
src/                     界面与流程（App / Ui / Conn / Ser / Fw / FlashJob / Theme …）
src/proto/               协议与数据（OpenFw / OpenDmr / Remote / FwSim / Cps / Loader / I18n …）
assets/firmware/catalog.json   固件清单（13 条，含当天实测的大小 + SHA-256）
assets/i18n/*.tsv        六种语言的文案表（键 + 译文，键序一致）
lib/jSerialComm-2.11.0.jar     串口依赖
MANIFEST.MF              主类 Dm32Pc
build.sh / build.ps1     命令行构建（Linux/macOS 与 Windows）
```

## 构建

需要 JDK 17。

```sh
# Linux / macOS
JAVA_HOME=/path/to/jdk17 ./build.sh

# Windows PowerShell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-17'
.\build.ps1
```

产物是 `dist/dm32-pc.jar`（fat jar，串口库已打进去），直接 `java -jar` 就能跑。

## 命令行开关（调试用）

```sh
java -jar dm32-pc.jar --sim                      # 打印完整仿真矩阵
java -jar dm32-pc.jar --shot out.png cps 0 "" zh # 无头渲染某一页（页面名 + 主题号 + 语言）
java -jar dm32-pc.jar --selftest                 # 点一次导航，验证界面能起
```

## 与手机版的关系

协议层、固件清单、主题与文案是同一套东西，两边各自实现界面：

- 手机版：`../`（Android 原生 Java，一个 Activity）
- PC 版：这里（Swing，左右分栏的桌面布局，不是把手机单列卡片照搬）

真机链路差异：手机走 USB OTG，PC 走 USB 转串口线（实测 Prolific PL2303 / CH340 都行）。

## 已知限制

- HK6B / NXDN-P25 这两家的固件本身支持 NXDN/P25，但本工具在 RadioFoundry 树码表里目前只暴露 FM/DMR，NXDN/P25 信道只能改名称和频率，模式切不了（等拿到一条真机记录补模式字节）。
- DM32Mayhem 没有直链产物，只能开网页刷写器；官网维护期间会 503。
- OpenDMR 下没有 Talker Alias 字段（`0x30` 是 RadioFoundry 树专有），界面会标注「这家固件没这个字段」。
