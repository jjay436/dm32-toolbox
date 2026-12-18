# DM32 工具箱（DM-32UV 原生工具箱）

给 **DP570 / DM-32UV** 这类电台做本地工具的原生 Android App：识别电台、读写信道、刷各家开源固件、做备份与写回、写卫星库。纯 Java、不用 AndroidX，一个 Activity 跑完，装到手机插上写频线就能用。

作者 **BD7MSL**。包名 `com.dm32.toolbox`，当前版本 2.19.60（versionCode 194），minSdk 21 / targetSdk 33。

## 能做什么

- **认电台**：打开写频线就自动识别端口与固件族（OpenDMR 系、RadioFoundry、WaveX、官方 CPS 等），并显示固件版本。
- **刷固件**：内置官方包；开源固件走二级菜单（每家固件 → 该固件下的版本 / 功能分支），支持在线拉最新 bin、自定义直链、本机已有文件。刷前两道确认，程序区 / 整片写入前强制先备份。
- **信道**：读码表、看列表、改名称与参数、写回；开放固件下另有联系人、接收组、DTMF、区域表、台站信息。
- **卫星**：写 TLE 到电台的卫星库，支持离线自检。
- **备份**：整机备份（zip + info.txt + SHA-256）、信道备份（32 KB）、单独备份（程序区约 1 MB / 整片按芯片容量）；备份可自选目录、自定义文件名；写完自动给电台发重启命令。
- **写回**：从备份写回码表，可只挑区域（信道 / 设置 / 整块），写前自动留「写回前_」保底快照。

## 目录

```
src/com/dm32/toolbox/     Java 源码（MainActivity 是界面与流程，其余是协议/固件/工具）
res/                      资源（布局、图标、USB device_filter）
assets/                   内置资源（官方固件说明、TLE 等）
AndroidManifest.xml       版本号、USB 附加事件
build.sh                  命令行构建脚本（用 aapt2 / javac / d8 / apksigner）
UI开发规则.md              界面改造必须遵守的规则（卡片、说明、危险操作、二级菜单）
```

## 构建

不依赖 Gradle，`build.sh` 直接调 SDK build-tools 与 JDK：

```bash
bash build.sh    # 产出 dm32-native.apk
```

脚本顶部几个路径（build-tools、JDK、android.jar、usbserial 的 classes.jar）和签名 keystore 是作者本机路径，换机器要改。**签名 keystore 与口令不在仓库里**，请用自己的 keystore 替换 `apksigner sign` 那一行。

注意：`usbserial` 的 jar 必须作为 d8 的**输入**（不能只当 `--classpath`），否则装到手机上会 `NoClassDefFoundError: UsbSerialProber`。

## 界面规则

改界面前先读 `UI开发规则.md`：卡面只放按钮和一行状态，解释一律收进「!」；会毁电台的动作红底 + 两道确认；二级菜单统一用 `menuSheet()`；只读动作绝不标红。

## 说明

本项目按作者自己的机器与电台调试，协议细节来自各家开源固件与网页刷写工具的源码（OpenDMR / RadioFoundry / WaveX / OpenGD77 系），刷机有变砖风险，动手前先备份。

## 更新日志（近期）

