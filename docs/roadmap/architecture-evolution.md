# 引擎架构演进方案：作用域求值与可组合指令

> 状态：P0~P4 已实现，对应测试全部通过。  
> 关联文档：[Slot 模板指令设计提案](./slot-directive.md)、[设计思路](../INTRODUCTION.md)、[for 指令](../directive/for.md)、[if 指令](../directive/if.md)

## 1. 背景与目标

在讨论「按数据项为每条记录选择不同模板页」（`#slot`）以及「`#if` 与 `#for` 混合使用」时，暴露出的并不是某个指令的缺失，而是引擎底层求值模型的局限。

本方案的目标是把求值模型从 **「全局上下文 + 文本替换」** 演进为 **「作用域求值 + 可组合指令」**，为 slot、嵌套循环、页级条件等能力打好地基，同时保持现有公开 API 与模板文件的向后兼容。

### 非目标

- 不改变现有模板语法（`#if`、`#for`、`#_index_`、`#{...}`、`#form`）的含义；
- 不推倒重来，不以破坏性方式重构 `DataSource` 或处理器接口；
- 不在本方案中定义 slot 的 DSL 语义（见 [slot 设计提案](./slot-directive.md)），只负责把 slot 所需的结构能力备好。

## 2. 现状架构剖析

### 2.1 当前处理管线

`SimpleEngine.process()` 硬编码为两个阶段：

1. **slide 阶段**（`SimpleEngine.java:113-129`）：遍历 `new ArrayList<>(presentation.getSlides())` 快照，取备注第一段文本，解析 `directive = expression`，按 `@Order` 找到第一个 `supports(directive)` 的 `SlideProcessor`，调用后 `break`；
2. **shape 阶段 + data 阶段**（`SimpleEngine.java:131-169`）：遍历当前所有 slide，先对 shape 快照做 `ShapeProcessor` 互斥匹配，再对剩余 shape 做 `DataProcessor` 匹配。

内置处理器顺序：`IfSlideProcessor(1000)` → `ForSlideProcessor(1900)`；shape 侧 `IfShapeProcessor(1000)` → `ForShapeProcessor(1000)`；data 侧 `FormDataProcessor(70)` / `ChartDataProcessor(70)` → `TableDataProcessor(80)` → `TextDataProcessor(90)` → `ImageDataProcessor(100)`。

### 2.2 结构性问题

| # | 问题 | 代码证据 | 后果 |
|---|---|---|---|
| 1 | **只有全局求值上下文，没有按页/按迭代项的作用域** | `DataSource.java:7` 仅一个 `StandardEvaluationContext` | `#for` 展开的 N 页无法各自绑定当前元素，只能靠 `ForSlideProcessor.replaceIndex()`（`ForSlideProcessor.java:83-107`）把 `#_index_` 字面替换成数字。`#_index_` 从实现细节泄漏为模板语法；备注不在替换范围内；slot 里 `#_item_` 也只能再做一层语法糖替换；嵌套循环不可能 |
| 2 | **指令被建模为互斥的 Processor** | `SimpleEngine.java:121-127` 命中即 `break`；`docs/INTRODUCTION.md:21-22` 将其写为设计原则 | 一页只能有一个 slide 指令，`#if` 与 `#for` 天然互斥；`#slot` 若沿用此模型，只能塞进 `#for` 或引入特权处理器 |
| 3 | **shape 可选文字承载多种混杂语义** | `ShapeHelper.getAlternativeText()` 同时被指令解析、`TextHelper.java:44-50` 的 rootObject、`FormDataProcessor.java:23` 前缀匹配、`TableDataProcessor` / `ImageDataProcessor` / `ChartDataProcessor` 的 `contains("#")` 使用 | 靠 `startsWith` / `contains` 猜测语义，指令与数据绑定的边界模糊，扩展新指令容易误判 |
| 4 | **页面操作散落，下标漂移风险各担各的** | `IfSlideProcessor.java:39`、`ForSlideProcessor.java:51,62,69,79` 各自调用 `removeSlide(slide.getSlideNumber()-1)` / `setSlideOrder` | 每新增一种会增删页的指令，都要重新处理下标漂移；slot 需同时删模板页和调用页，继续散写难以维护 |
| 5 | **两处实现缺陷** | `SimpleEngine.java:152-167` 组合形状分支的内层 `break` 只跳出 child 循环，外层 `dataProcessors` 仍继续；`SimpleEngine.java:44-50` `save(String)` 捕获 `IOException` 仅打日志 | 组合形状内子元素可能被多个 DataProcessor 处理，违背互斥约定；保存失败时调用方得不到异常 |

