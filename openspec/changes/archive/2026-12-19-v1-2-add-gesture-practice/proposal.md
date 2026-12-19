## Why

在应用里直接试动作会改变页面，难以判断哪个动作被识别。用户需要能独立练习、确认并选择起手方向的入口。

## What Changes

- 使用「向外向内翻腕」和「快速晃动手腕」名称，提供倒计时与匹配结果。
- 让手势确认独立于全局操作和日志开关。
- 允许切换普通应用时复用已注册传感器，同时重置动作进度。

## Capabilities

### New Capabilities

- `gesture-practice`　练习识别并选择是否保存结果和方向。

### Modified Capabilities

- `gesture-recognition`　分离传感器连接与识别状态，限制跨应用样本。
- `motion-journal`　区分练习目标、预览与日常导航。
- `watch-settings`　补充圆屏交互、反馈和服务连接入口。

## Impact

涉及练习页、方向偏好、传感器生命周期与日志预览标记。旧日志和评价继续可读。

> 1.2 历史回填。归档日期为整理日期。当前行为以 openspec/specs 为准。
