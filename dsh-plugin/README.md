# Week Plan Plugin for DeepSeek Harness（DSH 周计划助手插件）

DSH 周计划助手插件：把 Java 排期引擎桥接成 DSH 工具，并提供「周计划」会话视图。
包含宿主半（工具注册 + 子进程桥接 + 界面逐条确认）与浏览器半（周历视图 + 失败看板）。

## 架构

```
DSH Agent ── week_plan_generate / propose / replan / validate / commit（工具）
   │
   ├─ ctx.userQuestions.ask()：待确认队列在 DSH 界面逐条 确认/拒绝（无 --auto-confirm）
   │
   └─ java -jar dsh-planner.jar --mode propose|finalize|validate|commit --json-stdout
        └─ Java 引擎（三层校验 / 最多 3 次重试 / 失败归因 / 守恒）
```

- **引擎核心**（校验/重试/归因/守恒）保持 Java 实现，见仓库根目录 `src/`。
- **两阶段流程**：`propose` 生成待确认队列（不写终表）→ 用户逐条拍板 → `finalize` 只把确认项写进 `schedule_final.json`；拒绝项记录在 `decisions.json`，不进入终表。
- **模型建议流程**：模型按 schema 直接产出建议数组 → `week_plan_validate` 返回逐条错误与归因（错误回灌模型，最多重试 3 次）→ `week_plan_commit` 最终校验并写入。
- **增量重排**：改一条任务原文后 `week_plan_replan` 只重跑改动的 `task_id`，已确认排期锁定占用。

## 前置条件

1. **JDK 17+** 在 PATH 上（或设 `DSH_JAVA_BIN` 环境变量指向 java 可执行文件）。
2. **Fat jar 已构建**：在项目根目录运行 `mvn package -DskipTests`，产出 `target/dsh-planner.jar`。
3. **DSH** 已安装（`pnpm install` 完成，`dsh` CLI 可用）。

> 开发与验收基于 **DSH 0.1.1-rc.2**（checkout commit `b150a551`，2026-08-21）；
> 插件自重版本 **0.2.2**。宿主半在服务器启动时加载，改动 `lib/index.js`
> 需重启 `dsh web`；浏览器半 `lib/client.js` 每次请求从磁盘读取，
> **刷新页面即生效**（无需重启）。

## 安装（dsh plugin add）

```sh
# 0. 在仓库根目录构建引擎 fat jar（JDK 17+ 与 Maven 3.6+）
cd .. && mvn package -DskipTests && cd dsh-plugin

# 1. 构建插件产物（lib/index.js 宿主半 + lib/client.js 浏览器半）
pnpm install   # 安装 esbuild（devDependencies）
node build.mjs

# 2. 打包 tarball
pnpm pack   # 产出 dsh-week-plan-0.2.2.tgz

# 3. 安装进 profile（首次会自动初始化 profile 并追加 bundle）
dsh plugin add ./dsh-week-plan-0.2.2.tgz
```

安装到 profile 后，插件默认的 jar 路径解析不到仓库里的 fat jar，
把环境变量 `DSH_PLANNER_JAR` 指向它（Windows PowerShell）：

```powershell
$env:DSH_PLANNER_JAR = "你的项目根目录/target/dsh-planner.jar"
```

（bash 用 `export DSH_PLANNER_JAR=/你的项目根目录/target/dsh-planner.jar`）

`package.json` 声明了 `dsh.bundle.patch`（指向 `cordis.patch.yml`），安装后
`week-plan` 行会进入 profile 的 bundle 列表；行名是**裸包名** `dsh-week-plan`，
`ClientModuleRegistry` 据此扫描 `dsh.client` 声明并服务 `lib/client.js`（周历视图）。

重启 `dsh web` 后生效：

```sh
dsh web
```

在对话中输入类似：

> 帮我排一下这周的计划。任务：1. 周三下午要跟供应商开个电话会 2. 周二中午之前发报价单 …

模型会调用 `week_plan_generate`：引擎生成待确认队列后，**界面会弹出逐条确认**，
你点完「确认/拒绝」后，只有确认的条目进入最终排期。

## 卸载

```sh
dsh plugin remove dsh-week-plan
```

清理集成点清单：

| 位置 | 内容 | 说明 |
| ---- | ---- | ---- |
| profile 的 `package.json` | `dsh.profile.bundles` 中的 `dsh-week-plan` 条目 | `plugin remove` 自动移除 |
| profile 的 `cordis.patch.yml` | 手工追加的 `week-plan` 行（如有） | 删除对应 `- id: week-plan` 块 |
| 系统临时目录 | `%TEMP%/dsh-week-plan/` 状态目录 | 每次会话的排期中间文件，可整体删除 |
| 项目根目录 | `schedule_final.json` / `failures.json` 等 | 引擎产物，按需保留或删除 |

`plugin remove` 会从 profile 卸载插件；运行中的 `dsh web` 需要重启。