### 2.3 与 slot 的因果关系

[slot 设计提案](./slot-directive.md) 中最别扭的三处设计，全部源自问题 1 与问题 2：

- `#_item_` 只能做成「替换为 `#__for_N__[i]`」的语法糖，而不是普通变量；
- 引擎需要为 slot 硬编码「登记 → 展开 → 清理 → shape/data」四阶段特判；
- 模板页复制后必须改写备注，避免二次解析。

补好地基后，这三处都可以消除。

## 3. 目标架构

分三层解耦：

```text
┌──────────────────────────────────────────────────────────────────┐
│ SimpleEngine                                                     │
│   编排：Directive 管线 → SlidePlan → shape 阶段 → data 阶段        │
├──────────────────────────────────────────────────────────────────┤
│ 指令层（Directive，仅 slide 级管线）                               │
│   DirectiveParser  解析多行备注指令；提供公共指令识别规则            │
│   SlideDirectivePipeline  按指令类型分阶段调度                     │
│   SlidePlan / SlideOperations  统一的页面增删与重排                │
├──────────────────────────────────────────────────────────────────┤
│ 求值层（RenderContext / Scope）                                   │
│   RenderContext = DataSource 根上下文 + Scope 栈                   │
│   每个 slide / shape 渲染时携带自己的子 EvaluationContext          │
├──────────────────────────────────────────────────────────────────┤
│ 处理层（Processor）                                               │
│   SlideProcessor / ShapeProcessor / DataProcessor                │
│   执行方法支持带 RenderContext 的重载；supports() 保持静态签名      │
└──────────────────────────────────────────────────────────────────┘
```

### 3.1 核心概念

| 概念 | 职责 |
|---|---|
| `Scope` | 一次迭代 / 一页 / 一个形状的局部变量集合，如 `_index_`、`_item_` |
| `RenderContext` | 持有根 `DataSource` 与 `Scope` 栈，提供基于当前作用域的 SpEL 求值 |
| `Directive` | 一条解析后的 slide 指令：`name`、`expression`、`source`、`rawLine` |
| `DirectiveParser` | 解析 slide 备注中的多行指令；同时提供公共的「指令行识别」规则供 shape 级复用 |
| `SlidePlan` | 收集页面增删与重排操作，一次性应用到 `XMLSlideShow` |

## 4. 关键设计

### 4.1 RenderContext 与 Scope 栈

Spring 6.2 的 `StandardEvaluationContext` 并不提供父子上下文链（`setParent` 不存在），因此 `RenderContext` 自行维护作用域栈：`child(Scope)` 时按「根变量 → 外层作用域 → 内层作用域」的顺序合并为新的扁平 `StandardEvaluationContext`，内层覆盖外层，且不修改全局 `DataSource`。

```java
public class Scope {
    private final Map<String, Object> variables;
    public Scope(Map<String, Object> variables) { ... }
    public Map<String, Object> getVariables() { ... }
}

public class RenderContext {
    private final DataSource dataSource;
    private final Deque<Map<String, Object>> scopes;
    private final EvaluationContext evaluationContext;

    public static RenderContext of(DataSource dataSource) {
        return new RenderContext(dataSource, new ArrayDeque<>(), dataSource.getEvaluationContext());
    }

    /** 创建绑定了指定变量的子作用域；原 RenderContext 不变 */
    public RenderContext child(Scope scope) {
        StandardEvaluationContext child = new StandardEvaluationContext();
        dataSource.getVariables().forEach(child::setVariable);
        Iterator<Map<String, Object>> fromOuter = scopes.descendingIterator();
        while (fromOuter.hasNext()) {
            fromOuter.next().forEach(child::setVariable);
        }
        scope.getVariables().forEach(child::setVariable);

        Deque<Map<String, Object>> next = new ArrayDeque<>(scopes);
        next.push(scope.getVariables());
        return new RenderContext(dataSource, next, child);
    }

    public EvaluationContext getEvaluationContext() { return evaluationContext; }
    public Object eval(String spel) { ... }
    public Object evalTemplate(String template, Object rootObject) { ... }
    public DataSource getDataSource() { return dataSource; }
}
```

`DataSource` 新增只读的 `getVariables()` 作为根变量镜像（与 `setVariable` 同步维护），供作用域合并使用；`RenderContext.of(dataSource)` 直接复用 `DataSource.getEvaluationContext()`，保证空作用域时与旧行为完全一致。

要点：

