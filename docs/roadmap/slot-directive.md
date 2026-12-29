# Slot 模板指令设计提案

> 状态：已实现，基于[架构演进方案](./architecture-evolution.md)的作用域与指令管线地基。  
> 相关文档：[for 指令](../directive/for.md)、[if 指令](../directive/if.md)、[设计思路](../INTRODUCTION.md)

## 1. 背景与问题

现有 `#for` 与 `#if` 无法解决「同一批数据、每条数据按自身属性选用不同版式模板」的场景。

典型例子：10 个候选人，每人 1 页介绍页，介绍页有 A / B / C 三种模板，候选人可任意选择其一。期望输出顺序与候选人顺序一致，模板序列如 `ABAACBCACB`。

现有引擎的限制来自三处实现：

1. `docs/INTRODUCTION.md` 约定同类型处理器互斥，一个对象命中第一个 `SlideProcessor` 后即 `break`，见 `SimpleEngine.java:121-127`；
2. `SimpleEngine.process()` 的 slide 阶段只遍历一次 `new ArrayList<>(presentation.getSlides())` 快照，`#for` 复制出的新页不会进入本轮，见 `SimpleEngine.java:113-129`；
3. `ForSlideProcessor.java:66-73` 以**单页**为单位复制 N 份，`#_index_` 只替换 shape 文本与可选文字，不处理备注，见 `ForSlideProcessor.java:83-107`。

即便放开 `#if` 与 `#for` 在同一页混合、改成「先 `#for` 展开再 `#if` 过滤」，A / B / C 各自展开 10 页再过滤后，得到的仍是按模板页位置聚类的 `AAAAA BBB CCC`，而不是按候选人顺序交错的 `ABAACBCACB`。根因是**输出顺序由模板页的位置决定，而不是由数据项的顺序决定**。

同时，`#if` 与 `#for` 混合会让两者职责纠缠：`#if` 管「要不要这一页」，`#for` 管「复制几页、用什么模板」。把「用哪个模板」独立出来，比混合两者更清晰。

## 2. 设计目标

- 支持按数据项属性动态选择整页模板，输出顺序与数据顺序一致；
- 不新增复杂语法，沿用「备注指令 + SpEL」的既有风格；
- 模板页可被多个调用点复用，且模板页本身不出现在最终 PPT 中；
- 与现有 `#if`、`#for`、`#_index_` 完全向后兼容。

### 非目标（第一版）

- 不支持嵌套 slot（slot 模板页内部再使用 `#slot` / `#for | slot`）；
- 不支持 slot 模板页自身携带 `#for` 或 `#if`；
- 不改变 shape 级 `#if` / `#for` 和数据阶段的任何行为。

## 3. 核心概念

借鉴 Vue 的 slot：把「模板定义」和「模板调用」分离。

| 概念 | 说明 |
|---|---|
| **slot 模板页** | 备注含 `#slot = <name>` 的幻灯片。登记为命名模板，不出现在最终输出中 |
| **for 调用页** | 备注含带 `slot` 参数的 `#for` 指令的幻灯片。仅作为插入位置的锚点，自身不出现在最终输出中 |
| **slot 表** | 本次渲染期间由所有 slot 模板页构成的 `Map<String, XSLFSlide>`，全局可见 |

语义上等价于：

```java
for (int i = 0; i < size(collection); i++) {
    String slotName = eval(slotExpr, item = collection[i], index = i);
    output.add(instantiate(slotTable.get(slotName), i));
}
```

循环主体是数据列表，每轮按数据查表选模板，因此顺序天然等于数据顺序；slot 表可被任意多个调用点复用。

## 4. 指令规范

### 4.1 `#slot`：定义模板

写在模板页的备注中，单独一行：

```text
#slot = aaa
```

- `<name>` 为模板名，纯字面量（非 SpEL 表达式），取 `=` 后内容并去除首尾空白；
- 模板名全局唯一，重复定义视为错误；
- 带 `#slot` 的页只作为模板源，渲染完成后删除，不会出现在最终 PPT 中；
- 模板页的正文中照常使用现有占位符语法，如 `#{ #users[#_index_].name }` 或 `#{ #_item_.name }`；
- 模板页所在位置不影响输出顺序。

### 4.2 `#for`：调用模板

不带 `slot` 时，与现有 `#for` 完全一致：以 `#for` 所在页自身为模板复制 N 份。

带 `slot` 时：

```text
#for = #users | slot = #_item_.type
```