## 本地开发（不安装，--patch 加载）

宿主半可以直接按绝对路径挂载（**不含浏览器半**，无周历视图）。
绝对路径是机器相关的，仓库不提交现成的 patch 文件——在你本地
创建一个 `cordis.dev.yml`（内容如下，路径改成你自己的）：

```yaml
- insert:
    - id: week-plan
      name: '/你的路径/DSH/dsh-plugin/lib/index.js'
```

然后：

```sh
dsh web --patch /你的路径/DSH/dsh-plugin/cordis.dev.yml
```

Windows 上必须用正斜杠绝对路径或 `file:///` URL；裸 `<盘符>:\...` 反斜杠路径会被
ESM loader 拒绝（`ERR_UNSUPPORTED_ESM_URL_SCHEME`）。文件路径行不会被
client 扫描，因此只有「安装」方式才带周历视图。

## 环境变量

| 变量 | 默认值 | 说明 |
| ---- | ------ | ---- |
| `DSH_PLANNER_JAR` | `<插件目录>/../target/dsh-planner.jar` | Fat jar 路径 |
| `DSH_JAVA_BIN` | `java` | Java 可执行文件路径 |
| `DSH_WEEK_PLAN_MODEL` | 空（规则引擎） | 全局默认建议来源：`deepseek`（真实 API，需 `DEEPSEEK_API_KEY`）/ `mock`（离线假模型，仍经真实调用入口打点）。每次调用可用工具参数 `model` 覆盖（`auto` = 跟随本变量） |

## 工具一览

### `week_plan_generate`（推荐入口：两阶段 + 界面确认）

| 参数 | 类型 | 必填 | 说明 |
| ---- | ---- | ---- | ---- |
| `tasks_text` | string | 是 | 任务列表文本，每行一条，格式 `N. 描述` |
| `constraints_json` | string | 是 | 约束 JSON：week / daily_work_limit_hours / available_hours |
| `model` | enum | 否 | 建议来源：`auto`（默认，跟随 DSH_WEEK_PLAN_MODEL）/ `rule` / `mock` / `deepseek` |

流程：propose → 每条待确认在界面弹出「确认/拒绝」→ finalize。
输出：`schedule`（仅确认项）、`decisions`、`undecided`、`failures`、`stats`、
`conservation`（不重不漏检查）、`queue`（供周历视图渲染）。

### `week_plan_propose`

只生成待确认队列（`pending` + `failures`），**不写终表**。适合先给用户看一遍
再确认，或让周历视图显示待确认状态。

### `week_plan_replan`（增量重排）

| 参数 | 类型 | 必填 | 说明 |
| ---- | ---- | ---- | ---- |
| `tasks_text` | string | 是 | 修改后的任务列表全文 |
| `constraints_json` | string | 是 | 约束 JSON |
| `only_task_ids` | number[] | 否 | 显式指定重跑的任务编号；不传则自动对比上次快照找出改动的任务 |
| `model` | enum | 否 | 建议来源：`auto` / `rule` / `mock` / `deepseek`（同上） |

只重跑改动的任务；已确认条目锁定占用（重叠/日工时检查会把它们算进去）；
其他任务保持原有决定。输出含 `rerun_task_ids`。

### `week_plan_validate`（模型建议校验，错误回灌）

| 参数 | 类型 | 必填 | 说明 |
| ---- | ---- | ---- | ---- |
| `tasks_text` | string | 是 | 任务原文（失败归因的 evidence 来源） |
| `constraints_json` | string | 是 | 约束 JSON |
| `suggestions` | object[] | 是 | 模型按 schema 产出的建议数组 |

输出 `ok`、逐条 `errors`（task_id / attribution / evidence / messages）、
`global_errors`。evidence 即任务原文，与 failures.json 同口径。
模型根据错误修正建议后重试，最多 3 次，然后 `week_plan_commit`。

### `week_plan_commit`（模型建议提交）

| 参数 | 类型 | 必填 | 说明 |
| ---- | ---- | ---- | ---- |
| `tasks_text` | string | 是 | 任务原文 |
| `constraints_json` | string | 是 | 约束 JSON |
| `suggestions` | object[] | 是 | 最终建议数组 |
| `decisions` | object[] | 是 | 用户的逐条决定（task_id + confirmed/rejected） |

引擎对每条建议**再校验一遍**（不信任调用方），仅把用户确认且校验通过的写进
`schedule_final.json`；拒绝项进 `decisions.json`；校验失败或漏给建议的任务进
`failures.json`（带归因）。输出守恒检查。

## 状态文件

每次会话在 `%TEMP%/dsh-week-plan/<agent-id>/` 下维护：

