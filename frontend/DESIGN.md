---
version: alpha
name: 数码设备参数库管理员工作台
description: 面向 2,590 款数码硬件编目、工单审核与 AI 运维的精密参数工作台，与前台 Apple 蓝中性体系保持一致，冷静克制、信息优先。
colors:
  ground: "#f6f7f9"
  surface: "#ffffff"
  subtle: "#f2f4f7"
  ink: "#141518"
  inkSecondary: "#4b5058"
  muted: "#5d636e"
  signal: "#0071e3"
  signalHover: "#0062c4"
  signalInk: "#005bb5"
  danger: "#c62828"
  success: "#16794a"
  warning: "#a15c07"
  hairline: "#e4e7ec"
  border: "#d0d5dd"
  darkGround: "#0d0e11"
  darkSurface: "#15161a"
  darkSubtle: "#1d1f25"
  darkInk: "#f3f4f6"
  darkInkSecondary: "#c2c7d0"
  darkMuted: "#939aa6"
  darkSignal: "#2997ff"
typography:
  display:
    fontFamily: "HarmonyOS Sans SC, system-ui, -apple-system, BlinkMacSystemFont, Segoe UI, Microsoft YaHei, sans-serif"
    fontSize: "1.375rem"
    fontWeight: 700
    letterSpacing: "0"
  body:
    fontFamily: "HarmonyOS Sans SC, system-ui, -apple-system, BlinkMacSystemFont, Segoe UI, Microsoft YaHei, sans-serif"
    fontSize: "0.875rem"
    lineHeight: 1.5
rounded:
  sm: "6px"
  md: "8px"
  lg: "10px"
spacing:
  sm: "0.5rem"
  md: "1rem"
  lg: "1.5rem"
components:
  button-primary:
    backgroundColor: "{colors.signal}"
    textColor: "#ffffff"
    rounded: "{rounded.sm}"
    padding: "0.45rem 0.95rem"
  workbench-sheet:
    backgroundColor: "{colors.surface}"
    borderColor: "{colors.hairline}"
    rounded: "{rounded.lg}"
---

## Overview

本契约约束数码设备参数库与选机平台（Spring Boot 4 + Vue 3 + Element Plus）的管理员后台（[AdminLayout.vue](src/components/layout/AdminLayout.vue) 及全部 7 个管理视图与审校组件）。后台定位为「精密硬件编目台」：取意硬件规格表与专业仪器控制台，用纯中性灰白画布、高对比炭墨排版、1px 细线秩序与等宽对齐数字（`tabular-nums`）承载高密度数据管理、审核与 AI 引擎配置，并与前台 [catalog-theme.css](src/assets/catalog-theme.css) 的 Apple 蓝中性语言保持一致，消除前后台跨页漂移（`X1`）。

## Colors

- **Ground (`#f6f7f9` / Dark `#0d0e11`):** 极浅中性冷灰画布（深色为中性石墨黑，非蓝灰），托起纯白工作面且不抢夺数据视线。
- **Surface (`#ffffff` / Dark `#15161a`):** 一体化细线工作区与主操作面板底色，避免多层阴影白卡嵌套。
- **Ink (`#141518` / Dark `#f3f4f6`):** 正文与主标题墨色，白底对比度 `18.2:1`。
- **Ink Secondary (`#4b5058` / Dark `#c2c7d0`):** 表单标签、表头与次级说明文字，白底对比度 `8.0:1`。
- **Muted (`#5d636e` / Dark `#939aa6`):** 时间戳、空态与辅助元数据，白底对比度 `6.0:1`（浅灰面 `5.4:1`），全部达到 WCAG AA（≥ 4.5:1）。
- **Signal (`#0071e3` / Dark `#2997ff`):** 专用于主按钮、关键聚焦环与链接强调，白字对比度 `4.68:1`。
- **Semantic Status:** 危险/删除仅用 `#c62828`（Dark `#ff5b66`），不再用于普通查询或新建按钮；已发布/就绪用 `#16794a`（Dark `#3dd68c`）；待审核/未保存用 `#a15c07`（Dark `#f5b942`）。

## Typography

全局继承站内已加载的中文无衬线体系（不引入外链字体）。所有中文标题严格保持 `letter-spacing: 0`（遵守项目 `AGENTS.md`）；所有统计数字、价格、时间、ID 与占比统一启用 `font-variant-numeric: tabular-nums`；等宽字形仅用于接口地址、模型 ID 与 slug 等技术字段，不用于装饰标签。

## Layout

- **壳层**：左侧可伸缩细线导航栏（`14rem` ↔ `4.25rem`），右侧内容区上限清晰且随窗口自适应。
- **单层工作区原则**：列表页（设备、品牌、资讯、用户）将筛选条、主新建动作、数据表与分页收拢进同一张 1px 细线工作区（`.workbench-sheet`），用细横线分区而非多张悬浮白卡；概览页顶部 4 项核心指标收拢为 1 条 4 列细线 KPI 横带（`.kpi-strip`），让热度榜与价格分布直接进入首屏；AI 配置页取消白卡内套边框盒，用细横线分隔参数区块。
- **严禁添加副标题**：页面主标题、面板标题与弹窗标题下均不附加解释性副标题。

