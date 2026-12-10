# Anti-Printer

Minecraft **26.3** / Fabric 服务端 mod，专门对付**投影打印机**——也就是 Litematica 的 Printer 模块、Easy Place、以及任何把投影蓝图"自动垒出来"的东西。

纯服务端。玩家不用装任何 mod，也不用查客户端 mod 列表。

---

## 为什么服务端能抓

打印机不是魔法，它是**伪造 Client→Server 的 use-item 包**：

原版客户端右键方块时走的链路是
`MinecraftClient.doItemUse()` → `raycast()` 得到 `BlockHitResult` → `swingArm()` → 发 `ServerboundUseItemOnPacket` + `ServerboundSwingPacket`。

投影打印机的链路是
`Printer.tick()` → 自己 new 一个 `BlockHitResult`（点击点直接取目标方块的面中心）→ 直接 `sendPacket(ServerboundUseItemOnPacket)`。

这两条链路在**服务端可见的数据**上留下的痕迹完全不同。这个 mod 就是抓这些痕迹。

---

## 七个检测信号

| Flag | 权重 | 判定依据 |
|---|---|---|
| `SIGHT` | 3.0 | 上报的点击点不在玩家视线射线上。原版客户端的 hitVec 一定由 raycast 得到，与眼睛→点击点向量的夹角 < 0.1°；打印机自己拼的 hitVec 通常偏几度到几十度 |
| `BACKFACE` | 3.0 | 点到了方块**背面**（面法线与视线同向）。raycast 必然先命中朝向自己的那一面，正常人不可能点背面 |
| `BURST` | 3.5 | 1 秒内放置次数超过原版 4-tick 冷却能产生的上限（默认 8 次/秒） |
| `TICK_MULTI` | 4.0 | 同一 tick 内出现两次以上放置包 |
| `CADENCE` | 2.5 | 放置间隔的变异系数（标准差/均值）低于 0.18 且均值 ≤ 400ms——机器节拍 |
| `STATIC` | 1.5 | 玩家连续 20 tick 几乎没动，但每秒放置 ≥ 12 次——原地自动盖楼 |
| `NOSWING` | 3.0 | 放置前 2 tick 内没有收到挥手包。人一定摆手，打印机不摆（26.3 里挥手包是 `ServerboundPunchPacket`，对应 `handlePunch`） |

`SIGHT` 用的是**最近 24 tick 的眼睛位置与视线方向环形缓冲**，取最小夹角。这样即使走-item 包比 move 包晚到一个 tick、或玩家正在移动，也不会误判。移动中会把阈值自动放宽到 `sightLooseAngleDeg`。

`NOSWING` 有全局保险：如果整个进程里一个挥手包都没收到（说明 mixin 没生效、或者前置代理把 animate 包吃了），这条检查自动关闭，绝不会把全服玩家打成外挂。

---

## 计分与处置

每个 flag 有独立权重，同一 flag 400ms 内不重复加分，分数每秒乘以 `decayPerSecond`（默认 0.85）衰减。分级动作：

```
score >= scoreWarn   (6)   → 通知在线 OP
score >= scoreCancel (10)  → 拒绝这次放置 + 给客户端回弹正确方块状态
score >= scoreKick   (18)  → 断开连接（仅 STRICT 模式）
score >= scorePunish (25)  → 执行 punishCommand（仅 STRICT 模式）
```

三种模式：

- `MONITOR` — 只记分、只通知，不动玩家。上线先跑这个，观察一周。
- `CANCEL`（默认）— 超过阈值就拒绝放置，打印机等于空转，人还能玩。
- `STRICT` — 拒绝 + 踢出 + 可选执行 `/ban` 之类命令。

---

## 配置

`config/antiprinter.json`，首次启动自动生成。带注释的默认值：

```json
{
  "mode": "CANCEL",
  "logFlags": true,
  "exemptOperators": false,
  "notifyPlayer": true,
  "warnCooldownMs": 10000,

  "requireBlockItem": true,
  "burstWindowMs": 1000,
  "maxPlacementsPerWindow": 8,
  "flagMultiPlacePerTick": true,

  "sightMaxAngleDeg": 6.0,
  "sightLooseAngleDeg": 11.0,
  "sightMinDistance": 1.2,
  "sightHistoryTicks": 24,

  "cadenceMinSamples": 16,
  "cadenceMaxCv": 0.18,
  "cadenceMaxMeanMs": 400,

  "staticTicks": 20,
  "staticMaxMovePerTick": 0.06,
  "staticMinPlacementsPerSecond": 12,

  "backfaceDot": 0.15,

  "noSwingEnabled": true,
  "noSwingWindowTicks": 2,

  "decayPerSecond": 0.85,
  "scoreWarn": 6.0,
  "scoreCancel": 10.0,
  "scoreKick": 18.0,
  "scorePunish": 25.0,
  "punishCommand": "",
  "scoreCap": 60.0
}
```

改完 `/antiprinter reload` 热加载。

---

## 命令

