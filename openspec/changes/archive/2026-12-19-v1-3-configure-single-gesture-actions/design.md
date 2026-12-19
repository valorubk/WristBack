## Context

旧记录用 BACK、HOME 同时代表动作及固定操作。允许改绑之后，按照当前绑定解释旧记录会颠倒历史含义。

## Goals / Non-Goals

用一次完整手势执行用户绑定的操作。操作集合限定为 Android 返回与主页，不增加启动应用或其他联动。

## Decisions

用 TURN、SHAKE 表示动作，BACK、HOME 表示操作。解析旧版记录时保留旧手势语义和当时固定的目标。

翻腕要求主轴转出并反向回正。晃腕要求冲量和反向制动，单向尖峰不能独立触发。

预热后按传感器采样时间判定动作，执行前再次检查前台与开关，提交后另设防重复间隔。

## Risks / Trade-offs

动作缩短会改变误触和灵敏度表现。两轮算法的旧数据只供兼容性检查，不纳入当前识别效果比较。

## Evidence

BindingTest、MotionDetectorTest、LogFilesTest、tools/LegacyDetector.java 与 tools/Replay.java 可交叉核对。README 记录了 1.2 到 1.3 的覆盖升级检查。
