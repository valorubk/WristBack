## ADDED Requirements

### Requirement: 翻腕保亮状态

开启本机记录时，腕返 SHALL 区分保亮开始、确认后切换和申请被拒，导出工具可按事件汇总次数。

#### Scenario: 记录保亮阶段

- **WHEN** 保亮请求获准，随后完整翻腕的导航请求被系统接受且成功切换保亮
- **THEN** HOLD BEGIN 记录配置时长，HOLD CONFIRM 记录剩余时长，单位均为毫秒

#### Scenario: 拒绝或未知效果

- **WHEN** 保亮申请被拒绝或只有系统受理信息
- **THEN** 拒绝使用 HOLD DENIED 表示，不能从这些事件推断屏幕实际保亮成功