| 命令 | 作用 |
|---|---|
| `/antiprinter` 或 `/antiprinter status` | 模式、阈值、追踪人数、挥手信号是否生效 |
| `/antiprinter list` | 所有分数 > 0 的玩家，一行一个 |
| `/antiprinter info <player>` | 单个玩家详细数据（分数、节拍 CV、静止 tick 数） |
| `/antiprinter reset <player>` / `reset all` | 清空分数与统计 |
| `/antiprinter mode <MONITOR\|CANCEL\|STRICT>` | 切模式并写回配置 |
| `/antiprinter reload` | 重读配置文件 |

权限等级 2。

---

## 构建

仓库里已经带了编好的 `antiprinter-1.0.0.jar`，直接丢进服务端 `mods/` 就能用（需要 Fabric Loader ≥ 0.20.1、Fabric API 0.169.0+26.3、Java 25）。

自己重新编译：

```bash
gradle build          # JDK 25 必需（26.x 的 class 版本是 69）
```

产物在 `build/libs/antiprinter-1.0.0.jar`。

依赖写在 `gradle.properties`：

```properties
minecraft_version=26.3
loader_version=0.20.1
loom_version=1.19.7
fabric_api_version=0.169.0+26.3
```

> 26.1 起 Minecraft 官方发布的就是未混淆 jar，Fabric 已停掉 Yarn，所以 `build.gradle` 里**不写 `mappings`**，源码里的类名就是 Mojang 官方名（`ServerGamePacketListenerImpl`、`ServerboundUseItemOnPacket`、`BlockHitResult` …）。

---

## 已验证

在 26.3 + Loader 0.20.1 + Fabric API 0.169.0 的纯服务端实机上跑过：

```
[main/INFO]: [Anti-Printer] armed: mode=CANCEL cancelAt=10.0 kickAt=18.0 maxPerSecond=8
[Server thread/INFO]: Done (0.679s)! For help, type "help"
```

Mixin 注入也确认过（`-Dmixin.debug.export=true` 导出的 `ServerGamePacketListenerImpl` 里有）：

```
public void handlePunch(ServerboundPunchPacket);
private void handler$zza000$antiprinter$recordSwing(ServerboundPunchPacket, CallbackInfo);
```

---

## 26.3 踩到的两个坑（写 port 的时候会撞上）

1. **`ServerboundSwingPacket` 没了**，换成了无参 record `ServerboundPunchPacket`，处理方法从 `handleAnimate` 变成 `handlePunch`。
2. **旧的 `hasPermission(2)` 整套没了**，换成 `net.minecraft.server.permissions.PermissionSet`：`source.permissions().hasPermission(Permissions.COMMANDS_MODERATOR)`。`player.displayClientMessage(c, true)` 也改名成 `player.sendOverlayMessage(c)`。

---

## 调参建议

1. **先 `MONITOR` 跑一周**，看 `logFlags` 里正常玩家的最高分。正常基建玩家一般停在 0–3 分（偶然的 `SIGHT` 抖动）。
2. 如果正常玩家频繁触 `SIGHT`：说明服务端 tick 落后或者玩家延迟高，把 `sightHistoryTicks` 提到 40、`sightMaxAngleDeg` 提到 8。
3. 如果打印机漏网（分数涨得慢）：把 `maxPlacementsPerWindow` 降到 6，`cadenceMaxCv` 提到 0.25。
4. 大型红石/世吞玩家建议 `exemptOperators: true`，或者单独给建筑组加权限白名单（改 `exemptOperators` 的判断为权限节点）。

---

## 局限（说实话的部分）

- **`SIGHT` 依赖服务端视角的准确性**。如果服务端装了会改写玩家视角的东西（载具、某些反作弊），夹角会抖。所以它是加权信号不是一票否决。
- **够聪明的打印机可以逐条规避**：按真实 raycast 构造 hitVec、每 tick 只放一次、摆动挥手包。那就变成了完整的行为反作弊问题（`CADENCE` + `STATIC` + 人工复核），这个 mod 只能把门槛抬高，不能数学上封死。
- **`NOSWING` 依赖 mixin 生效**。目标方法是 `ServerGamePacketListenerImpl#handlePunch`。mixin 配置故意写成 `required=false` + `defaultRequire=0`：万一将来版本把这个方法改名，mod 会安静地丢掉这一项检查继续跑，而不是崩服。服务端启动后 `/antiprinter status` 里 `swingLatch=false` 就说明这条没生效。
- 只拦放置，不拦**破坏**（打印机也能拆）。如果需要，`AttackBlockCallback` 里加同一套 `SIGHT` 判定即可。

---

## 目录

```
src/main/java/dev/yg/antiprinter/
├── AntiPrinter.java              入口，注册事件与命令
├── AntiPrinterConfig.java        JSON 配置
├── AntiPrinterCommand.java       /antiprinter
├── PlacementListener.java        UseBlockCallback 总入口
├── PlacementAnalyzer.java        七项检测的数学
├── Enforcement.java              计分、通知、回弹、踢出、处罚
├── ProfileStore.java             每 tick 采样 + 分数衰减
├── PlayerProfile.java            单玩家滚动状态（视线环形缓冲、放置队列）
├── SwingRegistry.java            挥手信号全局保险
├── Flag.java                     信号枚举与权重
└── mixin/ServerGamePacketListenerImplMixin.java   挥手包采集
```
