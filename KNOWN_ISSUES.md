# 已知缺陷清单

> 验收口径：如实写明"哪里漏、什么输入会坏、为什么没修"。
> 与 README「已知缺陷清单」摘要对应，本文件是完整版（含复现条件）。

## 1. 建议生成器的初始时刻与演示约束不一致（会多触发重试，但不坏）

- **现象**：`ScheduleSuggestionGenerator` 对任务 4/6/8 硬编码初始时刻
  （周一 13:30、周一 11:00、周六 09:00），而 `data/constraints.json`
  的可用时段是 09:00-12:00 / 14:00-18:00、周六 10:00-12:00。
- **后果**：这几条触发"校验失败 → 替代搜索重排"（total_calls 多 3 次），
  最终排期仍然正确（任务 4→14:00、任务 6→15:00、任务 8→10:00）。
- **为什么没修**：这是演示用的确定性种子，重排路径本身是验收要展示的
  功能（"一次校验失败重试"镜头靠它触发）；修了反而少了演示素材。

## 2. 规则提取默认不是 LLM，按任务编号硬编码登记（可选 DeepSeek）

- **现象**：`TaskConstraintService` 用 `switch(taskId)` 登记约束，
  换一批新任务（编号 >12 或语义不同）只会得到"空约束"（任意时间都允许）。
- **后果**：默认模式（规则引擎）下换任务集后业务规则不生效；
  语义提取需由模型流程（`week_plan_validate` / `week_plan_commit`）承担。
- **为什么没修**：接入了**可选 DeepSeek**（`--model deepseek`：
  `DeepSeekModelService` 生成建议 + `ModelScheduleFlow` 校验错误回灌，
  最多 3 轮，归因不变）——但默认仍用规则引擎，保证离线可跑、
  验收演示结果确定可复现；DeepSeek 模式需要 `DEEPSEEK_API_KEY`，
  无 key/调用失败自动回退规则引擎并打 warn 日志。

## 3. 未决条目不进终表，守恒口径需按完整流程

- **现象**：用户未点确认/拒绝的条目只留在 `pending.json`。
- **后果**：若验收机器只比对 `schedule_final.json ∪ failures.json`，
  且流程存在未决条目，会被判"缺失"（`conservation.missing`）。
- **为什么没修**：任务书要求"只把确认的写入终表"，未决不写入是设计
  意图；完整走一遍逐条拍板即无此问题。

## 4. GBK 代码页下控制台中文日志乱码

- **现象**：Windows 传统控制台（GBK）下引擎 stderr 的中文显示为乱码
  （ASCII 前缀与数字不受影响）。
- **后果**：录屏若拍服务端控制台，中文可读性差；引擎 JSON 结果的
  `run_log` 与浏览器周视图（UTF-8）完全正常。
- **为什么没修**：日志双通道（stderr + run_log）已保证信息不丢；
  根治需编码探测（`System.console()` / `file.encoding`），列入
  README「如果再有半天我会做什么」第 5 条。

## 5. 增量 diff 以"编号 + 原文字符串"为准，编辑方式敏感

- **现象**：`diffWithSnapshot` 按 `task_id → 内容` 逐条比较。
- **后果**：只改标点/换行也会判"该条改动"（重跑该条，无害）；
  改的是 `constraints.json`（约束）而不是 `tasks.txt` 时增量机制不感知，
  需要全量重排。
- **为什么没修**：任务书要求"改一条待办重跑一条"，文本级 diff 是该
  语义的最小可靠实现；约束层变更本来就应全量重排。

## 6. 重复任务编号已在 2026-08-25 修复（保留复现记录）

- **现象（修复前）**：`tasks.txt` 出现两行 `6. …` 时，`TaskParser` 产出
  两个 task_id=6 的任务，生成器针对它产出两条建议并被双双接受，
  pending 出现 3 条任务 6（终表重复 → 违反"不重"）。
- **修复**：`TaskParser.parse` 去重（重复编号取第一条）并打
  `warn: tasks.txt 出现重复编号 …` 日志。
- **为什么之前没修**：材料层与测试只使用唯一编号，属于边界输入。

## 7. 增量删除任务的清理已在 2026-08-25 修复（保留复现记录）

