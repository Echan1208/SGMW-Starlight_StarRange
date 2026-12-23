# 里程记录（StarRange）

一款面向 **2025 款五菱星光 EV（纯电）** 车机的开源续航与能耗统计 App（包名 `com.sgmwstarlight.starrange`）。

按你**自己的实际电耗**估算还能开多远，在车机顶部状态栏或左侧快捷栏常驻显示，并记录每次行程的里程、时长、电耗和能耗分项。不需要联网，不需要 Root，不读取位置。

<img src="screenshots/summary-night.png" alt="行程汇总" width="560">

> **安装后请先正常行驶约 50 km。** App 需要用这段路学习你的实际电耗，在此之前预估续航可能偏差较大，之后会更加准确。

---

## 适用车型与系统环境

| 项目 | 要求 / 实测环境 |
|---|---|
| 适用车型 | **2025 款五菱星光 EV（纯电）** |
| 车机系统 | Android 13，实测固件 `510C0061QLC0141041` |
| 屏幕参数 | `1920 × 1080`，`160 dpi` |
| 安装包体积 | 约 90 KB（纯原生 Android API，无第三方依赖） |

> **说明**：车辆数据使用这款车机的厂商信号，组件位置也按它的状态栏测量对齐，**目前只在上述一款固件上实测过**。其他车型、插混版本或不同固件可能读不到数据，或出现位置偏移。

---

## 功能

1. **更贴近实际的预估续航**：用剩余电量和你的综合电耗计算，随实际用电和动能回收实时增减。也可一键切换为原车的 CLTC 续航。
2. **三种常驻组件样式**：常规、胶囊、侧栏，点一下展开近期电耗、当日里程和充电后里程。充电时有动画。
3. **不挡原车功能**：组件可以放在语音窗右侧，也可以覆盖待机时的语音窗；唤醒语音、来电、全屏时自动让位。
4. **行程汇总**：本次行程、自上次充电后、近期电耗、当日里程、本月里程与耗电量、总里程，一页看完。
5. **行程能耗**：续航曲线与能耗曲线，点按或滑动即可查看任意位置的数值；并拆分驱动、空调与设备、动能回收和驻车用电。
6. **日夜配色**：页面跟随车机日夜模式，组件图标可跟随桌面壁纸明暗。

---

## 入群反馈问题

使用中遇到问题或有建议，欢迎扫码加入 QQ 群反馈，群号：**318336447**。

<img src="screenshots/qq-group.jpg" alt="QQ 群二维码，群号 318336447" width="240">

---

## 界面预览

> 行程汇总和续航曲线的截图使用演示数据。

| 常规样式 | 胶囊样式 |
|:---:|:---:|
| <img src="screenshots/home-normal.jpg" alt="常规样式" width="400"> | <img src="screenshots/home-capsule.jpg" alt="胶囊样式" width="400"> |
| **侧栏样式** | **日间模式** |
| <img src="screenshots/home-sidebar.jpg" alt="侧栏样式" width="400"> | <img src="screenshots/summary-day.png" alt="日间模式" width="400"> |
| **能耗曲线**（点按可查看该处数值） | **续航曲线** |
| <img src="screenshots/energy-use.png" alt="能耗曲线" width="400"> | <img src="screenshots/energy-range.png" alt="续航曲线" width="400"> |
| **设置** | **组件学习记录** |
| <img src="screenshots/settings.png" alt="设置" width="400"> | <img src="screenshots/record.png" alt="组件学习记录" width="400"> |

---

## 安装与授权

**请在停车状态下操作。**

### 1. 安装 APK

