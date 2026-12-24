# Spec Delta

## Purpose

为用户提供简洁、可扫描的分析结论，将分类判断整理为逐条依据，同时移除原文引用区域，减少重复内容和无关阅读负担。

## ADDED Requirements

### Requirement: 逐条展示判断依据
系统 SHALL 要求模型以 `reasons` 字符串数组输出最多 5 条判断依据，每条描述一个独立观察或统计结论。结果界面 MUST 对依据逐条编号，MUST NOT 展示“原文证据”区域或要求模型提供引用片段。

#### Scenario: 模型返回逐条依据
- **WHEN** 模型返回包含分类、置信度和 `reasons` 数组的有效 JSON
- **THEN** 界面按数组顺序编号展示各条判断依据，不显示原文证据区域

#### Scenario: 兼容旧格式响应
- **WHEN** 模型响应只包含旧版 `summary` 或 `reason` 字段
- **THEN** 系统将该内容作为判断依据展示，即使响应另含 `evidence` 也不生成原文证据区域

#### Scenario: 依据包含空项
- **WHEN** `reasons` 数组包含空白或非字符串项目
- **THEN** 系统忽略无效项目；没有有效依据时显示未提供判断依据
