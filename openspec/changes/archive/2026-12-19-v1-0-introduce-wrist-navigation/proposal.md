## Why

手表能把动作分配给应用或设备控制，却缺少应用内通用的返回和回主页选项。佩戴者希望保留应用自己的轻捏和搓指操作。

## What Changes

- 通过手表本地传感器识别两类腕部动作，调用 Android 全局导航。
- 加入亮屏、解锁、应用排除和暂停条件，默认排除 WMP。
- 在圆屏上提供手势开关、灵敏度和振动反馈设置。

## Capabilities

### New Capabilities

- `global-navigation`　在手表本地请求全局返回或回主页。
- `foreground-policy`　按屏幕、锁定、暂停与前台名单决定是否识别。
- `gesture-recognition`　从本地传感器信号识别翻腕与晃腕。
- `watch-settings`　在圆屏内配置手势、服务与反馈。

### Modified Capabilities

无。

## Impact

引入无障碍服务、可选的使用情况访问权限和振动权限。腕返可脱离电脑使用。授权只影响对应服务，应用不联网。

> 1.0 历史回填。归档日期为整理日期。当前行为以 openspec/specs 为准。