- `|` 左侧为集合表达式，沿用现有 `#for` 的求值规则，支持 `List` 与 `Object[]`；
- `|` 右侧固定为 `slot = <SpEL 表达式>`，在每一轮迭代中求值，结果转为字符串后作为模板名查表；
- 每轮迭代绑定两个 SpEL 变量（仅在该轮 `slot` 表达式求值时有效）：
  - `#_index_`：当前下标，从 0 开始；
  - `#_item_`：当前集合元素；
- 带 `slot` 的 `#for` 页是调用点，展开后删除，输出页全部由 slot 模板复制而来。

### 4.3 完整示例

数据：

```java
List<User> users = List.of(
    new User("zhangsan", "ccc"),
    new User("lisi", "aaa"),
    new User("wangwu", "bbb")
);
dataSource.setVariable("users", users);
```

模板 PPT 共 4 页：

| 页 | 备注 | 作用 |
|---|---|---|
| 1 | `#slot = aaa` | A 模板 |
| 2 | `#slot = bbb` | B 模板 |
| 3 | `#slot = ccc` | C 模板 |
| 4 | `#for = #users \| slot = #_item_.type` | 调用点 |

输出 3 页，依次为 `C(zhangsan)`、`A(lisi)`、`B(wangwu)`，模板页与调用页均被移除。

10 个候选人输出 `ABAACBCACB` 时，只需在 `Candidate` 中提供 `template` 字段，模板页与调用点写法不变。

### 4.4 语法细节与解析规则

1. **备注多行解析**：由 `DirectiveParser.getDirectivesFromNotes()` 读取备注中所有文本形状与段落，逐行识别 `#name = expression` 形式的指令，其余说明文字忽略。
2. **分隔符**：按「第一个未紧邻另一个 `|` 的 `|`」切分，右侧必须以 `slot =` 开头（去空白后）。SpEL 支持 `||` 而不支持单 `|`，因此单 `|` 不会与集合表达式冲突。
3. **与文本占位符语法的区别**：`#{...}` 是正文文本占位符语法（`TextDataProcessor.java:21`），指令表达式中直接写 SpEL，不带花括号。因此写 `#_item_.type`，不写 `#{user.type}`。
4. **模板名匹配**：区分大小写，做 `trim`。

### 4.5 `#_item_` 在正文中的处理

`#_item_` 与 `#_index_` 都是每页 `RenderContext` 中的作用域变量（见[架构演进方案](./architecture-evolution.md)），直接参与 SpEL 求值，无需任何文本替换或临时变量。正文中可以自由写 `#{ #_item_.name }`、`#{ #_item_.table }`、`#{ #_item_.img }`，所有 DataProcessor 按当前页作用域取值。`#_index_` 的旧写法 `#{ #users[#_index_].name }` 通过 `replaceIndex` 兼容层继续有效。

## 5. 执行流程

由 `SlideDirectivePipeline` 统一调度，`SlidePlan` 统一执行页面增删：

```text
S1 登记     遍历全部 slide，解析 #slot 指令，构建 Map<String, XSLFSlide> 模板表；
            校验模板名唯一，且 slot 页不得同时含 #for / #if。
            （模板页暂不删除，因为后续 importContent 需要它存活）

S2 展开     按原始顺序遍历非 slot 页，识别 #for 指令：
              - 不带 slot 参数：以 #for 页自身为模板，自身保留为第 0 页，复制 size-1 份；
              - 带 slot 参数：调用页自身标记待删，对 i = 0 .. size-1：
                    pageCtx = root.child({_index_: i, _item_: items[i]});
                    在 pageCtx 下求值 slot 表达式，查模板表（未命中时回退 _default 或抛异常）；
                    SlidePlan.insertCopyAfter 复制模板页到调用页位置 + i；
                    副本关联 pageCtx 与当前页作用域。
            plan.apply()：先插入所有副本，再从后往前删除 slot 模板页与调用页。

S3 过滤     #if 在各页自己的 pageCtx 下求值，false 或 null 则删除该页。

S4 扩展     其余自定义 SlideProcessor 按 @Order 互斥匹配。

shape 阶段 + data 阶段：按每页对应的 pageCtx 求值，逻辑不变。
```

### POI 实现注意点

- `SlidePlan` 以 `XSLFSlide` 对象引用为锚点，先执行所有插入（`createSlide()` + `importContent()`），再统一从后往前删除，规避 `removeSlide` / `setSlideOrder` 的下标漂移。
- `importContent` 不复制备注，生成页天然不带指令，不会二次解析。

