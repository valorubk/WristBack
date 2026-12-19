# 把腕返装到小米 Watch 6

[下载腕返 1.5 APK](https://github.com/valorubk/WristBack/releases/download/v1.5/WristBack-1.5.apk) · [所有版本](https://github.com/valorubk/WristBack/releases) · [手势说明](../README.md)

**适配范围**　开发和真机核对使用国行小米 Watch 6 eSIM 版（M2522W1，澎湃 OS 4，Android 15）。蓝牙版、其他型号和不同固件尚未验证。手表需要支持安装 Android APK。只支持 Vela 快应用的设备无法使用此安装包。

## 第一次安装

1. 在手机或电脑上下载 `WristBack-1.5.apk`。无需安装 GitHub 客户端。页面里的 Source code 压缩包是源码。
2. 如果已有适用于手表的 APK 安装工具，用它把 APK **安装到手表**。仅把文件复制过去不会完成安装。没有工具时可用下方的无线 ADB 方法。
3. 在手表应用列表打开「腕返」，点「开启无障碍服务 → 打开系统设置」，选择「腕返」并按系统提示确认。只有信任安装来源时才授权。若系统没有该入口，请看[无障碍入口缺失时](#无障碍入口缺失时)。
4. 回到腕返，确认首页显示「已开启」。可在「手势确认」里练习，这里不会跳转。离开腕返，进入普通应用后再试。手表亮屏、解锁时才会响应。

<img src="../preview/main.png" width="220" alt="服务已开启，默认翻腕回主页、晃腕返回上一级"> <img src="../preview/paired.png" width="220" alt="单晃返回，双晃回主页的示例配置">

默认向外翻腕再回正一次可回主页，快速来回晃一次可返回上一级。若想用**单晃返回、双晃回主页**，在「手势模式」选「单晃 / 双晃」，点「双晃」并选择「回到主页」。双晃初始未绑定，单晃无需等第二下。

## 使用电脑无线安装

适用于自己的手表和可信电脑。先下载 [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools)，在能运行 `adb` 的终端中切到 APK 所在目录。下方设备地址均为占位文字，使用表上显示的实际值。

1. 电脑和手表连同一个可信 Wi-Fi。在手表「设置 → 开发者选项」打开无线调试。若未显示开发者选项，可在「关于 → 版本信息」连续点系统版本，按提示操作。
2. 首次配对时，打开手表的「与新设备配对」弹窗，执行第一条命令后在本机输入配对码。已配对可以跳过第一条。回到无线调试主页查**连接端口**，它通常与配对端口不同。

```sh
adb pair 手表IP:配对端口
adb connect 手表IP:连接端口
adb devices -l
```

3. 核对列表中对应手表的设备标识与型号。下方「设备标识」替换为该行第一列，通常是手表 IP 加连接端口。首次安装时运行以下命令。

```sh
adb -s 设备标识 install WristBack-1.5.apk
```

显示 `Success` 后，在手表上打开腕返并授权。已安装同一正式签名的旧版本时，可用 `install -r` 覆盖升级。若出现 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`，请先核对旧包来源。开发调试版与正式版签名不同，不能直接覆盖。卸载会移除设置和本机日志，请勿为排错直接卸载。

## 无障碍入口缺失时

部分固件未开放系统无障碍菜单。若已安装官方仓库的 APK、理解权限用途并愿意给予腕返持续的全局返回和主页操作权限，可在自己的手表上通过已配对电脑手动启用。若系统明确禁止，请停止。无需解锁引导程序或刷机。

先用上面的步骤连接手表，核对目标。运行下面一行进入**手表的 shell**。

```sh
adb -s 设备标识 shell
```

在手表 shell 中运行以下内容。它读取现有无障碍服务列表，仅在缺少腕返时追加该服务。若输出错误，请停止并检查连接与权限。不要把当前服务名单、配对码或设备地址发布到网上。

```sh
service=dev.round.wristback/.WristService
current=$(settings get secure enabled_accessibility_services) || exit 1
case ":$current:" in
  *":$service:"*|*":dev.round.wristback/dev.round.wristback.WristService:"*) echo "Already listed" ;;
  :null:|::) settings put secure enabled_accessibility_services "$service" ;;
  *) settings put secure enabled_accessibility_services "$current:$service" ;;
esac
exit
```

等几秒后重新打开腕返，查看服务是否已连接。若仍未连接，检查固件是否允许用户安装的无障碍服务。可以在腕返内「无障碍服务 → 关闭无障碍服务」再次确认后撤销。只想临时停用可点「暂停手势」。

## 权限和隐私

- **无障碍**用于提交返回和主页请求，只接收窗口所属应用的包名，不读取屏幕文字、图片或按键。
- **使用情况访问权限**是可选项。仅在系统漏报切换、排除应用偶尔失效时考虑在系统设置中授权。这项权限能访问使用记录，腕返在亮屏解锁时用近期前台事件补查包名，不保存使用历史。未授权仍可依靠窗口通知工作。
- **振动与临时保亮**用于反馈和实验性的翻腕保亮。应用不主动唤醒暗屏，不更改系统抬腕亮屏。
- **动作日志**默认开启，近期传感器片段和用户评价留在手表内。可在「动作日志」关闭或清空。本应用未申请联网权限。

设置完可运行 `adb disconnect 手表IP:连接端口` 并关闭手表无线调试。日常使用无需电脑或手机。若使用了他人电脑，建议同时从手表移除配对。

## 核对下载来源

正式安装包的包名为 `dev.round.wristback`。在 [Release 页面](https://github.com/valorubk/WristBack/releases/tag/v1.5) 核对 APK 文件的 SHA-256。macOS 可用 `shasum -a 256 WristBack-1.5.apk`，Windows PowerShell 可用 `Get-FileHash .\WristBack-1.5.apk -Algorithm SHA256`。

使用 Android Build Tools 的 `apksigner verify --print-certs WristBack-1.5.apk` 可核对发布证书。1.5 正式签名证书的 SHA-256 指纹为

```text
4cf61a13ccd0e453b08ee9399f3e489829cc6569a3d4623f6cc39d352afbdae0
```

证书指纹用于识别发布者，文件校验值用于识别具体版本的 APK。
