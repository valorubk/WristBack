# 腕返的需求与迭代

[使用说明](../README.md) · [现行规范](specs/) · [变更归档](changes/archive/) · [项目配置](config.yaml)

**当前基线为 1.8，个人版已在国行小米 Watch 6 eSIM 验收主要流程，尚未公开发布。** 在这里可以查一项操作的预期结果、追溯它何时发生变化，以及找到对应的实现与验证方法。正在讨论或实施的变更保存在 `changes/<变更名>/`。归档后用 `specs/` 判断当前行为。

## 从使用场景找到规范

| 要解决的问题 | 现行规范 | 主要实现 | 可用证据 |
| --- | --- | --- | --- |
| 谁负责跨应用返回，为什么一次动作只跳一次 | [全局导航](specs/global-navigation/spec.md) | [WristService](../app/src/main/java/dev/round/wristback/WristService.java) | 服务声明、导航受理结果、实际页面反馈 |
| 如何首次授权、免码恢复或忘记配对 | [圆屏设置](specs/watch-settings/spec.md)、[最小访问范围](specs/global-navigation/spec.md) | [PairActivity](../app/src/main/java/dev/round/wristback/PairActivity.java)、[ServiceActivation](../app/src/main/java/dev/round/wristback/ServiceActivation.java) | PairFlowTest、PairIdentityTest、PairingTest、PairingManifestTest，另需设备验证系统信任与绑定 |
| 如何判断服务断连，何时可离线恢复 | [前台离线恢复](specs/watch-settings/spec.md) | [ServiceRecovery](../app/src/main/java/dev/round/wristback/ServiceRecovery.java)、[RecoveryFlow](../app/src/main/java/dev/round/wristback/RecoveryFlow.java) | RecoveryPolicyTest、RecoveryFlowTest、RecoveryManifestTest、StopEvidenceTest，[清理、重启和覆盖升级记录](changes/archive/2027-01-01-add-foreground-offline-recovery/tasks.md) |
| 在哪些应用和屏幕状态下暂停 | [前台与排除名单](specs/foreground-policy/spec.md) | [Policy](../app/src/main/java/dev/round/wristback/Policy.java)、[RecentApp](../app/src/main/java/dev/round/wristback/RecentApp.java) | PolicyTest、前台切换与熄屏观察 |
| 一次翻腕或晃腕怎样算完整 | [动作识别](specs/gesture-recognition/spec.md) | [MotionDetector](../app/src/main/java/dev/round/wristback/MotionDetector.java)、[MotionInput](../app/src/main/java/dev/round/wristback/MotionInput.java) | MotionDetectorTest、SessionTest、实际佩戴片段 |
| 如何改绑、暂停或停用服务 | [圆屏设置](specs/watch-settings/spec.md) | [MainActivity](../app/src/main/java/dev/round/wristback/MainActivity.java)、[Options](../app/src/main/java/dev/round/wristback/Options.java) | BindingTest、[界面示例](../preview/) |
| 何时单晃立即生效，何时等待第二下 | [单晃与双晃](specs/shake-mode/spec.md) | [Binding](../app/src/main/java/dev/round/wristback/Binding.java)、MotionDetector | BindingTest、MotionDetectorTest |
| 如何练习、记住起手方向和换手 | [手势确认](specs/gesture-practice/spec.md) | MainActivity、[TrialDial](../app/src/main/java/dev/round/wristback/TrialDial.java) | 练习结果、确认状态与预览记录 |
| 翻腕保亮何时开始，哪些情况必须释放 | [翻腕保亮](specs/turn-hold/spec.md) | [TurnGuard](../app/src/main/java/dev/round/wristback/TurnGuard.java)、WristService | TurnGuardTest、模拟器电源状态、实际佩戴反馈 |
| 怎样区分漏识别、误触和没返回 | [动作日志与回放](specs/motion-journal/spec.md) | [GestureTrace](../app/src/main/java/dev/round/wristback/GestureTrace.java)、[LogFiles](../app/src/main/java/dev/round/wristback/LogFiles.java)、[Replay](../tools/Replay.java) | LogFilesTest、经用户评价的本地片段 |

[单元测试目录](../app/src/test/java/dev/round/wristback/)中的测试覆盖部分规则。表内的验证方式也包含后续需要收集的证据。规范中的场景描述验收条件，不能直接当成测试通过记录。

## 公开发布

参见[正式包分发规范](specs/release-distribution/spec.md)和[安装与授权指南](../docs/INSTALL.md)。安装包作为 GitHub Release 附件分发，签名私钥、原始诊断副本和本机设置不进入仓库。

## 版本沿革

