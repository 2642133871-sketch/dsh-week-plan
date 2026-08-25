# DSH 周计划助手

这是一个面向 DeepSeek Harness（DSH）的周计划插件交付包。项目由两部分组成：

- `src/`：Java 排期引擎，负责任务解析、时间约束校验、冲突检测、失败归因、重试、增量重排和结果输出。
- `dsh-plugin/`：DSH 插件，负责注册工具、调用 Java 引擎，并提供浏览器端周历视图、失败看板和运行日志展示。

仓库还保留 `web/` 静态演示页，可以在没有 DSH 宿主时查看和导入排期结果。它不是插件运行时的必需依赖。

## 适用场景

插件适合把自然语言待办转换成一周排期建议，再由使用者逐条确认。核心流程是：

1. `propose` 生成待确认队列，不直接写入最终排期。
2. DSH 通过用户确认流程逐条收集 `confirmed` 或 `rejected`。
3. `finalize` 只把确认项写入 `schedule_final.json`，拒绝项写入 `decisions.json`。
4. 无法满足约束的任务写入 `failures.json`，并记录 `model_error`、`input_problem` 或 `rule_too_strict` 归因。
5. 修改单条任务时，可以使用 `replan` 只重跑发生变化的任务。

插件提供以下工具：

- `week_plan_generate`：推荐入口，完成“生成建议 + 逐条确认 + 写入结果”。
- `week_plan_propose`：只生成待确认队列。
- `week_plan_replan`：对修改后的任务进行增量重排。
- `week_plan_validate`：校验模型生成的排期建议。
- `week_plan_commit`：再次校验并提交用户已经确认的建议。

## 环境要求

### 本地构建环境

- Windows、Linux 或 macOS。
- JDK 17 或更高版本。项目在 JDK 21 上开发和验证过。
- Maven 3.6 或更高版本。
- Node.js 20 或更高版本。插件的构建目标为 Node.js 20。
- pnpm 11.19.0。仓库的 `pnpm-lock.yaml` 与 `pnpm-workspace.yaml` 使用 pnpm 11 的锁文件和构建脚本安全策略；请使用 pnpm 11（`>=11.19.0 <12`）。
- 网络可以访问 Maven Central 和 npm registry，用于首次下载依赖。

### 运行时环境

- 运行 Java 引擎需要 JDK/JRE 17+。
- 运行 DSH 插件需要已安装并可启动的 DSH 宿主环境。
- DSH 宿主需要能够解析 `dsh-plugin/package.json` 中声明的 `@deepseek-ai/*` peer dependencies。
- 本次开发和插件接口验证按 DSH `0.1.1-rc.2` 的宿主结构进行。DSH 本身不是本仓库的源码依赖，不会随本仓库一起安装。
- 使用 `deepseek` 模型模式时，需要使用者自行在运行环境中设置 `DEEPSEEK_API_KEY`。仓库不包含任何密钥。

项目提供 `data/tasks.txt`、`data/constraints.json` 和 `data/schedule_schema.json` 作为中性示例输入。真实业务数据应在运行时通过 DSH 工具参数或使用者自己的文件传入，不要提交到 Git。

## 快速开始：构建 Java 引擎

以下命令均从仓库根目录执行。

```powershell
# 安装并检查 Maven 后执行
mvn test
mvn package -DskipTests
```

成功后会生成：

```text
target/dsh-planner.jar
```

Windows 用户也可以运行：

```bat
run.bat
```

`run.bat` 会把脚本所在目录作为项目根目录；如果 `target/dsh-planner.jar` 不存在，它会先执行 `mvn -q package -DskipTests`。它不依赖某台开发电脑的绝对路径。

### 直接运行 Java 引擎

默认模式从 `data/` 读取输入，并在当前目录写入结果：

```powershell
java -Dfile.encoding=UTF-8 -jar target/dsh-planner.jar
```

插件使用的无交互 JSON 模式示例：

```powershell
java -Dfile.encoding=UTF-8 -jar target/dsh-planner.jar `
  --mode propose `
  --input-dir data `
  --output-dir target/example-run `
  --json-stdout `
  --quiet