- `RenderContext` 是不可变的值对象，`child(Scope)` 返回新实例，天然支持嵌套循环与递归展开，且不会污染全局 `DataSource`；
- `#for` 展开第 `i` 项时，用 `ctx.child(Scope.of(Map.of("_index_", i, "_item_", item)))` 创建该页的上下文，并在该上下文下完成本页的指令求值、shape 处理和 data 渲染；
- **变量名首版固定为 `_index_` 与 `_item_`**，不引入 `as user` 之类的自定义迭代变量语法；Scope 本身是 `Map<String, Object>`，未来若需自定义名只需扩展解析层，求值层无需改动；
- **作用域变量优先级高于全局 `DataSource` 变量**（SpEL 子上下文覆盖父上下文同名变量）；嵌套作用域以内层为准；
- `DataSource` 的公开方法保持不变，仍可 `setVariable`，作为所有作用域的根；
- `SpelExpressionParser` 可提升为静态复用实例，消除各处理器里重复 `new` 的开销。

### 4.2 处理器接口兼容演进

采用「新增带 `RenderContext` 的 default 重载，引擎优先调用」的策略，保证外部自定义处理器零改动：

```java
public interface TemplateProcessor extends Processor {
    boolean supports(String directive);
    Object parseDirective(String expression, DataSource dataSource);

    default Object parseDirective(String expression, RenderContext ctx) {
        return parseDirective(expression, ctx.getDataSource());
    }
}

public interface SlideProcessor extends TemplateProcessor {
    void process(XSLFSlide slide, Object context);

    default void process(XSLFSlide slide, Object context, RenderContext ctx) {
        process(slide, context);
    }
}

public interface ShapeProcessor extends TemplateProcessor {
    void process(XSLFShape shape, Object context);

    default void process(XSLFShape shape, Object context, RenderContext ctx) {
        process(shape, context);
    }
}

public interface DataProcessor extends Processor {
    boolean supports(XSLFShape shape);
    void process(XSLFShape shape, DataSource dataSource);

    /** supports 保持静态能力声明，不接收 RenderContext */
    default void process(XSLFShape shape, RenderContext ctx) {
        process(shape, ctx.getDataSource());
    }
}
```

`supports()` 不接收 `RenderContext`：所有内置 `supports()` 都是形状类型与 altText 标记的静态判断，无需运行时上下文；若需按数据决定是否处理某形状，shape 级 `#if` 已在 shape 阶段删除该形状，data 阶段根本看不到它，无需让 `supports()` 兼职条件判断。职责边界为：**`supports()` = 静态能力声明，`process()` = 上下文相关执行**。

内置处理器迁移方式：重写带 `RenderContext` 的 `process` 重载，用 `ctx.eval(...)` / `ctx.getEvaluationContext()` 求值；旧签名方法保留并委托给新方法（`process(shape, dataSource)` → `process(shape, RenderContext.of(dataSource))`）。这样：

- 实现新接口的自定义处理器可以直接使用作用域；
- 只实现旧接口的自定义处理器由 default 方法自动适配，行为不变；
- 不存在两个默认方法互相调用的递归风险。

### 4.3 指令层：从互斥 Processor 到可组合 Directive

```java
public record Directive(String name, String expression, String rawLine, Object source) {
    public static Directive parse(String line, Object source) { ... }
}

public class DirectiveParser {
    /** 解析 slide 备注中的全部指令行，忽略非指令说明文字 */
    public static List<Directive> parseAll(String text, Object source) { ... }

    /** 公共指令行识别规则，供 shape 级处理器复用 */
    public static boolean isDirectiveLine(String line) { ... }
}
```

解析规则与现有 `SimpleEngine.process()` 保持一致：以 `#` 开头、包含 `=`、且 `=` 前有至少一个字符；取第一个 `=` 分割，左侧去空白为指令名，右侧为表达式。区别在于**支持多行**，而不再只取备注第一段。

**管线仅引入 slide 级**，shape 级继续保留「互斥 + `@Order`」：shape 级 `#if` 删形状、`#for` 调表格行列，没有多指令组合诉求；且 altText 同时承载指令、`#form` 与纯数据绑定（`#users[0].table`、`#user` rootObject），统一解析会引入语义歧义，收益有限。shape 级只需复用 `DirectiveParser.isDirectiveLine()` 统一判定口径，并借助 `RenderContext` 获得作用域变量，执行模型不变。

slide 级调度改为按指令类型分阶段：