- **2.19.60** 多选删除 + 自动快照清理 + 中文固件入口：我的备份 / 整机备份 / 本机固件三处都能进「多选删除」（全选、逐条勾、红字按钮带份数与体积，二次确认后连「下载/DM32」里的副本一起清）；备份页新增「自动快照」一行，把以前看不见的 `写回前_*`、`扇区_*`、`设置区_*` 保底快照收进来，支持多选清掉 / 只留最近 3 份 / 全清；刷写页加「要刷中文界面？→ 中文固件入口」，直通 DM32 中文优化版与 RadioFoundry 勾中文两条现成路径。
- **2.19.59** 删除入口：我的备份长按改成「改名 / 删除这份」，整机备份新增二级列表（点开看包内条目，长按删包、连「下载/DM32」里的副本一起删），本机固件列表长按删镜像（只删手机文件，电台不碰）。
- **2.19.58** 修整片读被系统判 ANR 杀掉（读到 768 KB 就被杀）：日志不再在锁里写盘，改由独立线程抄进文件；日志面板收起时不刷新那段文本；块长上限不再跟着降档后的值走（256 会永远升不回 512）。另加主线程卡顿哨兵，卡住时把主线程栈写进日志。
- **2.19.57** 备份页改版：「备份信道 · 32 KB」做主按钮，「整机备份」做基线存档，程序区（1 MB）降成一行文字入口，撤掉「单独备份」卡片。
- **2.19.56** 整机备份收尾补 `releaseRadio()`，异常也必放串口；完成卡按实际结果说明电台有没有真重启。
- **2.19.55** 修 0x7590 活 VFO 补丁的数组越界（最后一帧从 0x60 拷 32 字节进 112 字节数组），整片读末尾不再必崩。
- **2.19.54** 整机备份支持断点复用（`partFull`），中断后已读的部分不丢。
- **2.19.50–2.19.53** 备份页信息架构调整、二级菜单收敛（`menuSheet`）、若干文案与进度提示修正。- **2.19.49** 整片读不再逐帧记 TX/RX（日志 1.5 万行降到百行），速度日志整数溢出修正（原来会显示 -1 KB/s）。
- **2.19.48** 整片读取加 `readRangeFast`：不清输入缓冲、自发自校验（首字节 `0x52` + 长度对上才用），对不上自动退回慢路径。实测这台固件 CPS 单帧硬顶 **512 字节**（1024 起不回话），整片读 3.3 KB/s → 7.8 KB/s，16 MB 从约 60 分钟压到约 35 分钟。
- **2.19.46** 备份中途点「停止」不再产出半截 zip，一个字节都不写。
- **2.19.43** 进度刷新限流 250 ms，备份跑起来后点「停止」立刻能进（原先主线程被刷屏拖死）。
- **2.19.42** 信道基址改为前 4 条各探一次，第 1 号信道删掉也不会回落到 0。
- **2.19.41** 读表偶发错位修复：位图（读两遍取一致）说在用而没解出来的信道，逐条单读补回，并在表里标「读歪了」可重读。
- **2.19.40** 编辑弹窗去掉三个系统按钮（删除改表单内红字）；信道表加搜索框、汇总行（族 · 基址 · 条数 · 空槽）、空槽占位行。
- **2.19.39** 界面违规七条：危险配色归位、刷写页减字、首页只留两步、日志改竖屏浮层、高级页去重。
- **2.19.38** 信道写入 / 删除真机跑通：位图对应位清 0 + 记录 56 字节写 FF，写前后各单读一次核对，删前自动留扇区快照。
- **2.19.37** 修「读完 / 写完信道后电台屏幕停在 CPS 编程界面、不回正常收发界面」：收尾不再用读码表的探活包（固件收到第一笔码表数据就会打开 CPS 屏），改用 `'C' 5` 探活，并在放开串口前等满固件 2 秒静默，让屏自己 pop。
- **2.19.36** 修读信道时误报「读信道一般要在正常开机态」。
- **2.19.35** 信道页新增「电台信息」：读 / 改呼号与 DMR ID（`0x00E0` / `0x00E8`），写前自动备份 4 KB 设置扇区，写完回读逐字节核对。
- **2.19.34** 重启命令去掉多余的 `'C' 0`（它会把固件 2 秒关屏计时重置），改成 `'C' 5` + `'C' 6 0`。
- **2.19.33** 弹窗按钮皮肤修正（原先 `getButton()` 在 `create()` 后取不到），危险动作按钮红字。
- **2.19.32** 弹窗按钮在 `show()` 后再上色，正向按钮加粗、取消全大写。
- **2.19.31** 读信道前先 drain 串口、固件族探测失败重试；已知是 OpenDMR 系仍探不到就报错，绝不回退到原厂地址读写。
- **2.19.30** 弹窗统一 iOS 风格白天 / 夜晚双主题，Spinner 下拉跟随主题。

## 致谢

**固件作者。** 官方固件来自宝锋（Baofeng）。下面这些作者把各家的协议和刷机流程摸清楚并公开，这个 App 才刷得了：

- **OpenDMR** —— **Junqiang Shi · VA3BPF / BG8AM**（[va3bpf/OpenDMR](https://github.com/va3bpf/OpenDMR)，GPL-2.0）
- **RadioFoundry** —— **Spencer Fowler N4NQV · Alan Barrow KM4BA**（维护者，[radiofoundry/radiofoundry](https://github.com/radiofoundry/radiofoundry) 的 `AUTHORS`，[radiofoundry.org](https://radiofoundry.org)）
- **DM32 中文优化版** —— **BI1BIF**（[dm32-zh](https://bi1bif.github.io/dm32-zh/zh/index.html)，基于 RadioFoundry）
- **HK6B / ASOREC** —— **Steven Moreno（HK6B）**，哥伦比亚（[haking-test.org/dm32uv](https://haking-test.org/dm32uv/)）
- **WaveX** —— **uv32-wavex 团队**，主要贡献者 **Manuel EA7JRS** 等（[wavexradio.com/dm32](https://wavexradio.com/dm32/)、[uv32-wavex](https://github.com/uv32-wavex)）
- **NXDN-P25 版（Open25-DM32）** —— **lyra · XE1POC**（[donttellmeimcute](https://github.com/donttellmeimcute)，[dm32-web-cps-flasher](https://donttellmeimcute.github.io/dm32-web-cps-flasher/en/flash/index.html)）

没有他们的工作，就没有这个工具箱。

**App 作者** —— BD7MSL。界面和刷写逻辑踩过的坑，一半来自上面这些项目的源码，一半来自真机一次次刷坏的教训。

**AI 工具。** 协议对照、界面文案和大量重复的代码，是跟**豆包 Doubao、Claude、Gemini、ChatGPT** 一起磨出来的。

## 许可证

GPL-3.0，全文见 `LICENSE`。
## 下载

- 最新安装包：[Releases 里的 v2.19.60](https://github.com/jjay436/dm32-toolbox/releases/latest) → Assets → `dm32-2.19.60.apk`（直接点就下，不用编译、不用解压）。仓库里另存了一份 `dist/dm32-2.19.60.apk`
- 自己编：装好 Android SDK + JDK 8，跑 `bash build.sh`，产物是 `dm32-native.apk`