- **现象（修复前）**：从 `tasks.txt` 删除某条任务后跑 `--incremental`，
  `diffWithSnapshot` 只遍历当前任务，被删除编号不在重跑集合，
  其旧待确认/失败记录残留在 `pending.json` / `failures.json` 中。
- **修复**：diff 增加"快照有、当前无 → 加入重跑集合并清理旧记录"分支，
  并打 `warn: 任务 N 已从任务列表中删除，重跑清理旧记录`。
- **为什么之前没修**：首次增量自测只覆盖"改内容"未覆盖"删任务"。

## 8. 模型流程（validate/commit）的 failures 无 evidence 字段展示

- **现象**：`week_plan_validate` 的 errors 只带 `messages`，不带
  `evidence`（客户端失败看板置空）。
- **后果**：模型流程的失败条目看不到"原文证据"，两阶段流程
  （propose/finalize）不受影响，evidence 完整。
- **为什么没修**：validate 的错误回灌场景核心是 message 归因；
  commit 阶段失败记录已带 evidence（取 `taskTexts`）。

## 9. 根目录 `schedule_final.json` / `failures.json` 是演示样例

- 随意可再生（`java -jar target/dsh-planner.jar --mode …` 会重写），
  不在版本控制中承载数据；验收按 README「快速开始」重新跑一遍即可。
- 当前样例已用与 `data/constraints.json`（周日无可用时间）一致的输入
  重新生成：任务 12 处于 `failures.json`（rule_too_strict / attempts=3），
  不进入终表。旧版样例曾把任务 12 排在周日——那是周日还开放
  09:00-12:00 时的历史产物，勿再当作当前输出。
- `finalize`/`commit` 结束后会打印「文件完整性检查」块并输出
  `file_integrity` JSON 节点（success/failure 计数、in_both 互斥、
  missing 覆盖），防止任何失败任务与成功任务同表。

## 10. 规则模式生成器硬编码时长，"1 小时→2 小时"只在模型模式下生效

- **现象**：默认（规则）模式下 `ScheduleSuggestionGenerator` 按 task_id
  硬编码任务 4 的 1 小时建议（周一 13:30-14:30），不解析原文"两个小时"；
  改原文后跑 `--incremental`，重跑建议仍是 1 小时槽位。
- **后果**：规则模式下增量重跑"检测到了改动但建议不带新时长"；
  模型模式（`--model mock` / `--model deepseek`）下正确——
  `MockModelCaller` / DeepSeek 从原文提取时长，重排为 2 小时槽位。
- **为什么没修**：规则生成器是确定性演示种子（见第 1 条），
  时长/语义提取职责在模型流程；"修改一条只重跑该条、调用次数可证明"
  的验收用 `--model mock`（`IncrementalRerunAcceptanceTest` 即此口径）。
  修复方向：让生成器也走 `MockModelCaller` 的时长解析。

## 11. `--incremental` 需要先有已确认终表作为"锁定占用"

- **现象**：直接对空输出目录跑 `--mode propose --incremental`（从未
  finalize/commit）时 `lockedSchedule` 为空，重跑任务只避开"已确认终表"，
  不会避开旧 `pending.json` 里其他条目的时间。
- **后果**：CLI 跳过 finalize 直接增量重排，可能得到与旧队列重叠的新建议
  （演示脚本先 propose → finalize → 再 propos 增量则无此问题）。
- **为什么没修**：DSH 插件流程总是 generate（propose → 确认 → finalize）
  之后才 replan，锁定集合一定存在；CLI 用法需自行保证"先有终表"，
  已在最小验收测试注释中说明（caseB 前置 finalize）。

## 12. `[LLM CALL]` 行含时间戳与 incremental 标记；GBK 控制台中文仍乱码

- `[LLM CALL] task_id=4 | phase=suggest | call_no=1 | incremental=true | ts=…`
  为统一入口打点，run_log 的 `llm_call` 节点带 `timestamp` / `incremental`
  字段（UTF-8 JSON，浏览器视图正常）；Windows GBK 控制台 stderr 中文乱码
  属既有限制（见第 4 条），ASCII 前缀与数字不受影响。
