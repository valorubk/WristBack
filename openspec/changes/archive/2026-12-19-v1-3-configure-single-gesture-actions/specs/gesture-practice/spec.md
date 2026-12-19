## ADDED Requirements

### Requirement: 旧确认兼容

腕返 SHALL 保留升级前的用户偏好，同时只把符合当前动作要求的确认显示为已确认。

#### Scenario: 从两轮动作升级

- **WHEN** 佩戴者曾在旧版完成两轮手势的确认
- **THEN** 单次动作需要重新确认，保留原有起手方向、灵敏度、开关与日志
