# 后台功能模块定义

本目录中的 JSON 文件是模块化后台的运行配置，不是普通说明文档。
`PortalService` 启动时从 `classpath*:features/*.json` 加载模块，并据此生成菜单、查询视图和操作表单。

## 模块清单

| 模块 | 标题 | 可关闭 | 主要职责 |
| --- | --- | --- | --- |
| `system` | 系统与审计 | 否 | 模块开关、员工授权和安全审计 |
| `members` | 会员与员工 | 否 | 会员资料、工作账号和启停状态 |
| `stores` | 门店 | 否 | 门店信息与可用门店查询 |
| `workshop` | 车间与次卡 | 否 | 车辆、服务项目、工单和次卡 |
| `wallet` | 余额、积分与等级 | 否 | 资产流水、会员等级和充值方案 |
| `coupons` | 卡券与核销 | 否 | 卡券模板、发放、转赠、核销和实体卡 |
| `sales` | 微店、收银与售后 | 否 | 商品、订单、结算、退款和到店买单 |
| `fulfilment` | 发货、评价与开票 | 否 | 物流、签收、评价和发票 |
| `delivery` | 短信与微信订阅 | 否 | 通知授权、模板和消息投递任务 |
| `contact` | 消息与保养 | 否 | 站内消息、地址和车辆保养提醒 |
| `reports` | 经营报表 | 否 | 服务、零售、车辆和经营概览 |
| `marketing` | 会员营销 | 是 | 签到、入会礼、邀请和召回活动 |
| `commission` | 分销提成 | 是 | 分佣规则和会员收益 |
| `content` | 首页内容 | 是 | 首页内容发布与展示 |

## 顶层结构

每个模块必须包含：

```json
{
  "id": "members",
  "title": "会员与员工",
  "optional": false,
  "views": [],
  "actions": []
}
```

- `id` 必须与文件名、Java `Feature.module()` 返回值及 `module_switch.module_id` 一致。
- `title` 是后台显示名称。
- `optional` 为 `true` 时，管理员可以通过 `system.switch` 关闭模块。
- `views` 定义只读查询。
- `actions` 定义写操作及其表单。

## 视图约定

每个视图必须声明 `id`、`title`、`roles`、`sql` 和 `columns`。

- `roles` 只能使用 `admin`、`staff`、`member`。
- `sql` 必须是项目内固定的只读 SQL，不能拼接客户端输入。
- SQL 中的表和字段必须存在于 [`../db/schema.sql`](../db/schema.sql)。
- `columns` 必须是 SQL 结果中的列名，也是后台搜索和展示的允许列。
- 仅会员可见的视图必须使用命名参数 `:actor` 限制到当前会员数据。
- 查询应提供稳定的 `ORDER BY`，避免分页结果漂移。
- 不应向无权限角色返回手机号、OpenID、密码摘要或支付凭据等敏感字段。

## 动作约定

每个动作必须声明 `id`、`title`、`roles` 和 `fields`，并采用以下一种实现方式：

1. `entity`：由 `PortalService` 执行通用新增或修改，仅允许管理员使用；
2. `core`：转交给 `Workshop` 的核心事务操作；
3. 模块处理器：由与模块 ID 对应的 Java `Feature` 实现；
4. `system.switch` 和 `system.grant`：由 `PortalService` 内置处理。

字段约定：

- `key` 必须与 Java 输入键或实体列名完全一致；
- `maxLength` 不得超过数据库字段和 Java 校验上限；
- `type: "number"` 应同时声明合理的 `min` 和 `max`；
- `options` 的值必须与 Java 接受的枚举值一致；
- `source` 格式为 `模块ID.视图ID`，且动作角色必须有权访问该来源视图；
- 密码字段必须使用 `type: "password"`，不得出现在查询视图中。

## 权限边界

JSON 中的 `roles` 决定菜单、视图和动作的入口权限，但不是唯一安全边界。Java 处理器仍须验证：

- 当前账号角色；
- 员工模块授权；
- 数据是否属于当前会员；
- 记录的当前状态；
- 幂等请求编号；
- 事务和并发条件。

`PortalService` 不会把服务端 SQL、`entity` 或 `core` 等内部字段下发给浏览器。

## 维护规则

- JSON 标准不支持 `//` 或 `/* */` 注释；说明统一写在本文件中。
- 不要在本目录增加非模块用途的 `.json` 文件，否则加载器会把它当作功能模块。
- 修改表单、SQL、动作 ID 或角色后，应同时检查数据库结构、Java 处理器和后台前端。
- 模块 ID、视图 ID 和动作 ID 一旦被前端或权限数据引用，应保持稳定。