## 6. 边界条件与异常策略

| 场景 | 处理 |
|---|---|
| 集合为 `null` 或空 | 标记调用页待删，输出 0 页（与现有 `#for` 一致） |
| slot 表达式求值为 `null` / 空串 | 若定义了 `#slot = _default` 则回退，否则抛出带下标与表达式的异常 |
| 查表未命中 | 同上，fail fast，避免静默漏页 |
| 重复 `#slot` 名称 | 阶段 1 直接报错，附冲突页信息 |
| slot 模板页同时含 `#for` / `#if` | 报错，第一版禁止模板页携带流程指令 |
| `#for` 右侧不是 `slot =` | 解析报错，提示正确语法 |
| 多个调用点引用同一 slot | 支持，每次独立复制模板内容 |
| 模板页中有 shape 级 `#if` / `#for` | 支持，副本在 shape 阶段自然生效 |

默认模板 `#slot = _default` 为可选特性，建议第一版一并纳入，成本很低且能覆盖「部分数据没有指定模板」的常见情形。

## 7. 与 `#if` 的关系

不建议让 `#if` 与 `#for` 在同一页混合使用。两者职责应当正交：

- **条件筛选循环数据**：用 SpEL 集合筛选，如 `#for = #users.?[active]`，或由 Java 侧预过滤后再传入；
- **按属性选择模板**：用 `#for = #users | slot = #_item_.type`；
- **整页或形状显隐**：继续用 `#if`，语义不变。

这样既满足「for 和 if 同时使用」的实际诉求，又不需要定义「谁先执行、页顺序听谁的」这类隐式规则。`#if` 仍保持 `IfSlideProcessor(1000)` 与 `IfShapeProcessor(1000)` 的原有顺序与行为。

## 8. 兼容性分析

| 项目 | 影响 |
|---|---|
| 现有 `#for = #items` 模板 | 无变化，不带 `slot` 参数时以 `#for` 页自身为模板 |
| 现有 `#if` 模板 | 无变化 |
| `#_index_` 与占位符语法 | 保留 `replaceIndex` 兼容层；`#_item_` 为每页作用域变量 |
| 自定义 `SlideProcessor` | 仍按 `@Order` 在 S4 阶段参与非 slot 页的处理 |
| shape 阶段 / data 阶段 | 按每页 `RenderContext` 求值，旧模板行为不变 |
| `docs/INTRODUCTION.md` | 需修订「同类型互斥」原则，明确 slide 级内置指令由管线组合执行 |
| 代码位置 | `DirectiveParser`、`SlideDirectivePipeline`、`SlidePlan`、`RenderContext`、`Scope` |

实现没有新增 `SlotSlideProcessor` / `SlotForSlideProcessor`，而是把 `#slot` 登记和 `#for | slot` 展开统一纳入 `SlideDirectivePipeline` 的 S1 / S2 阶段，避免为每种指令引入特权处理器。

## 9. 测试清单

1. 3 模板 + 3 条数据（`ccc` / `aaa` / `bbb`）→ 输出 3 页，模板序列 `CAB`，每页姓名与模板对应，模板页与调用页不残留；
2. 10 候选人 `ABAACBCACB` → 输出 10 页，模板与数据均正确；
3. 正文使用 `#{ #_item_.name }` 与 `#{ #users[#_index_].name }` 两种写法均能正确渲染；
4. 多个 `#for | slot` 调用点复用同一 `#slot` 模板；
5. `#slot = _default` 兜底与未命中异常；
6. 集合为 `null` / 空，调用页被删除；
7. 重复 `#slot` 名称、slot 页含 `#for` / `#if`、语法错误均抛出明确异常；
8. 模板页中含 shape 级 `#if` / `#for` 与表格、图片等数据占位符时渲染正常；
9. 回归现有 `IfSlideProcessorTest`、`ForSlideProcessorTest`、`IfShapeProcessorTest`、`ForShapeProcessorTest`。

## 10. 已定决策

1. 分隔符采用 `|`，按「第一个未紧邻另一个 `|` 的 `|`」切分，避开 SpEL 的 `||`；
2. `#_item_` 与 `#_index_` 首版均作为每页 `RenderContext` 作用域变量实现，不引入 `as user` 自定义变量名语法；
3. 模板名区分大小写并做 `trim`；
4. 未命中 slot 时优先回退 `#slot = _default`，无默认模板则抛异常（fail fast）；
5. slot 模板页可位于 PPT 任意位置，输出顺序仅由 `#for` 调用页决定。
