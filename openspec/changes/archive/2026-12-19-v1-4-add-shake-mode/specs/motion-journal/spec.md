## ADDED Requirements

### Requirement: 识别方式与反馈

从 1.4 起，腕返 SHALL 将 CLASSIC、SINGLE 或 PAIR 写入片段，并按记录时的识别方式展示与回放。

#### Scenario: 切换模式后反馈

- **WHEN** 在翻腕模式下查看过去的仅晃腕记录
- **THEN** 仍可区分单晃和双晃，按当时方式展示可用更正选项

#### Scenario: 分组回放

- **WHEN** 同时有翻腕与晃腕、即时单晃和区分双晃的片段
- **THEN** 分开比较日常与练习，再按识别方式分组，不把即时单晃下反馈为双晃的记录计入门限比较
