/* ============================================================
   DSH 周计划助手 - 可视化页面逻辑
   ------------------------------------------------------------
   模块目录（IIFE 内，无 ES Modules，兼容 file:// 协议）：
   1. 常量与内置演示数据
   2. 页面状态 state
   3. 数据构建（纯函数）
   4. 渲染（统计 / 周历 / 任务列表 / 失败看板）
   5. 模态框（详情 / 二次确认）
   6. 交互（确认 / 拒绝 / 筛选 / 导入 / 导出）
   7. 工具函数
   8. 事件绑定与初始化
   ============================================================ */

(function () {
  'use strict';


  /* ============================================================
     1. 常量与内置演示数据
     ============================================================ */

  /* ---- 本周范围（周一 ~ 周日） ---- */
  var WEEK_DATES = [
    '2026-08-24', '2026-08-25', '2026-08-26',
    '2026-08-27', '2026-08-28', '2026-08-29', '2026-08-30'
  ];

  var WEEKDAY_NAMES = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];

  /* ---- 归因元数据（与任务书 failures.json 规格一致） ---- */
  var ATTRIBUTION_META = {
    model_error: {
      label: '模型错误',
      desc: '建议生成器产出的建议不符合基础格式要求'
    },
    input_problem: {
      label: '输入问题',
      desc: '任务描述信息不足或时间约束自相矛盾，重试无意义'
    },
    rule_too_strict: {
      label: '规则过严',
      desc: '可用时段与约束联合作用下不存在合法槽位'
    }
  };

  var ATTRIBUTION_ORDER = ['input_problem', 'rule_too_strict', 'model_error'];

  /* ---- 状态元数据 ---- */
  var STATUS_META = {
    confirmed: { label: '已确认' },
    rejected:  { label: '已拒绝' },
    failed:    { label: '排期失败' }
  };

  /* ---- 优先级 → CSS 类名映射 ---- */
  var PRIORITY_CLASS = { '高': 'p-high', '中': 'p-mid', '低': 'p-low' };

  /* ---- 内置演示数据：12 条待办原文（tasks.txt） ---- */
  var DEMO_TASK_TEXTS = {
    1:  '周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。',
    2:  '给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。',
    3:  '周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写。',
    4:  '这周想去一次健身,一个小时,最好安排在工作日午休之后精神好的时候。',
    5:  '要学习一个新框架的文档,得留三个小时,尽量放在上午头脑清醒的时候,周四之前得学完。',
    6:  '帮同事看一份合同,半个小时就够,他说周一之内给他就行。',
    7:  '补交上个季度的报销,财务说周五之前都收,填单子大概四十五分钟。',
    8:  '周六上午想把书房整理一下,两个小时左右。',
    9:  '抽空学下英语。',
    10: '妈妈生日快到了,记得准备一下。',
    11: '项目方案周三必须交,但是素材周四才能拿到,拿到素材之后还得花三个小时整理进方案。',
    12: '周日上午安排三个小时做大扫除,就周日,其他时间没空。'
  };

  /* ---- 内置演示数据：schedule_final.json 原样拷贝（8 条已确认，与最新引擎输出一致；任务 12 失败不入终表） ---- */
  var DEMO_SCHEDULE =
[
    {
        "task_id":  5,
        "date":  "2026-08-24",
        "start_time":  "09:00",
        "end_time":  "12:00",
        "priority":  "高",
        "reason":  "根据任务描述生成初始排期：要学习一个新框架的文档,得留三个小时,尽量放在上午头脑清醒的时候,周四之前得学完。；初始安排为 2026-08-24 09:00-12:00。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  4,
        "date":  "2026-08-24",
        "start_time":  "14:00",
        "end_time":  "15:00",
        "priority":  "中",
        "reason":  "原计划为 2026-08-24 13:30-14:30，由于原时间不可用，已重新安排至 2026-08-24 14:00-15:00。原任务原因：根据任务描述生成初始排期：这周想去一次健身,一个小时,最好安排在工作日午休之后精神好的时候。；初始安排为 2026-08-24 13:30-14:30。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  6,
        "date":  "2026-08-24",
        "start_time":  "15:00",
        "end_time":  "15:30",
        "priority":  "中",
        "reason":  "原计划为 2026-08-24 11:00-11:30，由于原时间不可用，已重新安排至 2026-08-24 15:00-15:30。原任务原因：根据任务描述生成初始排期：帮同事看一份合同,半个小时就够,他说周一之内给他就行。；初始安排为 2026-08-24 11:00-11:30。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  2,
        "date":  "2026-08-25",
        "start_time":  "09:00",
        "end_time":  "11:00",
        "priority":  "高",
        "reason":  "根据任务描述生成初始排期：给客户的报价单必须周二中午之前发出去,做完大概要两个小时,我想一口气做完不被打断。；初始安排为 2026-08-25 09:00-11:00。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  1,
        "date":  "2026-08-26",
        "start_time":  "15:00",
        "end_time":  "16:30",
        "priority":  "高",
        "reason":  "根据任务描述生成初始排期：周三下午要跟供应商开个电话会,大概一个半小时,对方说最好三点开始。；初始安排为 2026-08-26 15:00-16:30。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  7,
        "date":  "2026-08-27",
        "start_time":  "14:00",
        "end_time":  "14:45",
        "priority":  "中",
        "reason":  "根据任务描述生成初始排期：补交上个季度的报销,财务说周五之前都收,填单子大概四十五分钟。；初始安排为 2026-08-27 14:00-14:45。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  3,
        "date":  "2026-08-28",
        "start_time":  "15:00",
        "end_time":  "16:00",
        "priority":  "高",
        "reason":  "根据任务描述生成初始排期：周报每周五下班前要交,写周报大概一个小时,别安排太早,周五下午写才有内容可写。；初始安排为 2026-08-28 15:00-16:00。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    },
    {
        "task_id":  8,
        "date":  "2026-08-29",
        "start_time":  "10:00",
        "end_time":  "12:00",
        "priority":  "低",
        "reason":  "原计划为 2026-08-29 09:00-11:00，由于原时间不可用，已重新安排至 2026-08-29 10:00-12:00。原任务原因：根据任务描述生成初始排期：周六上午想把书房整理一下,两个小时左右。；初始安排为 2026-08-29 09:00-11:00。",
        "status":  "confirmed",
        "decided_at":  "2026-08-26T15:00:00+08:00"
    }
]
;

  /* ---- 内置演示数据：failures.json 原样拷贝（4 条：9/10/11 输入问题，12 规则过严） ---- */
  var DEMO_FAILURES =
[
    {
        "task_id":  9,
        "attempts":  0,
        "attribution":  "input_problem",
        "evidence":  "抽空学下英语,大概一个小时。",
        "last_error":  "任务描述缺少明确的日期、时间或时长信息，无法生成可靠的具体排期。"
    },
    {
        "task_id":  10,
        "attempts":  0,
        "attribution":  "input_problem",
        "evidence":  "妈妈生日快到了,记得准备一下,大概一个小时。",
        "last_error":  "任务描述缺少明确的日期、时间或时长信息，无法生成可靠的具体排期。"
    },
    {
        "task_id":  11,
        "attempts":  0,
        "attribution":  "input_problem",
        "evidence":  "项目方案素材周四才能拿到,拿到素材之后还得花三个小时整理进方案,周五下班前完成。",
        "last_error":  "任务的最早可执行日期 2026-08-27 晚于最晚可执行日期 2026-08-26，时间约束互相矛盾。"
    },
    {
        "task_id":  12,
        "attempts":  3,
        "attribution":  "rule_too_strict",
        "evidence":  "周日上午安排三个小时做大扫除,就周日,其他时间没空。",
        "last_error":  "当天没有可用时间：sunday; 原计划无法加入最终排期，并且在当前周时间约束和可用时间范围内没有找到合法的替代时间（任务要求固定周日、仅上午、需连续 180 分钟；当前周内不存在同时满足这些条件的合法时间段）。"
    }
]
;

  /* ---- 导入校验用的正则 ---- */
  var DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
  var TIME_PATTERN = /^\d{2}:\d{2}$/;


  /* ============================================================
     2. 页面状态
     ============================================================ */

  var state = {
    source: 'demo',      /* 'demo' | 'imported' */
    tasks: [],           /* UnifiedTask[] */
    taskTexts: {},       /* taskId -> 原文（演示模式内置，导入模式为空） */
    filter: {
      status: 'all',     /* all | confirmed | rejected | failed */
      priority: 'all'    /* all | 高 | 中 | 低 */
    },
    dirty: false         /* 页面上改过状态且尚未导出 */
  };


  /* ============================================================
     3. 数据构建（纯函数）
     ============================================================ */

  /**
   * 将 schedule_final / failures / decisions 三路数据合并为统一任务视图。
   *
   * decisions.json 中的 rejected 条目没有时间信息（两阶段流程下
   * 拒绝项不进终表），生成只读的「已拒绝」行，时间为「—」。
   *
   * @param {Array}  schedule   schedule_final.json 数组
   * @param {Array}  failures   failures.json 数组
   * @param {Array}  decisions  decisions.json 数组（可选）
   * @param {Object} taskTexts  taskId -> 待办原文（可为空对象）
   * @returns {Array} UnifiedTask[]
   */
  function buildUnifiedTasks(schedule, failures, decisions, taskTexts) {

    var tasks = [];
    var seenIds = {};
    var duplicated = [];

    /* ---- 排期条目 ---- */
    schedule.forEach(function (item) {

      if (seenIds[item.task_id]) {
        duplicated.push(item.task_id);
        return;
      }
      seenIds[item.task_id] = true;

      tasks.push({
        taskId: item.task_id,
        rawText: taskTexts[item.task_id] || '',
        kind: 'scheduled',

        date: item.date,
        startTime: item.start_time,
        endTime: item.end_time,
        priority: item.priority || '中',
        reason: item.reason || '',
        status: item.status,
        decidedAt: item.decided_at || '',

        weekdayIndex: getWeekdayIndex(item.date),
        durationText: calcDurationText(item.start_time, item.end_time),
        uiStatus: item.status
      });
    });

    /* ---- 决定中的拒绝条目（不进终表，无时间信息，只读） ---- */
    (decisions || []).forEach(function (item) {

      if (item.decision !== 'rejected') {
        return;
      }
      if (seenIds[item.task_id]) {
        return; /* 已在终表或失败列表中 */
      }
      seenIds[item.task_id] = true;

      tasks.push({
        taskId: item.task_id,
        rawText: taskTexts[item.task_id] || '',
        kind: 'scheduled',

        date: '',
        startTime: '',
        endTime: '',
        priority: '',
        reason: '用户在确认阶段拒绝了该条排期（decisions.json）。',
        status: 'rejected',
        decidedAt: item.decided_at || '',

        weekdayIndex: -1,
        durationText: '',
        uiStatus: 'rejected'
      });
    });

    /* ---- 失败条目 ---- */
    failures.forEach(function (item) {

      if (seenIds[item.task_id]) {
        duplicated.push(item.task_id);
        return;
      }
      seenIds[item.task_id] = true;

      tasks.push({
        taskId: item.task_id,
        /* 导入场景下没有 tasks.txt 原文，evidence 即原文关键句 */
        rawText: taskTexts[item.task_id] || item.evidence || '',
        kind: 'failed',

        attempts: item.attempts,
        attribution: item.attribution,
        evidence: item.evidence || '',
        lastError: item.last_error || '',

        weekdayIndex: -1,
        durationText: '',
        uiStatus: 'failed'
      });
    });

    if (duplicated.length > 0) {
      showToast('警告：task_id ' + duplicated.join('、') + ' 在两个文件中重复，已忽略后者', 'error');
    }

    return sortTasksById(tasks);
  }

  /** 按 task_id 升序排序 */
  function sortTasksById(tasks) {
    return tasks.slice().sort(function (a, b) {
      return a.taskId - b.taskId;
    });
  }

  /** 计算时长文案（"1.5h"） */
  function calcDurationText(startTime, endTime) {
    var minutes = calcMinutes(startTime, endTime);
    if (minutes === null) {
      return '';
    }
    var hours = minutes / 60;
    /* 整数显示 2h，小数显示 1.5h */
    return (Number.isInteger(hours) ? hours : hours.toFixed(1)) + 'h';
  }

  /** "09:00"-"16:30" → 450（分钟）；无法解析返回 null */
  function calcMinutes(startTime, endTime) {
    if (!TIME_PATTERN.test(startTime || '') || !TIME_PATTERN.test(endTime || '')) {
      return null;
    }
    var startParts = startTime.split(':');
    var endParts = endTime.split(':');
    var result = (endParts[0] - startParts[0]) * 60 + (endParts[1] - startParts[1]);
    return result > 0 ? result : null;
  }


  /* ============================================================
     4. 渲染
     ============================================================ */

  /** 全量重渲染（初始化 / 导入后调用） */
  function renderAll() {
    renderStats();
    renderWeekView();
    renderTaskList();
    renderFailureBoard();
  }

  /* ---- 4.1 统计（卡片 + 导航胶囊 + 数据源徽章） ---- */

  function renderStats() {

    var counts = countByStatus();

    setText('stat-confirmed', counts.confirmed);
    setText('stat-rejected', counts.rejected);
    setText('stat-failed', counts.failed);
    setText('stat-total', counts.total);

    /* 导航统计胶囊 */
    var statsHtml =
      '<span class="stat-pill stat-pill--confirmed">' + counts.confirmed + ' 已确认</span>' +
      '<span class="stat-pill stat-pill--rejected">' + counts.rejected + ' 已拒绝</span>' +
      '<span class="stat-pill stat-pill--failed">' + counts.failed + ' 失败</span>' +
      '<span class="stat-pill stat-pill--total">共 ' + counts.total + ' 条</span>';

    document.getElementById('nav-stats').innerHTML = statsHtml;

    /* 数据源徽章 */
    var badge = document.getElementById('source-badge');

    if (state.source === 'demo') {
      badge.className = 'source-badge';
      badge.innerHTML = '演示数据';
    } else {
      badge.className = 'source-badge source-badge--imported';
      badge.innerHTML = '已导入 · ' + counts.total + ' 条';
    }

    if (state.dirty) {
      badge.innerHTML += ' <span class="dirty-dot" title="有未导出的修改"></span>';
    }
  }

  function countByStatus() {
    var counts = { confirmed: 0, rejected: 0, failed: 0, total: 0 };

    state.tasks.forEach(function (task) {
      if (task.uiStatus === 'confirmed') {
        counts.confirmed += 1;
      } else if (task.uiStatus === 'rejected') {
        counts.rejected += 1;
      } else if (task.uiStatus === 'failed') {
        counts.failed += 1;
      }
      counts.total += 1;
    });

    return counts;
  }

  /* ---- 4.2 周历视图（7 列日历，始终全量展示） ---- */

  function renderWeekView() {

    var grid = document.getElementById('week-grid');
    var todayKey = getTodayKey();

    /* 按日期 + 开始时间分组 */
    var byDate = {};
    state.tasks.forEach(function (task) {
      if (task.kind !== 'scheduled') {
        return;
      }
      if (!byDate[task.date]) {
        byDate[task.date] = [];
      }
      byDate[task.date].push(task);
    });

    var html = '';

    WEEK_DATES.forEach(function (date, index) {

      var dayTasks = byDate[date] || [];
      var isToday = date === todayKey;

      html +=
        '<div class="day-col' + (isToday ? ' is-today' : '') + '">' +
          '<div class="day-col__head">' +
            '<span class="day-col__name">' + WEEKDAY_NAMES[index] + '</span>' +
            '<span class="day-col__date">' + date.slice(5) + '</span>' +
            '<span class="day-col__count">' + dayTasks.length + '</span>' +
          '</div>';

      if (dayTasks.length === 0) {
        html += '<div class="empty-state" style="border:none;background:transparent;padding:12px 0;">暂无安排</div>';
      } else {
        dayTasks
          .slice()
          .sort(function (a, b) {
            return (a.startTime || '').localeCompare(b.startTime || '');
          })
          .forEach(function (task) {
            html += renderEventCard(task);
          });
      }

      html += '</div>';
    });

    grid.innerHTML = html;
  }

  /** 周历上的事件卡片（button，点击打开详情） */
  function renderEventCard(task) {
    var priorityClass = PRIORITY_CLASS[task.priority] || 'p-mid';

    return (
      '<button type="button" class="event-card event-card--' + priorityClass +
        (task.status === 'rejected' ? ' event-card--rejected' : '') + '"' +
        ' data-task-id="' + task.taskId + '">' +
        '<div class="event-card__time">' +
          escapeHtml(task.startTime) + '–' + escapeHtml(task.endTime) +
        '</div>' +
        '<div class="event-card__text">' + escapeHtml(task.rawText || ('任务 #' + task.taskId)) + '</div>' +
        '<div class="event-card__meta">' +
          '<span class="tag tag--' + (task.status === 'confirmed' ? 'confirmed' : 'rejected') + '">' +
            STATUS_META[task.status].label +
          '</span>' +
          (task.durationText
            ? '<span class="event-card__duration">' + escapeHtml(task.durationText) + '</span>'
            : '') +
        '</div>' +
      '</button>'
    );
  }

  /* ---- 4.3 任务列表（应用筛选） ---- */

  function renderTaskList() {

    var tbody = document.getElementById('task-tbody');
    var emptyBox = document.getElementById('task-empty');
    var resultText = document.getElementById('filter-result');

    var visible = state.tasks.filter(applyFilter);

    resultText.textContent = '显示 ' + visible.length + ' / ' + state.tasks.length + ' 条';

    if (visible.length === 0) {
      tbody.innerHTML = '';
      emptyBox.hidden = false;
      return;
    }

    emptyBox.hidden = true;

    var html = '';

    visible.forEach(function (task) {
      html += renderTaskRow(task);
    });

    tbody.innerHTML = html;
  }

  function applyFilter(task) {
    var statusOk =
      state.filter.status === 'all' || task.uiStatus === state.filter.status;
    var priorityOk =
      state.filter.priority === 'all' || task.priority === state.filter.priority;
    /* 失败任务没有优先级字段，仅当筛选"全部优先级"时展示 */
    if (task.kind === 'failed' && state.filter.priority !== 'all') {
      return false;
    }
    return statusOk && priorityOk;
  }

  /** 任务列表单行（表格结构，窄屏由 CSS 降级为卡片） */
  function renderTaskRow(task) {

    /* ---- 时间列 ---- */
    var timeHtml;

    if (task.kind === 'scheduled' && task.date) {
      timeHtml =
        escapeHtml(task.date) + '<br>' +
        escapeHtml(task.startTime) + '–' + escapeHtml(task.endTime);
    } else {
      timeHtml = '<span style="color:var(--color-text-secondary)">—</span>';
    }

    /* ---- 优先级标签 ---- */
    var priorityHtml = task.kind === 'scheduled' && task.priority
      ? '<span class="tag tag--' + (PRIORITY_CLASS[task.priority] || 'p-mid') + '">' +
          escapeHtml(task.priority) + '</span>'
      : '<span style="color:var(--color-text-secondary)">—</span>';

    /* ---- 副标题：排期理由 / 失败原因 ---- */
    var subText = task.kind === 'scheduled' ? task.reason : task.lastError;

    /* ---- 操作按钮：排期条目可切换状态；无时间信息（decisions 拒绝行）
           与失败条目只读 ---- */
    var actionsHtml;

    if (task.kind === 'scheduled' && task.date) {
      if (task.status === 'confirmed') {
        actionsHtml =
          '<button type="button" class="btn btn--sm btn--danger" data-action="reject"' +
          ' data-task-id="' + task.taskId + '">改为拒绝</button>';
      } else {
        actionsHtml =
          '<button type="button" class="btn btn--sm btn--primary" data-action="confirm"' +
          ' data-task-id="' + task.taskId + '">确认排期</button>';
      }
    } else {
      actionsHtml =
        '<button type="button" class="btn btn--sm btn--ghost" data-action="detail"' +
        ' data-task-id="' + task.taskId + '">查看详情</button>';
    }

    return (
      '<tr data-task-id="' + task.taskId + '">' +
        '<td class="task-cell-id">#' + task.taskId + '</td>' +
        '<td class="task-cell-time">' + timeHtml + '</td>' +
        '<td class="task-cell-text">' +
          '<div class="task-cell-text__main">' + escapeHtml(task.rawText || ('任务 #' + task.taskId)) + '</div>' +
          '<div class="task-cell-text__sub">' + escapeHtml(subText) + '</div>' +
        '</td>' +
        '<td>' + priorityHtml + '</td>' +
        '<td><span class="tag tag--' + task.uiStatus + '">' + STATUS_META[task.uiStatus].label + '</span></td>' +
        '<td class="col-decided task-cell-time">' +
          (task.kind === 'scheduled'
            ? escapeHtml(formatDecidedAt(task.decidedAt))
            : 'attempts ' + task.attempts) +
        '</td>' +
        '<td><div class="task-cell-actions">' + actionsHtml + '</div></td>' +
      '</tr>'
    );
  }

  /* ---- 4.4 失败归因看板 ---- */

  function renderFailureBoard() {

    var grid = document.getElementById('attr-grid');
    var failures = state.tasks.filter(function (task) {
      return task.kind === 'failed';
    });

    var html = '';

    ATTRIBUTION_ORDER.forEach(function (code) {

      var meta = ATTRIBUTION_META[code];
      var items = failures.filter(function (task) {
        return task.attribution === code;
      });

      html +=
        '<div class="attr-card">' +
          '<div class="attr-card__head">' +
            '<span class="attr-card__name">' + meta.label + '</span>' +
            '<span class="attr-card__code">' + code + '</span>' +
            '<span class="attr-card__count">' + items.length + '</span>' +
          '</div>' +
          '<div class="attr-card__desc">' + meta.desc + '</div>';

      if (items.length === 0) {
        html += '<div class="attr-card__body">' +
          '<div class="empty-state" style="border:none;background:transparent;padding:8px 0;">暂无此类失败</div>' +
          '</div>';
      } else {
        html += '<div class="attr-card__body">';
        items.forEach(function (task) {
          html +=
            '<div class="attr-item">' +
              '<div class="attr-item__head">' +
                '<span class="attr-item__id">#' + task.taskId + '</span>' +
                '<span class="tag tag--failed">尝试 ' + task.attempts + ' 次</span>' +
              '</div>' +
              '<div class="attr-item__evidence">「' + escapeHtml(task.evidence) + '」</div>' +
              '<div class="attr-item__error">' + escapeHtml(task.lastError) + '</div>' +
            '</div>';
        });
        html += '</div>';
      }

      html += '</div>';
    });

    /* 未导入失败数据时的整体空态提示 */
    if (failures.length === 0 && state.source === 'imported') {
      html += '<div class="empty-state">未导入失败数据（failures.json）</div>';
    }

    grid.innerHTML = html;
  }


  /* ============================================================
     5. 模态框（详情 / 二次确认）
     ============================================================ */

  var modalRoot = null;

  /** 打开任务详情模态框（周历卡片 / 列表"查看详情"入口） */
  function openTaskModal(taskId) {

    var task = getTaskById(taskId);
    if (!task) {
      return;
    }

    var bodyHtml = '';

    if (task.kind === 'scheduled') {
      var timeText = task.date
        ? task.date + ' ' + task.startTime + '–' + task.endTime +
          '（' + WEEKDAY_NAMES[task.weekdayIndex] + '，约 ' + task.durationText + '）'
        : '—（该条在确认阶段被拒绝，未进入终表）';
      bodyHtml =
        detailRow('任务编号', escapeHtml('#' + task.taskId)) +
        detailRow('待办原文', escapeHtml(task.rawText || '—')) +
        detailRow('排期时间', escapeHtml(timeText)) +
        detailRow('优先级', escapeHtml(task.priority || '—')) +
        detailRow('当前状态',
          '<span class="tag tag--' + task.uiStatus + '">' + STATUS_META[task.uiStatus].label + '</span>' +
          '　<span style="font-size:var(--fs-small);color:var(--color-text-secondary)">' +
          escapeHtml(formatDecidedAt(task.decidedAt)) + '</span>') +
        detailRow('安排理由', escapeHtml(task.reason || '—'));
    } else {
      bodyHtml =
        detailRow('任务编号', escapeHtml('#' + task.taskId)) +
        detailRow('待办原文', escapeHtml(task.rawText || '—')) +
        detailRow('失败归因',
          '<span class="tag tag--failed">' + ATTRIBUTION_META[task.attribution].label +
          '（' + escapeHtml(task.attribution) + '）</span>') +
        detailRow('重试次数', escapeHtml(task.attempts + ' 次')) +
        detailRow('失败原因', escapeHtml(task.lastError || '—'));
    }

    /* ---- 底部操作 ---- */
    var footerHtml = '';

    if (task.kind === 'scheduled') {
      if (task.status === 'confirmed') {
        footerHtml =
          '<button type="button" class="btn btn--secondary" data-action="close">关闭</button>' +
          '<button type="button" class="btn btn--danger" data-action="reject" data-task-id="' + task.taskId + '">改为拒绝</button>';
      } else {
        footerHtml =
          '<button type="button" class="btn btn--secondary" data-action="close">关闭</button>' +
          '<button type="button" class="btn btn--primary" data-action="confirm" data-task-id="' + task.taskId + '">确认排期</button>';
      }
    } else {
      footerHtml =
        '<button type="button" class="btn btn--secondary" data-action="close">关闭</button>';
    }

    openModal('任务 #' + task.taskId + ' 详情', bodyHtml, footerHtml);
  }

  /**
   * 确认/拒绝的二次确认弹窗。
   * 列表行的按钮直接进入此流程（不再叠加详情弹窗）。
   */
  function openConfirmModal(task, action) {

    var targetStatus = action === 'confirm' ? 'confirmed' : 'rejected';
    var fromLabel = STATUS_META[task.uiStatus].label;
    var toLabel = STATUS_META[targetStatus].label;

    var bodyHtml =
      '<p style="line-height:1.8">将任务 <strong>#' + task.taskId + '</strong> 的状态从' +
      '<span class="tag tag--' + task.uiStatus + '">' + fromLabel + '</span>' +
      ' 变更为 ' +
      '<span class="tag tag--' + targetStatus + '">' + toLabel + '</span>？</p>' +
      '<p style="margin-top:12px;font-size:var(--fs-small);color:var(--color-text-secondary)">' +
      '确认后将更新 decided_at 为当前时间；记得在页头「导出排期」保存变更。' +
      '</p>';

    var footerHtml =
      '<button type="button" class="btn btn--secondary" data-action="close">取消</button>' +
      '<button type="button" class="btn ' +
        (action === 'confirm' ? 'btn--primary' : 'btn--danger') + '"' +
        ' data-action="do-' + action + '" data-task-id="' + task.taskId + '">确定</button>';

    openModal('确认变更', bodyHtml, footerHtml);
  }

  /** 打开模态框（统一入口） */
  function openModal(title, bodyHtml, footerHtml) {

    modalRoot = document.getElementById('modal-root');
    modalRoot.hidden = false;

    modalRoot.innerHTML =
      '<div class="modal-mask" id="modal-mask">' +
        '<div class="modal" role="dialog" aria-modal="true">' +
          '<div class="modal__header">' +
            '<div class="modal__title">' + escapeHtml(title) + '</div>' +
            '<button type="button" class="modal__close" data-action="close" aria-label="关闭">✕</button>' +
          '</div>' +
          '<div class="modal__body">' + bodyHtml + '</div>' +
          '<div class="modal__footer">' + footerHtml + '</div>' +
        '</div>' +
      '</div>';
  }

  /** 关闭模态框 */
  function closeModal() {
    if (modalRoot) {
      modalRoot.hidden = true;
      modalRoot.innerHTML = '';
    }
  }

  /** 详情模态框的字段行 */
  function detailRow(label, value) {
    return (
      '<div class="detail-row">' +
        '<div class="detail-row__label">' + escapeHtml(label) + '</div>' +
        '<div class="detail-row__value">' + value + '</div>' +
      '</div>'
    );
  }


  /* ============================================================
     6. 交互
     ============================================================ */

  /* ---- 6.1 状态变更（确认 / 拒绝） ---- */

  function handleConfirm(taskId) {
    applyStatusChange(taskId, 'confirmed');
  }

  function handleReject(taskId) {
    applyStatusChange(taskId, 'rejected');
  }

  function applyStatusChange(taskId, newStatus) {

    var task = getTaskById(taskId);
    if (!task || task.kind !== 'scheduled') {
      return;
    }

    task.status = newStatus;
    task.uiStatus = newStatus;
    task.decidedAt = formatIsoWithOffset(new Date());

    state.dirty = true;

    closeModal();
    renderStats();
    renderWeekView();
    renderTaskList();

    showToast(
      '任务 #' + taskId + ' 已标记为「' + STATUS_META[newStatus].label + '」',
      'success'
    );
  }

  /* ---- 6.2 筛选 ---- */

  function setFilter(key, value) {
    state.filter[key] = value;
    renderTaskList();
  }

  /* ---- 6.3 导入 ---- */

  function handleImportClick() {
    document.getElementById('file-input').click();
  }

  /**
   * 文件选择回调：按文件名分流 schedule / failures / decisions，
   * 全部文件校验通过后才整体应用。
   */
  function handleFilesSelected(fileList) {

    var files = Array.prototype.slice.call(fileList);

    if (files.length === 0) {
      return;
    }

    var scheduleFile = null;
    var failuresFile = null;
    var decisionsFile = null;
    var unknownFiles = [];

    files.forEach(function (file) {
      var name = file.name.toLowerCase();
      if (name.indexOf('schedule') !== -1) {
        scheduleFile = file;
      } else if (name.indexOf('fail') !== -1) {
        failuresFile = file;
      } else if (name.indexOf('decision') !== -1) {
        decisionsFile = file;
      } else {
        unknownFiles.push(file.name);
      }
    });

    if (!scheduleFile && !failuresFile && !decisionsFile) {
      showToast(
        '无法识别所选文件：' + unknownFiles.join('、') +
        '（文件名需包含 schedule、fail 或 decision）', 'error');
      return;
    }

    var readJobs = [];
    if (scheduleFile) {
      readJobs.push(readFileAsText(scheduleFile).then(function (text) {
        return { type: 'schedule', text: text, name: scheduleFile.name };
      }));
    }
    if (failuresFile) {
      readJobs.push(readFileAsText(failuresFile).then(function (text) {
        return { type: 'failures', text: text, name: failuresFile.name };
      }));
    }
    if (decisionsFile) {
      readJobs.push(readFileAsText(decisionsFile).then(function (text) {
        return { type: 'decisions', text: text, name: decisionsFile.name };
      }));
    }

    Promise.all(readJobs)
      .then(function (results) {

        var schedule = null;
        var failures = null;
        var decisions = null;

        results.forEach(function (result) {
          if (result.type === 'schedule') {
            schedule = parseScheduleArray(result.text, result.name);
          } else if (result.type === 'failures') {
            failures = parseFailuresArray(result.text, result.name);
          } else {
            decisions = parseDecisionsArray(result.text, result.name);
          }
        });

        /* 应用导入（只选其一时其余部分为空数组） */
        state.source = 'imported';
        state.dirty = false;
        state.taskTexts = {}; /* JSON 不含待办原文，详情中用 evidence 顶替 */
        state.tasks = buildUnifiedTasks(schedule || [], failures || [], decisions || [], {});

        renderAll();

        var message = '导入成功：排期 ' + (schedule ? schedule.length : 0) + ' 条';
        message += decisions ? '，决定 ' + decisions.length + ' 条' : '';
        message += failures ? '，失败 ' + failures.length + ' 条' : '（未导入失败数据）';
        showToast(message, 'success');
      })
      .catch(function (error) {
        showToast(error.message, 'error');
      });
  }

  /** FileReader 包装为 Promise */
  function readFileAsText(file) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () {
        resolve(reader.result);
      };
      reader.onerror = function () {
        reject(new Error('文件读取失败：' + file.name));
      };
      reader.readAsText(file, 'utf-8');
    });
  }

  /**
   * 校验并解析 schedule_final.json。
   * 任一条非法即抛出中文错误，整体拒绝导入。
   */
  function parseScheduleArray(text, fileName) {

    var arr = parseJsonArray(text, fileName);

    for (var i = 0; i < arr.length; i++) {

      var item = arr[i];
      var pos = fileName + ' 第 ' + (i + 1) + ' 条';

      if (!Number.isInteger(item.task_id) || item.task_id < 1) {
        throw new Error(pos + '：task_id 必须为正整数');
      }
      if (!DATE_PATTERN.test(item.date || '')) {
        throw new Error(pos + '：date 应为 YYYY-MM-DD 格式');
      }
      if (!TIME_PATTERN.test(item.start_time || '') ||
          !TIME_PATTERN.test(item.end_time || '')) {
        throw new Error(pos + '：start_time / end_time 应为 HH:mm 格式');
      }
      if (typeof item.reason !== 'string') {
        throw new Error(pos + '：缺少 reason 字段');
      }
      if (item.status !== 'confirmed' && item.status !== 'rejected') {
        throw new Error(pos + '：status 只能为 confirmed 或 rejected');
      }
    }

    return arr;
  }

  /** 校验并解析 failures.json */
  function parseFailuresArray(text, fileName) {

    var arr = parseJsonArray(text, fileName);

    for (var i = 0; i < arr.length; i++) {

      var item = arr[i];
      var pos = fileName + ' 第 ' + (i + 1) + ' 条';

      if (!Number.isInteger(item.task_id) || item.task_id < 1) {
        throw new Error(pos + '：task_id 必须为正整数');
      }
      if (!Number.isInteger(item.attempts) || item.attempts < 0) {
        throw new Error(pos + '：attempts 必须为非负整数');
      }
      if (!ATTRIBUTION_META[item.attribution]) {
        throw new Error(pos + '：attribution 只能为 model_error / input_problem / rule_too_strict');
      }
      if (typeof item.evidence !== 'string' || typeof item.last_error !== 'string') {
        throw new Error(pos + '：缺少 evidence 或 last_error 字段');
      }
    }

    return arr;
  }

  /** 校验并解析 decisions.json */
  function parseDecisionsArray(text, fileName) {

    var arr = parseJsonArray(text, fileName);

    for (var i = 0; i < arr.length; i++) {

      var item = arr[i];
      var pos = fileName + ' 第 ' + (i + 1) + ' 条';

      if (!Number.isInteger(item.task_id) || item.task_id < 1) {
        throw new Error(pos + '：task_id 必须为正整数');
      }
      if (item.decision !== 'confirmed' && item.decision !== 'rejected') {
        throw new Error(pos + '：decision 只能为 confirmed 或 rejected');
      }
    }

    return arr;
  }

  /** JSON.parse 并确认是数组 */
  function parseJsonArray(text, fileName) {
    var data;
    try {
      data = JSON.parse(text);
    } catch (e) {
      throw new Error(fileName + ' 不是合法的 JSON 文件');
    }
    if (!Array.isArray(data)) {
      throw new Error(fileName + ' 的顶层应为数组');
    }
    return data;
  }

  /* ---- 6.4 导出 ---- */

  function handleExportSchedule() {

    /* 无时间信息的拒绝行（来自 decisions.json）不进终表 */
    var schedule = state.tasks
      .filter(function (task) {
        return task.kind === 'scheduled' && task.date;
      })
      .map(function (task) {
        return {
          task_id: task.taskId,
          date: task.date,
          start_time: task.startTime,
          end_time: task.endTime,
          priority: task.priority,
          reason: task.reason,
          status: task.status,
          decided_at: task.decidedAt
        };
      });

    downloadJson('schedule_final.json', schedule);

    state.dirty = false;
    renderStats();

    showToast(
      '已导出 schedule_final.json（' + schedule.length + ' 条）。' +
      '如需替换项目数据，请手动移动到项目根目录。', 'success');
  }

  function handleExportFailures() {

    var failures = state.tasks
      .filter(function (task) {
        return task.kind === 'failed';
      })
      .map(function (task) {
        return {
          task_id: task.taskId,
          attempts: task.attempts,
          attribution: task.attribution,
          evidence: task.evidence,
          last_error: task.lastError
        };
      });

    downloadJson('failures.json', failures);

    showToast(
      '已导出 failures.json（' + failures.length + ' 条）。' +
      '如需替换项目数据，请手动移动到项目根目录。', 'success');
  }

  /** Blob + a[download] 下载 JSON（UTF-8） */
  function downloadJson(filename, data) {
    var blob = new Blob(
      [JSON.stringify(data, null, 2)],
      { type: 'application/json;charset=utf-8' }
    );
    var url = URL.createObjectURL(blob);
    var link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    /* 延迟 revoke：立即回收在部分浏览器会截断下载 */
    setTimeout(function () {
      URL.revokeObjectURL(url);
    }, 1000);
  }

  /* ---- 6.5 轻提示 ---- */

  function showToast(message, type) {

    var root = document.getElementById('toast-root');
    var toast = document.createElement('div');
    toast.className = 'toast toast--' + (type || 'info');
    toast.textContent = message;

    root.appendChild(toast);

    setTimeout(function () {
      if (toast.parentNode) {
        toast.parentNode.removeChild(toast);
      }
    }, 3200);
  }


  /* ============================================================
     7. 工具函数
     ============================================================ */

  /**
   * 生成与 Java 引擎一致的 ISO 8601 时间戳：
   * '2026-08-24T19:34:46+08:00'（动态计算本机时区偏移）。
   */
  function formatIsoWithOffset(date) {

    var offsetMinutes = -date.getTimezoneOffset();
    var sign = offsetMinutes >= 0 ? '+' : '-';
    var absOffset = Math.abs(offsetMinutes);
    var offsetHours = pad2(Math.floor(absOffset / 60));
    var offsetMins = pad2(absOffset % 60);

    return (
      date.getFullYear() + '-' + pad2(date.getMonth() + 1) + '-' + pad2(date.getDate()) +
      'T' + pad2(date.getHours()) + ':' + pad2(date.getMinutes()) + ':' + pad2(date.getSeconds()) +
      sign + offsetHours + ':' + offsetMins
    );
  }

  /** '2026-08-24T19:34:46.1026802+08:00' → '2026-08-24 19:34'（空值返回 —） */
  function formatDecidedAt(iso) {
    if (!iso) {
      return '—';
    }
    return iso.replace('T', ' ').slice(0, 16);
  }

  /** '2026-08-24' → 0（周一）；不在本周返回 -1。字符串切片 + 本地构造，避免 UTC 解析陷阱 */
  function getWeekdayIndex(dateStr) {
    var index = WEEK_DATES.indexOf(dateStr);
    if (index !== -1) {
      return index;
    }
    if (!DATE_PATTERN.test(dateStr || '')) {
      return -1;
    }
    var parts = dateStr.split('-');
    var date = new Date(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2]));
    /* getDay(): 0=周日 → 归一化为 0=周一 */
    return (date.getDay() + 6) % 7;
  }

  /** 今天的 'YYYY-MM-DD'（本地时区） */
  function getTodayKey() {
    var now = new Date();
    return (
      now.getFullYear() + '-' + pad2(now.getMonth() + 1) + '-' + pad2(now.getDate())
    );
  }

  /** 所有插值文本必须转义，防注入（reason / evidence 来自外部文件） */
  function escapeHtml(text) {
    if (text === null || text === undefined) {
      return '';
    }
    return String(text)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function getTaskById(taskId) {
    return state.tasks.find(function (task) {
      return task.taskId === taskId;
    }) || null;
  }

  function pad2(value) {
    return value < 10 ? '0' + value : String(value);
  }

  function setText(id, text) {
    document.getElementById(id).textContent = text;
  }


  /* ============================================================
     8. 事件绑定与初始化
     ============================================================ */

  function bindEvents() {

    /* ---- 页头按钮 ---- */
    document.getElementById('btn-import')
      .addEventListener('click', handleImportClick);

    document.getElementById('file-input')
      .addEventListener('change', function (event) {
        handleFilesSelected(event.target.files);
        /* 允许重复选择同一文件 */
        event.target.value = '';
      });

    document.getElementById('btn-export-schedule')
      .addEventListener('click', handleExportSchedule);

    document.getElementById('btn-export-failures')
      .addEventListener('click', handleExportFailures);

    /* ---- 筛选分段按钮 ---- */
    bindSegmentGroup('filter-status', 'status');
    bindSegmentGroup('filter-priority', 'priority');

    /* ---- 周历 / 列表的事件委托（渲染出的动态元素） ---- */
    document.getElementById('week-grid')
      .addEventListener('click', function (event) {
        var card = event.target.closest('.event-card');
        if (card) {
          openTaskModal(Number(card.dataset.taskId));
        }
      });

    document.getElementById('task-tbody')
      .addEventListener('click', function (event) {
        var button = event.target.closest('button[data-action]');
        if (!button) {
          return;
        }
        handleActionButton(button);
      });

    /* ---- 模态框事件委托 ---- */
    document.getElementById('modal-root')
      .addEventListener('click', function (event) {

        /* 点击遮罩空白处关闭 */
        if (event.target.id === 'modal-mask') {
          closeModal();
          return;
        }

        var button = event.target.closest('button[data-action]');
        if (button) {
          handleActionButton(button);
        }
      });

    /* ---- Esc 关闭模态框 ---- */
    document.addEventListener('keydown', function (event) {
      if (event.key === 'Escape') {
        closeModal();
      }
    });

    /* ---- 导航 tab 滚动高亮（IntersectionObserver 降级为 scroll 监听） ---- */
    bindNavHighlight();
  }

  /** 分段按钮组：点击切换 active 并更新筛选 */
  function bindSegmentGroup(groupId, filterKey) {

    var group = document.getElementById(groupId);

    group.addEventListener('click', function (event) {

      var segment = event.target.closest('.segment');
      if (!segment) {
        return;
      }

      group.querySelectorAll('.segment').forEach(function (item) {
        item.classList.remove('is-active');
      });
      segment.classList.add('is-active');

      setFilter(filterKey, segment.dataset.value);
    });
  }

  /**
   * 统一处理带 data-action 的按钮：
   * confirm / reject（进入二次确认）、do-confirm / do-reject（执行）、
   * detail（详情）、close（关闭）。
   */
  function handleActionButton(button) {

    var action = button.dataset.action;
    var taskId = Number(button.dataset.taskId);
    var task = getTaskById(taskId);

    switch (action) {

      case 'confirm':
        if (task) {
          openConfirmModal(task, 'confirm');
        }
        break;

      case 'reject':
        if (task) {
          openConfirmModal(task, 'reject');
        }
        break;

      case 'do-confirm':
        handleConfirm(taskId);
        break;

      case 'do-reject':
        handleReject(taskId);
        break;

      case 'detail':
        openTaskModal(taskId);
        break;

      case 'close':
        closeModal();
        break;
    }
  }

  /** 导航 tab 随滚动高亮当前所在区块 */
  function bindNavHighlight() {

    var tabs = document.querySelectorAll('.app-nav__tab');
    var sections = [];

    tabs.forEach(function (tab) {
      var section = document.querySelector(tab.getAttribute('href'));
      if (section) {
        sections.push({ tab: tab, section: section });
      }
    });

    window.addEventListener('scroll', function () {

      var scrollTop = window.scrollY + 140; /* header + nav + 余量 */
      var activeIndex = 0;

      sections.forEach(function (item, index) {
        if (item.section.offsetTop <= scrollTop) {
          activeIndex = index;
        }
      });

      sections.forEach(function (item, index) {
        item.tab.classList.toggle('is-active', index === activeIndex);
      });
    }, { passive: true });
  }

  /** 初始化入口 */
  function init() {

    state.source = 'demo';
    state.dirty = false;
    state.taskTexts = DEMO_TASK_TEXTS;
    state.tasks = buildUnifiedTasks(DEMO_SCHEDULE, DEMO_FAILURES, DEMO_TASK_TEXTS);

    renderAll();
    bindEvents();
  }

  document.addEventListener('DOMContentLoaded', init);

})();
