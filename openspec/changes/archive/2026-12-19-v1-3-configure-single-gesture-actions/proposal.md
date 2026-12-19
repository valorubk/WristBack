## Why

做两轮才执行会增加操作负担。用户先希望交换翻腕和晃腕的用途，随后明确希望自行分配两种导航操作。动作识别与实际执行的操作因此需要分开保存。

## What Changes

- 将两类手势改成一次完整往复即可匹配。
- 将手势身份与操作绑定分开保存，默认翻腕回主页、晃腕返回上一级。
- 兼容旧版动作日志，单次确认与旧版两轮确认分开。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `gesture-recognition`　取消两轮要求，定义完整往复和样本有效期。
- `watch-settings`　分开保存手势的绑定与启用开关。
- `global-navigation`　按当前有效绑定路由，取消跨应用残留动作。
- `motion-journal`　保留动作发生时的绑定，兼容旧日志。
- `gesture-practice`　将两轮确认与单次确认分开。

## Impact

涉及识别器、操作设置、无障碍导航、手势确认和旧数据解释。沿用既有开关、灵敏度、方向、排除名单与反馈。

> 1.3 历史回填。归档日期为整理日期。当前行为以 openspec/specs 为准。
