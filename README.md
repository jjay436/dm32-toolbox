# DM32 工具箱（DM-32UV 原生工具箱）

给 **DP570 / DM-32UV** 这类电台做本地工具的原生 Android App：识别电台、读写信道、刷各家开源固件、做备份与写回、写卫星库。纯 Java、不用 AndroidX，一个 Activity 跑完，装到手机插上写频线就能用。

作者 **BD7MSL**。包名 `com.dm32.toolbox`，当前版本 2.19.69（versionCode 203），minSdk 21 / targetSdk 33。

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
UI开发规则.md              开发规则：界面（卡片、说明、危险操作、二级菜单）+ 第 10 节「协议问题先去固件网站源码里找」
test/RomTest.java         主机端模拟器：不在电台旁边也能验 boot ROM / stub 协议
```

## 构建

不依赖 Gradle，`build.sh` 直接调 SDK build-tools 与 JDK：

```bash
bash build.sh    # 产出 dm32-native.apk
```

脚本顶部几个路径（build-tools、JDK、android.jar、usbserial 的 classes.jar）和签名 keystore 是作者本机路径，换机器要改。**签名 keystore 与口令不在仓库里**，请用自己的 keystore 替换 `apksigner sign` 那一行。

注意：`usbserial` 的 jar 必须作为 d8 的**输入**（不能只当 `--classpath`），否则装到手机上会 `NoClassDefFoundError: UsbSerialProber`。

## 界面规则

改界面或改刷机协议前先读 `UI开发规则.md`：第 10 节规定「刷不动先去固件网站和它们的源码里找答案」，并记录了已确认的协议事实（boot ROM、0x52、CH340 门槛、板级参数表位置）。

界面部分的口诀：卡面只放按钮和一行状态，解释一律收进「!」；会毁电台的动作红底 + 两道确认；二级菜单统一用 `menuSheet()`；只读动作绝不标红。

## 说明

本项目按作者自己的机器与电台调试，协议细节来自各家开源固件与网页刷写工具的源码（OpenDMR / RadioFoundry / WaveX / OpenGD77 系），刷机有变砖风险，动手前先备份。

## 更新日志（近期）

- **2.19.69** 一键刷入只剩两道闸、之后自己走完：① 备份闸（底稿齐了就是「底稿在，可以刷」+ 继续刷入 / 再存一份 / 取消；缺了就「这台的底稿还没存」+ 去备份 / 存在别处了）② 最终确认（一句话说走向 + 取消 / 开始），删掉原来的第三层「会把固件换掉」弹窗（该警告并进标题的「会盖掉现在这份」和正文一行）。确认后：能在线升级的直接进进度条；不能的（原厂 / WaveX / RadioFoundry / 没认出）一律进 `startWaitThenFlash()` —— App 自己等 3 分钟、每 30 秒问一次 loader，用户只管关机 → 按住 PTT+SK1 → 开机，握上就接着同一根进度条写，不再要人去「救急通道」点第二遍。救急通道拆成两张菜单：「更新模式（厂商 loader）」= 等它进更新模式再刷 / 已在更新模式直接刷 / 只试握手；「boot ROM（芯片内）」= 试连通 / 刷入（急救）。刷写页文案同步压缩，入口改叫「两条通道 · 更新模式 / boot ROM」。UI开发规则新增第 3.7 条。
- **2.19.68** 高级页从 7 张卡收成 2 张 + 关于：外观卡只剩「现在：跟随系统」+ `换外观 ›`（三选一进二级菜单），其余并成一张「排查与工具」的五行入口（识别与排查 / 退出编程界面 / CPS 探测 / 离线自检 / 内置固件清单），点进去是独立小页、顶上 `← 返回高级`。刷写页二级菜单同步：行尾「!」改成和页面一样的灰底灰字（24dp），行距收紧；挑固件菜单标题带「现在选的是：…」，本机已有显示份数。
- **2.19.67** 一级页改「主卡 + 入口」：刷写页从 4 张卡收到 2 张（选固件变一行 `挑一份固件 ›`，四类入口 + 中文固件都进二级菜单；更新模式 / 只试握手 / boot ROM 两条并成一张「刷不动时」的入口卡，点开才是救急通道）；信道页联系人 / 接收组 / DTMF / 区域表 / 台站信息五张表改成 `foldArea()` 折叠，默认收起只留一行；备份页整机备份降为次要行。UI开发规则新增第 3.5 条「一级页只留主卡 + 入口」。
- **2.19.66** 首页去字化：状态卡只剩「大字 + 一行『现在装的』」，写频线细节/芯片 UID/排查都进「!」；两步卡把「第 1 步/第 2 步」的说明整段搬进「!」，卡面只留一行「线已连通 · 固件已读」+ 两颗按钮；删掉大标题下的口号、删掉「怕搞错？记住三句」整张卡（并进「先做这两步」的「!」），「去高级」改成一行小字链接。**「!」改成 22dp 灰底灰字**（危险卡淡红底红字），不再用高饱和蓝。刷写页路线改短句（`走在线升级 · 不用关机`）。
- **2.19.65** 全站纵向密度收紧，一屏能多放一块：卡片内边距 10/12/13、卡间距 12→8、卡内标题距上一块 8→4、卡标题 16→15sp、主按钮 50→48dp 且间距 12→8、次要按钮间距 10→7、列表行 12→9、大标题行 14→8、正文容器 10/16→6/10、页签栏与日志条各收 2–3dp。所有改动都在共享构造函数里，一处生效六个页签；主按钮 `minHeight` 保底 48dp、次要按钮保底 44dp，触点没有变小。
- **2.19.64** 加 boot ROM 通道（`RomLoader.java`，片内串行 ROM：48 ms 应答窗 + 慢线重复应答 + 0x18 装 stub + C7STUB 扇区读写 + 软复位），刷写页新增「① 试连通（零写入）」「② boot ROM 刷入（急救）」；0x52 握手改为 DTR/RTS 四态扫描（照网页刷写器的默认值先试「都高」）；`test/RomTest.java` 用模拟器验通全流程。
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