| 阶段 | 处理对象 | 说明 |
|---|---|---|
| S1 登记 | `#slot` 等定义类指令 | 收集模板表等元信息，暂不修改页面结构（slot 落地后启用） |
| S2 结构展开 | `#for` | 复制页面、绑定每页 Scope；此时 `#if` 尚未过滤 |
| S3 条件过滤 | `#if` | 在各页自己的 Scope 下求值，决定保留或删除 |
| S4 自定义扩展 | 其余 `SlideProcessor` | 仍按 `@Order` 逐个匹配、命中即 `break`，保持原有扩展契约 |

内置 `#if` / `#for` 从「一页命中一个处理器」的互斥模型中拆出，分别成为 S3 / S2 的独立阶段；因此同一页可以同时具备 `#for` 与 `#if`，且执行顺序由管线显式定义，不依赖 `@Order` 数值的巧合。

`docs/INTRODUCTION.md` 中的互斥原则需修订为：**自定义处理器之间对同一对象仍互斥；内置指令由 Directive 管线按阶段组合执行。**

### 4.4 SlidePlan：统一的页面操作

```java
public class SlidePlan {
    public void remove(XSLFSlide slide) { ... }
    public void insertCopyAfter(XSLFSlide anchor, XSLFSlide template, Scope scope) { ... }
    public void apply(XMLSlideShow pptx) { ... }
}
```

- 所有 API 以 `XSLFSlide` 对象引用为锚点，不使用缓存的下标；
- `apply` 按固定次序执行：先创建并复制所有新页（`createSlide()` + `importContent()`，此时模板页仍存活），再统一从后往前删除旧页，最后按目标顺序 `setSlideOrder`；
- 生成页的备注由管线统一清理，避免二次 `process()` 重复执行指令；
- POI 图表共享 workbook 的既有问题（`ChartDataProcessor.java:54` 中 `iChart.setWorkbook(null)` 的兜底）继续保留，复制到多页时由 data 阶段按页独立处理。

### 4.5 replaceIndex 的定位

`ForSlideProcessor.replaceIndex` 与 `replaceIndex` 对正文 / altText 的 `#_index_` 字面替换，**在地基阶段保留**，作为旧模板的兼容适配层：

- 旧模板写 `#users[#_index_].name`，替换后变成 `#users[3].name`，仍可正常求值；
- 新模板写 `#{ #_item_.name }` 或 `#{ #_index_ }`，直接从 Scope 取值，无需文本替换；
- 两者不冲突，同一页可以混用；
- 未来可在确认旧模板迁移完成后再逐步废弃替换逻辑，本方案不做破坏性移除。

### 4.6 顺手修复的缺陷

1. `SimpleEngine.java:152-167`：`XSLFGroupShape` 分支中内层 `break` 改为对每个 child 独立应用「命中第一个支持的 DataProcessor 后停止」，与 `INTRODUCTION.md` 的互斥约定一致；
2. `SimpleEngine.java:44-50`：`save(String)` 不再吞掉 `IOException`，改为抛出 `RuntimeException`，与 `save(OutputStream)` 行为一致；
3. 统一复用 `SpelExpressionParser` 静态实例。

## 5. 分阶段落地计划

| 阶段 | 内容 | 验收标准 |
|---|---|---|
| **P0 基线** | 作为独立提交先于一切改动合入：修复 4.6 的两处缺陷；为现有 `#if` / `#for` / shape / data 行为补齐断言型回归测试（断言页数、文本序列、shape 数量、表格行列数），并将测试产物从 `src/test/resources/` 改为临时目录或内存流，避免污染仓库 | 既有测试全绿，新增回归测试覆盖组合形状与保存异常，工作区无测试产物残留 |
| **P1 作用域地基** | 新增 `Scope`、`RenderContext`；`TemplateProcessor` / `SlideProcessor` / `ShapeProcessor` 的求值方法与 `DataProcessor.process` 增加带 `RenderContext` 的 default 重载（`supports()` 不动）；内置处理器迁移；`SimpleEngine` 构造并传递 `RenderContext` | 旧模板与新作用域写法均可正确渲染；自定义处理器无需改动 |
| **P2 指令解析与页面操作** | 新增 `DirectiveParser`、`Directive`、`SlidePlan`；`getTextFromNotes` 支持多行；`SimpleEngine` 用 `SlidePlan` 替换散落的 `removeSlide` / `setSlideOrder` | 多行备注解析正确；多个 `#for` / `#if` 同时存在时无下标漂移 |
| **P3 slide 指令管线** | 新增 `SlideDirectivePipeline`；`#for` 展开时绑定 `_index_` / `_item_` Scope；`#if` 在各页 Scope 下求值 | slot 暂不实现，但 `#for` + `#if` 同页、以及 `#{ #_item_.name }` 在展开页上正确工作 |
| **P4 slot 落地** | 在 S1 登记 `#slot` 模板表，在 S2 按 `slot` 表达式查表复制并绑定 Scope | 衔接 [slot 设计提案](./slot-directive.md)，`ABAACBCACB` 场景通过 |

