# 项目长期备忘：《2DSRD》（2D 地牢搜打撤，安卓）

## 项目性质
- 单机、回合制网格 Roguelite + 搜打撤，安卓优先。参照《三角洲行动》烽火地带的风险逻辑。
- 工作区：`D:/LMH/game/2dsrd`。设计文档在 `docs/`。

## 用户约定
- 2026-11-28：**每次向用户总结前，必须先把代码提交并同步到 GitHub 远端**（`dependon/2dsrd`，公开仓库）。本机 git 走代理会被 502 拦住，用 `build/upload_github.py` 通过 API 上传（token 从环境变量读取，不写进文件）。
- 2026-11-28：明确要求**只做计划、不写代码、不开始实现**。未经确认不要主动进入实现阶段。
- 2026-11-28（第二轮）：三条硬约束 —— ① **不依托任何游戏引擎**（不用 Unity/Godot/Cocos）；② **所有素材由 AI 自己生成**（脚本绘制像素图、脚本合成音频，不用第三方素材包/字体/音效库）；③ **纯单机**（不联网、无账号、无权限）。
- 计划书 v0.2 据此改为：Kotlin 原生 + Canvas 自绘 + 自研薄运行时（逻辑层纯 Kotlin，可在 PC 上跑 Bot 模拟）；素材全部由 `tools/` 下脚本生成；测试数据靠本地日志导出而非联网埋点。
- 2026-11-28（第三轮）：用户明确说"不是要做长期计划书，需要你帮我完成这项工程"——**从这时起进入实现阶段，直接动手做，不要再只写计划**。
- 已定决策（写死在代码里）：横屏；手绘矢量（代码绘制：抖动墨线+平涂+排线+沸腾线）；点击寻路；买断制、上线前暂时免费；**死亡掉落身上所有物品**（腰包设定作废）；无玩家间对抗；物资随机。

## 工程结构与构建
- `core/` 纯 Kotlin 逻辑层（Game、DungeonGen、Fov、Pathfinding、Inventory、Loot），`app/` Android 表现层（GameView 自绘、Hand 手绘工具、Sprites 精灵、Palette 调色板），`tools/dev.sh` 构建+安装+截图。
- 构建：`export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" && ./gradlew.bat :core:test :app:assembleDebug`。wrapper 的 distributionUrl 用官方地址（本机已缓存，不要改成镜像，镜像返回的不是 zip）。
- `Pathfinding.findPath` 的 lambda 是最后一个参数，调用时写尾随 lambda，不要再把它放在第 5 个位置。
- 调试：`adb shell am start -n com.srd.game/.MainActivity --el seed 123 --ez auto true` 开启固定种子 + 自动试玩。
- 模拟器：AVD 用 `Medium_Phone_API_36.0`（`test1` 是坏的），必须加 `-no-window -wipe-data`，且 adb server 要用后台任务 `adb nodaemon server` 常驻，否则设备一直 offline。
- 用户接受带首版数值的设计文档；所有数字是设计值，后续以模拟和测试为准。

## 三条设计支柱（评审新功能时的准绳）
1. 每一次搜索都是一次下注（搜索消耗回合、制造噪音）。
2. 损失是故事的一部分，但不能让人不想再来（死亡保留情报值/图鉴/任务进度/腰包）。
3. 短局、高密度决策（单局 8–15 分钟）。

## 文档
- `docs/开发计划书.md` v0.2：14 章 + 附录 A（三角洲映射）/ B（第 1 层数值速查）/ C（本地日志事件）。第 9 章是技术方案与素材自产方案。
- 本机环境：Windows，已有 Java 24、Node 22、Python 3.13、Android Studio（自带 JDK 21）、Android SDK 命令行工具、Gradle 8.10/8.11。注意 Gradle 8.x 不能跑在 Java 24 上，构建要用 JDK 21。

## 已完成 / 待做
- 已完成并验证：M0 可玩切片（地图生成、回合、视野、敌人 AI、搜索与噪音、随机战利品、网格背包、饱食度、撤离吟唱、坍塌、死亡掉全部、结算界面）。core 6 项测试通过；模拟器截图在 `docs/screenshots/`。
- 已完成（第五轮）：成长系统。core：`ItemKind.EQUIP` + 武器/护甲槽（`Player.weapon/armorItem/pen`）、`Recipes`（9 条）、`Training`（5 项，情报换永久属性）、`Game(seed, kit, depth, training)`、5 层地牢（`Enemy` 按 depth 缩放：生命 +30%/层、攻防 +2/层；材料 minDepth 分层；新敌人 WASP 第 2 层、GOLEM 第 3 层；`Profile.bestDepth/unlockedDepth/ticketPrice`）。app：城镇三页签（仓库/合成/训练）、底栏层数选择、局内装备/卸下按钮、HUD 属性标签。
- 设计意图（改动时别破坏）：装备带在身上死了一样掉；护甲每层 +2 是逼玩家造破甲武器的硬门槛；高级材料只在深层出；情报死亡也保留所以训练线稳步前进。
- 坑：页签切换后隐藏页签的按钮必须在 `hitButton` 里排除，否则会被误点（已修）。模拟器冷启动至少等 8 秒再点击。`gradlew` 构建和设备操作分两条命令跑，链在一起时构建偶尔不执行。
- 待做（按顺序）：数值模拟（跑 Bot 检验 5 层难度曲线）→ 局内进度存档 + 本地日志 → 各层不同美术主题 → 音频 → 兑换 / 保险 → 任务与剧情 → 素材生成脚本与数据表。
- 已完成（第四轮）：仓库与城镇。core `Profile`（金币、情报、统计、10×8 仓库、文本存档格式 `SRD1`、结算入仓、半价卖出、原价购买、门票 150G）；app `Store`（原子写入 + .bak 备份）和城镇界面（选物品 → 带上 → 下潜）。规则：付不起门票免票进场；仓库空且没钱时首次下潜送行会补给。模拟器上验证过杀进程重开仓库仍在。
- 往模拟器推文件要加 `export MSYS_NO_PATHCONV=1`，否则 Git Bash 会把 `/data/...` 转成 Windows 路径。读应用私有目录用 `adb shell run-as com.srd.game ...`。

## 待决策
基本没有了。实现细节上的取舍由我直接定，并在回复里说明。