从 [Releases 页面](https://github.com/Echan1208/SGMW-Starlight_StarRange/releases/latest) 下载 `StarRange-v0.1.0.apk`，拷贝到车机安装，或通过 ADB 安装：

```bash
adb install -r StarRange-v0.1.0.apk
```

安装后打开一次车机桌面上的 **「里程记录」**，之后会随车机自动启动。此时已经可以统计里程和电耗。

### 2. 开启组件权限（只需一次）

想在状态栏或侧栏显示续航组件，需要再授权一次。实测固件没有提供这两项权限的设置页面，需要通过 ADB 执行下面这**一条**命令。

**电脑**（Windows 的 cmd、PowerShell 和 Mac / Linux 终端均可）：

```bash
adb shell "appops set com.sgmwstarlight.starrange SYSTEM_ALERT_WINDOW allow; appops set com.sgmwstarlight.starrange GET_USAGE_STATS allow"
```

**手机「甲壳虫 ADB」等软件的终端**（已经在 adb shell 里，不要带 `adb shell` 和引号）：

```bash
appops set com.sgmwstarlight.starrange SYSTEM_ALERT_WINDOW allow; appops set com.sgmwstarlight.starrange GET_USAGE_STATS allow
```

| 权限 | 用途 | 是否必需 |
|---|---|---|
| 悬浮窗 | 在状态栏或侧栏显示续航组件 | 显示组件时必需 |
| 使用情况访问 | 判断是否在桌面，让图标跟随壁纸明暗 | 可选，不保存其他应用的使用记录 |

授权状态可在 App 的「设置 → 组件权限」中查看。

---

## 使用说明

- **组件样式、位置和显示内容**在「设置」中切换，立即生效。关闭「显示组件」后仍会继续统计。
- **本次行程**从开机后首次挂入 D 挡或 R 挡开始。换挡、停车、熄屏都不会清零，熄火且车机休眠后，下次上车重新开始。
- **安装后行驶满 50 km，预估续航才会更加准确。** 满电续航的初始值为 380 km，它的影响在前 50 km 内逐渐降为零，之后完全由你的实际电耗决定。
- 安装之前的里程和电耗无法补回，统计从安装后开始。
- 升级时直接覆盖安装即可保留统计。卸载或清除应用数据会丢失全部记录。

---

## 续航是怎么算的

```text
预估续航 = 剩余能量 ÷ 综合电耗 × 100
```

- **剩余能量**：最近一次充满时的可用能量 × 当前精确电量。低电量时再参考电池管理系统给出的可用能量，取更保守的结果。
- **综合电耗**：长期平均电耗与最近 50 km 电耗的加权结果，包含空调和等红灯，已扣除动能回收。
- **动能回收**：长下坡时，如果回收的电量多于用电量，预估续航会相应回升，但有上限，避免过于乐观。
- **P 挡用电**：停车开空调会减少剩余续航，但不会拉高近期电耗。

「空调与设备」是**估算值**：车机不提供空调功率，App 在车辆停稳后测量用电功率，再按行驶时间推算。

完整公式、统计口径、车辆信号和日志格式见 [算法与数据说明](docs/algorithm.md)。

---

## 隐私

- 没有申请网络权限和定位权限，**数据不会离开车机**。
- 对车辆只读取，不写入任何车辆信号，不修改系统文件。
- 行程日志只记录里程、挡位、电量、能量和功率等读数及时间，不含位置，保存在应用私有目录。
- 不录音，不读取联系人和通话记录。「覆盖语音」模式只读取是否唤醒语音、是否正在通话。

---

## 已知限制

- 续航算法仍在持续路测。高速、长下坡和低电量行驶的数据还不充分，**安排行程时请以原车仪表和实际充电条件为准**。
- 熄火后很快重新上车、车机还没有休眠时，会继续算作同一次行程。
- 车机休眠期间的用电无法逐项记录，本月消耗电量可能略偏低。

遇到问题欢迎提 [Issue](https://github.com/Echan1208/SGMW-Starlight_StarRange/issues)，请附上车型、固件版本和下面命令的输出。输出包含总里程和行驶时间，公开前可先自行删去：

```bash
adb shell dumpsys activity service com.sgmwstarlight.starrange/.RangeService
```

---

## 卸载

```bash
adb uninstall com.sgmwstarlight.starrange
```

---

## 自行编译

不使用 Gradle，数秒即可完成构建：

```bash
./tests/run.sh
./build.sh
```

环境依赖：

- JDK 17
- Android SDK Build-Tools `34.0.0`
- Android SDK Platform `33`（需包含 `optional/android.car.jar`）

产物为 `dist/StarRange.apk`。首次构建会在 `~/.android/StarRange/` 生成你自己的签名，因此自行编译的版本不能直接覆盖 Releases 中的版本，需要先卸载。

停车状态下，也可以用 `./install.sh <车机IP:端口>` 安装，脚本会先确认固件系列、P 挡和零车速。

---

## 开源协议与免责声明

本项目基于 [MIT License](LICENSE) 开源。

本项目为车主个人作品，与五菱汽车官方无关。软件仅供同款车型车友交流与学习，续航和能耗均为估算，不构成行车依据。请勿在驾驶时操作界面。