```

可用模式包括 `propose`、`finalize`、`validate` 和 `commit`。完整参数定义以 `src/main/java/com/dsh/planner/cli/CliOptions.java` 和各 CLI runner 为准。

## 构建和安装插件

进入插件目录：

```powershell
cd dsh-plugin
pnpm install
pnpm build
```

构建会生成两个插件运行文件：

- `dsh-plugin/lib/index.js`：DSH 宿主侧工具注册和 Java 子进程桥接。
- `dsh-plugin/lib/client.js`：浏览器侧周历视图和失败看板。

插件构建脚本默认通过 `dsh-plugin` 自己的 `devDependencies.esbuild` JavaScript API 解析对应平台二进制，不会要求旁边存在 `dsh-project`。如需覆盖构建器，可使用：

```powershell
$env:DSH_ESBUILD_BIN = '你的 esbuild 可执行文件路径'
# 或
$env:DSH_ESBUILD = '你的 esbuild npm 包或入口路径'
```

`pnpm-workspace.yaml` 设置了 `autoInstallPeers: false`。这是因为
`@deepseek-ai/*` 是由 DSH 宿主在运行时提供的 peer dependencies，不是插件构建所需的开发依赖；关闭自动安装可避免公共 npm registry 解析私有或宿主专用包时阻断 `esbuild` 安装。
同一文件还只允许 `esbuild` 执行安装脚本，这是 pnpm 11 的默认构建脚本安全策略所要求的最小授权。

打包并安装到 DSH profile：

```powershell
pnpm pack
dsh plugin add .\dsh-week-plan-0.2.2.tgz
dsh web
```

`pnpm pack` 生成的 `.tgz` 只是本地安装介质，属于可再生成文件，不应提交到 Git。

### Java 引擎路径

插件未安装到 profile 时，默认会从插件源码位置解析：

```text
<仓库根目录>/target/dsh-planner.jar
```

如果插件安装到独立的 DSH profile，建议显式设置：

```powershell
$env:DSH_PLANNER_JAR = '你的项目根目录/target/dsh-planner.jar'
```

Java 可执行文件默认使用 PATH 中的 `java`。如果 Java 不在 PATH，可设置：

```powershell
$env:DSH_JAVA_BIN = '你的 JDK/bin/java 可执行文件'
```

路径示例中的盘符和用户名只是格式示例，不应照抄，也不应提交到仓库。

### 建议来源和密钥

默认使用确定性的规则建议，不需要外部 API。可以通过工具参数或环境变量切换：

```powershell
$env:DSH_WEEK_PLAN_MODEL = 'rule'      # 离线规则模式
$env:DSH_WEEK_PLAN_MODEL = 'mock'      # 离线确定性 mock 模式
$env:DSH_WEEK_PLAN_MODEL = 'deepseek'  # 真实 DeepSeek API
$env:DEEPSEEK_API_KEY = '由使用者在本机设置的密钥'
```

不要把真实 `DEEPSEEK_API_KEY` 写进命令历史以外的项目文件、README、`.env` 或 Git。若使用 `deepseek` 模式，还应按外部服务要求配置网络和模型参数。

## 静态演示页

`web/` 不依赖 Java、Node.js 或 DSH，可以直接用 Google Chrome 打开：

```text
web/index.html
```

演示页默认加载内置示例数据，也可以点击“导入 JSON”导入 `schedule_final.json`、`failures.json` 或 `decisions.json`。导出的结果会下载到浏览器默认下载目录，不会自动修改仓库文件。

## 目录结构

```text
.
├─ data/                         示例输入和排期 schema
├─ src/main/java/                Java 排期引擎源码
├─ src/test/java/                Java 单元测试和流程验收测试
├─ dsh-plugin/
│  ├─ src/                       插件 TypeScript 源码
│  ├─ lib/                       已构建的插件运行文件
│  ├─ build.mjs                  插件双面构建脚本
│  ├─ package.json               插件元数据和依赖声明
│  └─ cordis.patch.yml            安装时使用的 bundle patch
├─ web/                          独立静态排期演示
├─ pom.xml                       Maven 构建和测试配置
├─ run.bat                       Windows 交互式启动入口
└─ README.md                     本文档
```

`dsh-project/` 和 `dsh-handbook/` 仍可能存在于客户交付总目录中，但它们是已有远程历史的独立上游仓库，不属于本 Git 仓库。它们的源码、Git 历史和 `.git` 目录不会被本仓库提交。

## 配置和外部资源

插件运行至少需要：

1. 已构建的 `target/dsh-planner.jar`。
2. 可执行的 `java`，或 `DSH_JAVA_BIN`。
3. 已安装的 DSH 宿主及其 `@deepseek-ai/*` 运行时依赖。
4. 使用真实模型时的 `DEEPSEEK_API_KEY`。

不需要把 DOCX、录屏、证明图片、客户原始 JSON 或其他交付背景材料复制到本仓库。当前 Java 引擎和插件源码没有运行时引用这些总目录外材料。

## 验证命令

维护者在修改后建议按以下顺序验证：

```powershell
# Java
mvn test
mvn package -DskipTests

# 插件
cd dsh-plugin
pnpm install
pnpm build
pnpm pack --dry-run
```

`mvn test` 覆盖 Java 单元测试、CLI 流程、增量重排和模型 mock 流程；`mvn package -DskipTests` 覆盖 fat jar 构建；`pnpm build` 覆盖宿主侧和浏览器侧插件打包；`pnpm pack --dry-run` 只检查发布文件清单，不会创建正式归档。

当前交付整理期间，JDK 21、Node.js 22.23.1 和 pnpm 11.19.0 已被识别；由于本机 PATH 中没有 Maven，Maven 测试和打包需在安装 Maven 后重新执行。DSH 宿主加载、真实 DeepSeek API 调用和跨平台 Linux/macOS 运行尚未在本机验证。

## 已知限制

- 规则模式的部分演示任务按任务编号提供确定性约束，换成完全不同的任务集时，应使用 `mock` 或 `deepseek` 模型流程，或补充规则实现。
- 未决任务只保留在待确认队列，不会写入最终排期。
- 浏览器周历视图是只读展示，确认和拒绝仍通过 DSH 对话中的用户确认流程完成。
- Windows 传统控制台的中文 stderr 可能受当前代码页影响；JSON 结果和浏览器视图使用 UTF-8。
- `--incremental` 依赖已有确认终表来锁定已占用时间；首次运行应先完成一次生成和确认。
- 更完整的限制和复现条件见 `KNOWN_ISSUES.md`。其中的内容是代码核对记录，不替代运行验证。

## 许可证

`dsh-plugin/package.json` 为插件包声明了 `MIT`，但客户提供的交付根目录没有包含覆盖 Java 引擎和整个仓库的顶层 `LICENSE` 文件。本仓库不擅自补充、变更或推断许可证；在公开发布、再分发或用于商业场景前，应由权利人确认整体许可证和第三方依赖的合规要求。

## 不应提交的内容

`.gitignore` 已排除以下本地生成或外部内容：

- `target/`、`_planner_jar/`、`.class`、构建过程日志和测试输出；
- 仓库根目录运行结果 JSON：`pending.json`、`decisions.json`、`schedule_final.json`、`failures.json`、`tasks_snapshot.json`；
- 日志、`.tgz` 发布归档、本地依赖、测试覆盖、缓存和可再生成的 `dist/` 目录；
- `.idea/`、`.vscode/`、`.env`、`keys/`、`secrets/`、SSH 默认私钥名、私钥、证书、证书库、密码库、`credentials*.json`、`credentials*.yaml`、`credentials*.yml` 和其他本地配置；
- 总目录中的 `dsh-project/`、`dsh-handbook/` 两个独立 Git 仓库。

提交前请再次运行：

```powershell
git status --short
git check-ignore -v target dsh-project dsh-handbook dsh-plugin/*.log dsh-plugin/*.tgz
```

`.gitignore` 只能降低误提交风险，不能代替提交前检查。当前只明确排除已识别的 `dsh-project/` 和 `dsh-handbook/`；如果后续出现新的嵌套仓库或第三方源码目录，必须先判断其是否为项目运行所需内容，再决定提交或新增忽略规则。如果扫描到 API key、Token、Cookie、私钥、证书、密码、生产连接串或客户个人信息，应先停止提交，把文件移出上传范围并进行脱敏；不要把真实值复制到 issue、README 或聊天记录。