| 文件 | 说明 |
| ---- | ---- |
| `data/tasks.txt` / `data/constraints.json` | 工具传入的输入副本 |
| `pending.json` | propose 的待确认队列 |
| `decisions.json` | 用户的逐条决定 |
| `schedule_final.json` | 终表（仅 confirmed） |
| `failures.json` | 失败任务 + 归因 |
| `tasks_snapshot.json` | 任务原文快照（增量重排 diff 用） |

## 浏览器半：周计划视图

安装模式（裸包名行）下，会话右上角会出现「周计划」标签页：

- **周历视图**：7 列按天展示已确认 / 待确认 / 已拒绝条目（含起止时间与任务名称）；
- **失败看板**：列出 failures.json 条目及归因（model_error / input_problem /
  rule_too_strict），并展示**输入原文证据**（evidence）；
- **运行日志**：本次处理的 retry / decision / incremental / summary 事件；
- **副标题**：`已确认 N 条 · 拒绝 N 条 · 失败 N 条 · 引擎调用 X 次
  · 仅重跑 1,2`——`X` 即验收口径的"总调用次数"。

数据来自工具结果的 `presentationMeta`（随会话日志持久化），刷新页面后仍可
从日志重放，无需重新运行引擎。

## 运行日志与调用次数（验收埋点）

引擎在三个关键节点打日志，**stderr（DSH 服务端控制台）与引擎 JSON 结果
`run_log` 数组双通道同源输出**；宿主半 `src/jar.ts` 把子进程 stderr
逐行转发到服务端控制台（`[dsh-week-plan]` 前缀）：

| 节点 | 控制台/日志行示例 | run_log.point |
| ---- | ---------------- | ------------- |
| 真实模型调用 | `[LLM CALL] task_id=4 \| phase=suggest \| call_no=1 \| incremental=true \| ts=2026-08-25T08:49:04+08:00`（真实调用入口打点，含 incremental 标记与时间戳；规则模式无此行） | `llm_call` |
| 校验（引擎侧，非模型事件） | `[VALIDATE] task_id=4` | `validate` |
| 用户确认/拒绝 | `[CONFIRM] task_id=4` + `decision: task=9 action=confirmed decided_at=…` | `decision` |
| 校验失败触发重试 | `retry: task=4 attempt=2 reason=…` | `retry` |
| 单条增量重跑 | `incremental: 增量重排，当前仅重跑 1 条 ([9])，总调用次数: 2` | `incremental` |
| 处理结束 | `summary: accepted=9 failed=3 total_calls=15` | `summary` |

每次 propose 结束还打印「模型调用统计 / 增量重排 / 增量检查 / 增量重跑验收」四个
验收块（`==========` 分隔，按 task_id 列出真实模型调用次数，含修改前/后任务原文与
增量验收 PASS/FAIL 判定）；对应 JSON 为 `stats.llm_total_calls`、
`stats.request_calls`（本次请求）、`stats.cumulative_calls`（全局累计）、
`stats.llm_calls_by_task`、`stats.others_calls`、`stats.others_schedule_unchanged`
与 `stats.task_text_changes`，最终消息（`renderFinalizeResult`）同步渲染
「── 模型调用统计 ── / ── 增量检查 ── / ── 增量重跑验收 ──」。

`total_calls` 口径：每个任务第 1 次建议处理计 1 次，每触发一次重试再计 1 次。
全量 12 条 ≥ 12；只改 1 条时 = 1 + 该条重试次数——"增量是不是真增量"
以这个数字为准，界面副标题直接展示。

## 构建

```sh
pnpm install   # esbuild 来自 devDependencies，独立于 DSH checkout
node build.mjs
```

- `lib/index.js`：宿主半（ESM，`@deepseek-ai/*` 全部 external，运行时从
  profile 解析）。
- `lib/client.js`：浏览器半（CJS 闭包工厂，调用
  `window.__ModuleLoader__.load({ id, factory })`；react / cordis / runtime /
  slots / primitives 由 shell 基线注入）。

构建脚本默认通过本地 `esbuild` JavaScript API 解析平台二进制；可用
`DSH_ESBUILD_BIN` 覆盖为指定原生二进制，或用 `DSH_ESBUILD` 指定 npm 包路径。
没有 esbuild 时先 `pnpm install`。

## 已知限制

- 未决定（未确认也未拒绝）的条目会留在待确认队列，不进终表；会话结束后
  状态目录保留在临时目录，重启 DSH 后需重新 propose。
- 规则引擎（`TaskConstraintService`）按任务编号登记业务规则；模型建议流程
  中的规则提取由模型完成（`week_plan_validate` 负责校验）。
- 完整"已知缺陷清单"（哪里漏、什么输入会坏、为什么没修）见仓库根目录
  `KNOWN_ISSUES.md`；学习路径记录见 `LEARNING_PATH.md`。
- 周历视图只读展示；确认/拒绝操作走对话中的逐条确认问题，不在视图内完成。
- 浏览器半需「安装模式」（裸包名行）才生效；`--patch` 文件路径行只有宿主工具。
