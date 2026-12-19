## Why

一次没有返回，可能是动作未匹配、识别已暂停，也可能是系统接受后页面没有变化。复盘时需要能把佩戴反馈与当时信号对应起来。

## What Changes

- 在腕返内部记录近期片段及状态，支持标注、更正和清空。
- 提供只读导出和按版本离线回放，便于从真实反馈中查找遗漏。

## Capabilities

### New Capabilities

- `motion-journal`　收集有界的本机动作片段及可撤销反馈。

### Modified Capabilities

无。

## Impact

涉及本地私有存储、日志列表和 tools/ 下的导出工具。应用不读取手表全局日志，诊断副本不进入版本控制。

> 1.1 历史回填。归档日期为整理日期。当前行为以 openspec/specs 为准。