每个阶段独立可合并、可发布，不要求一次性完成。

## 6. 兼容性与风险

### 6.1 兼容矩阵

| 对象 | 兼容性 |
|---|---|
| `DataSource` | 完全兼容，公开 API 不变 |
| 自定义 `SlideProcessor` / `ShapeProcessor` / `DataProcessor` | 完全兼容，旧方法由 default 重载适配；`DataProcessor.supports()` 签名不变 |
| `@Order` 与 `addProcessor()` | 完全兼容，S4 阶段与 shape 级维持原机制 |
| 现有模板文件 | 完全兼容，`replaceIndex` 保留 |
| `docs/INTRODUCTION.md` 互斥原则 | 需修订，明确 slide 级内置指令管线与自定义处理器互斥的区别 |

### 6.2 风险与缓解

| 风险 | 缓解 |
|---|---|
| 作用域合并带来的构造开销 | Scope 栈深度通常不超过 2~3 层，合并成本为 O(变量数)；`SpelExpressionParser` 静态复用；空作用域直接复用根上下文 |
| 多行备注解析误把说明文字当指令 | 严格校验 `#name = expr` 形态，未识别的行忽略；模板名等字面量指令由对应阶段单独校验 |
| 复制页后备注 / altText 二次解析 | `SlidePlan` 在生成时统一清理指令标记，或记录已消费的指令 |
| `#_index_` 文本替换与 Scope 变量共存导致混淆 | 文档中明确：新模板推荐 `#_item_`，`#_index_` 替换仅为旧模板兼容层；作用域变量优先级高于全局 `DataSource`，两者结果一致 |
| POI 复制页共享图表 workbook 等资源 | 沿用 `ChartDataProcessor.java:54` 的既有处理，并在 P2/P3 阶段补充多展开页图表测试 |
| P1~P3 重构改变现有渲染行为 | P0 断言型回归测试先独立合入，作为行为保持的验证基线 |

## 7. 与 slot 设计提案的衔接

本方案落地后，[slot 设计提案](./slot-directive.md) 中的以下设计将被替代或简化：

| slot 提案中的原设计 | 由本方案替代为 |
|---|---|
| `#_item_` 语法糖替换为 `#__for_N__[i]` | 直接的 Scope 变量 `ctx.child(Scope.of(...))` |
| 引擎硬编码「登记 → 展开 → 清理 → shape/data」四阶段 | `Directive` 管线的 S1 / S2 / S3 + `SlidePlan.apply()` |
| 为每个带 slot 参数的 `#for` 注册内部临时变量 | 不需要临时变量 |
| 扩展 `getTextFromNotes` 支持多行 | 由 `DirectiveParser` 统一承担 |

slot 提案中保持不变的部分：`#slot` 与 `#for | slot` 的 DSL 语义、模板表全局可见、调用页双语义、默认模板 `_default`、异常策略与测试清单。待 P1~P3 完成后，应同步修订 `slot-directive.md`，去掉已被替代的实现细节。

## 8. 已确认的设计决策

| # | 决策 | 理由 |
|---|---|---|
| 1 | `Directive` 管线**仅引入 slide 级**；shape 级保留「互斥 + `@Order`」，仅复用 `DirectiveParser.isDirectiveLine()` 统一指令识别口径 | shape 级无多指令组合诉求；altText 同时承载指令、`#form` 与纯数据绑定，统一解析会引入语义歧义；控制改动面 |
| 2 | `RenderContext` **只传给 `process()`，不传给 `supports()`**（对原方案的修正） | `supports()` 均为静态能力判断，上下文相关会破坏其语义并扩散改动面；按数据决定是否处理形状的诉求由 shape 级 `#if` 承担 |
| 3 | 迭代变量名**首版固定为 `_index_` / `_item_`**，不引入 `as user` 语法；作用域变量优先级高于全局 `DataSource` | 避免新增解析关键字与变量遮蔽规则；Scope 是通用 `Map`，未来支持自定义名只需扩展解析层 |
| 4 | **P0 断言型回归测试先于一切改动合入**，并单独成一次提交；测试产物改为临时目录或内存流 | P1~P3 属行为保持型重构，涉及主循环与全部内置处理器，需要断言网作为安全网；同时避免测试输出污染仓库 |