| 版本 | 当时的使用问题与决策 | 变更归档 |
| --- | --- | --- |
| 1.0 | 系统缺少应用内通用返回。使用本地动作识别与全局导航，按包名暂停，默认排除 WMP。 | [引入腕部导航](changes/archive/2026-12-19-v1-0-introduce-wrist-navigation/) |
| 1.1 | 无法区分没识别和没返回。增加有限片段、用户标注与离线回放。 | [本机动作日志](changes/archive/2026-12-19-v1-1-add-motion-journal/) |
| 1.2 | 试动作会离开当前页面。加入独立练习、官方手势名称、方向确认和传感器连接复用。 | [手势确认](changes/archive/2026-12-19-v1-2-add-gesture-practice/) |
| 1.3 | 两轮往复太费力，固定映射不适合所有人。改为单次完整动作和两种可选绑定，旧日志仍保留原义。 | [单次动作与改绑](changes/archive/2026-12-19-v1-3-configure-single-gesture-actions/) |
| 1.4 | 翻腕容易触发系统息屏。增加仅晃腕模式，只在需要区分第二下时等待 440 毫秒。 | [单晃与双晃](changes/archive/2026-12-19-v1-4-add-shake-mode/) |
| 1.5 | 希望保留抬腕亮屏并继续使用翻腕。增加短时保亮实验，不修改固件或系统开关。 | [翻腕保亮](changes/archive/2026-12-19-v1-5-add-turn-hold/) |
| 1.6 | 部分固件没有无障碍服务入口。在腕返内输入本机六位码并确认启用，保留电脑授权。 | [表端配对码](changes/archive/2026-12-20-add-watch-code-setup/) |
| 1.7 | 配对成功后加密保存本机身份，改用当前连接端口免码恢复，支持忘记配对。 | [免码恢复](changes/archive/2027-01-01-reuse-watch-pairing/) |
| 1.8 | 让用户控制最近任务卡片，增加断连诊断。个人版在单独授权和开启选项后，强停后首次打开可离线恢复。 | [前台离线恢复](changes/archive/2027-01-01-add-foreground-offline-recovery/) |

仓库从 1.5 的真实工程快照开始。1.0 至 1.5 的六份归档根据需求沟通、早期服务代码、[旧版回放器](../tools/LegacyDetector.java)、历史格式、1.4 本地源码归档、现行源码及测试记录整理。早期版本没有完整的 Git 提交链，归档日期代表整理日期。每份归档的 proposal 解释动机，design 记录取舍和证据，specs 记录规则增删，tasks 记录完成与验证范围。

### 仍需真机验证

- **前台离线恢复**　1.8 个人版已验证同签名覆盖、一次重启、卡片切换、强停后离线打开、普通应用翻腕返回及隐藏后的一键清理。尚未单独验证全新安装、手动离线按钮、关闭隐藏后升级、其他固件与长期表现。详见[验收矩阵](changes/archive/2027-01-01-add-foreground-offline-recovery/tasks.md)。

- **表端配对和恢复**　1.7 调试版已在国行小米 Watch 6 eSIM 验证首次配对、跨配对进程免码恢复及系统实际绑定。无线调试重新开关后换端口的场景尚未实测。仍需核对无 WLAN 提示、系统撤销信任与重新配对。首次免取码授权仍在单独研究。

- **翻腕保亮**。已在模拟器验证软息屏、主动息屏及到期释放。在当前固件上，用户实际翻腕能否赶在息屏前保亮、是否有额外耗电，仍需新版佩戴反馈。手势确认页自行保持亮屏，不能替代普通应用中的验证。
- **识别体验**。单晃即时路径与双晃窗口可通过样本时序核对。真实响应速度、漏识别、误触、舒适度和重启后的持续工作情况还需要实际使用观察。
- **排查方法**。先确认用户当时的意图与页面结果，再对照本地动作片段、识别方式、前台暂停及保亮状态。无反馈的片段不推断成败。仓库仅保留归纳结论。

## 以后怎样迭代

使用 OpenSpec CLI 1.9.0 建立本项目。若本机缺少该工具，可运行 `npm install -g @fission-ai/openspec@1.9.0`。从仓库根目录工作，无需再次初始化。使用 Codex 时可通过仓库随附的 [OpenSpec 技能](../.agents/skills/) 创建、实施和归档变更。

1. 先用 `openspec list` 查找进行中的变更，用 `openspec list --specs` 找到相关规范。核对已有规则、代码和反馈。
2. 用 `openspec new change <变更名>` 创建小写短横线命名的变更。用 `openspec status --change <变更名>` 查看进度。按依赖顺序运行 `openspec instructions <产物> --change <变更名>`，编写 proposal、specs、design、tasks。
3. 将新增、修改、移除写进变更目录的增量规范。修改一条需求时保留仍然有效的场景。若旧行为整体失效，写明移除理由和迁移规则。实施前运行 `openspec validate <变更名> --type change --strict`。
4. 按任务修改实现、测试和使用说明。运行 `./tools/check.sh` 一次检查规范、归档任务、单测、Android Lint、调试包和个人版。依赖已缓存时可附加 `--offline`。脚本不会连接手表。
5. 记录验证范围，按实际结果勾选任务。变更完成后运行 `openspec archive <变更名>`，复核合并后的主规范与归档，再运行检查。把规范与对应代码一起提交。

构建依赖见[本地开发](../README.md#本地开发)。日志回放工具的输入保留在已忽略的本地目录，不提交 APK、设备标识、原始记录、签名或个人配置。