## Elevation & Depth

默认工作区、指标横带与数据表格保持扁平 1px 细线，不做常规卡片弥散阴影，也禁止对统计卡片添加悬停上浮位移（`M8`）。仅抽屉、弹窗、下拉菜单等真实浮层保留轻量阴影。

## Shapes

- 控件（按钮、输入框、分段切换项、导航条目）：`6px`
- 轻凹槽与内嵌小块：`8px`
- 工作区与面板容器：`10px`
- 禁止无理由全圆胶囊按钮（`K15`）或统一大圆角阴影卡（`K2`）。

## Components

所有后台页共用 [admin-theme.css](src/assets/admin-theme.css) 定义的 `.admin-shell` 语义令牌与组件样式：
- 侧边栏导航：无左侧 3px 粗竖条与渐变底，选中项使用柔和中性高亮底与信号色图标/加粗文字。
- 分段切换（`.segmented-control`）：概览页品类/引擎切换与 AI 管理页引擎切换共用同一套凹槽分段控件。
- 交互与可访问性：所有按钮、链接、导航与表格操作项具备统一 `2px solid var(--color-selection)` 的 `:focus-visible` 焦点环，且完整支持 `prefers-reduced-motion: reduce`。

## Do's and Don'ts

- **Do**: 所有后台页面与新增后台组件一律复用 `.admin-shell` 令牌与 `.workbench-sheet` / `.segmented-control` 约定，不单独发明硬编码色值。
- **Don't change**: 保留前台已确认的 Apple 蓝强调色 `#0071e3`、纯 JS Vue 3 `<script setup>` + Element Plus 栈、侧边栏伸缩能力与全部业务校验逻辑。
- **Don't use**: 拒绝 `SD1` 奶油+赤陶、`SD2` 暗黑+荧光绿、`SD4` 全大写等宽装饰眉标、`SD9` 深蓝灰画布、`C10` 单色相青蓝正文、`K2` 统一大圆角阴影卡、`K4` 左侧彩条卡片、`K11` 卡片套卡片、`M8` 静态/概览卡片悬停上浮。

## Creator Center & Editorial Studio (`/creator` & `/creator/editor`)

本节记录用户确认的混搭方案（**方向 A 创作中心 + 方向 B 静谧编稿室**，拨盘 `视觉冒险度 5 / 动效强度 4 / 信息密度 6`）：

- **创作中心主列表页 (`/creator`) — 方向 A（精密稿件编目台）**：
  - 面向全站登录用户（普通用户 `USER`、认证测评人 `REVIEWER` 与管理员 `ADMIN`），沿用全站浅冷灰 (`#f6f7f9`) / 纯白 (`#ffffff`) / 1px 细线 (`#e4e7ec`) / Apple 蓝 (`#0071e3`) 体系（深色模式同步中性石墨黑 `#0d0e11` / `#15161a` / `#2997ff`）。
  - 结构固定为：页首标题 + 角色徽标 + 「新建评测稿件」主按钮 → 4 列细线 KPI 统计横带（全部 / 草稿 / 待审核 / 已发布，等宽 `tabular-nums`）→ 单层工作区（`.workbench-sheet`，内置状态分段筛选、搜索框与稿件表格，展示关联机型、审核状态点与退回批注、阅读量及状态驱动操作）。
- **沉浸式写稿编辑室 (`/creator/editor`、`/creator/editor/:id`) — 方向 B（静谧编稿室）**：
  - 浅色模式采用温石白纸面 (`#f7f6f2`) + 浅石轨 (`#f1efe8`) + 纯白写作纸 (`#ffffff`) + 深靛青 (`#1f4e5f`) 克制强调；深色模式采用低反光深石炭纸面 (`#121417` / `#171a1f`) + 柔和青靛 (`#58b8ce`)，保持柔和的中文长文阅读呼吸感。
  - 桌面端采用左右分栏（左栏标题、分类、关联设备、封面上传、摘要与正文编辑器；右栏实时排版预览、关联硬件核心规格条与作者身份署名）；移动端收敛为顶部「写作 / 预览」切换，确保窄屏零挤压。
  - 若当前稿件曾被管理员退回（`status = 3`），编辑室顶部固定展示退回意见提示条，方便对照修改后重新送审；已发布稿件只读保护，须先下架退回草稿后再修改重提。
  - 严格遵守 `AGENTS.md`：无副标题、中文标题零负 `letter-spacing`、零斜体、零左侧竖条装饰、全交互控件具备 `:focus-visible` 与 `prefers-reduced-motion` 适配。
