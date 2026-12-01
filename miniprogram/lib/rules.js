/** 页面共用的角色、工单状态、预约时段和轻量格式化规则。 */
const roles = { member: '会员', staff: '员工', admin: '管理员' }
const statuses = { pending: '待接单', working: '服务中', done: '已完成', canceled: '已取消' }
const slots = ['09:00', '10:00', '11:00', '13:00', '14:00', '15:00', '16:00', '17:00']
const categories = ['清洗', '养护', '检测']
const platePattern = /^[京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼][A-HJ-NP-Z][A-HJ-NP-Z0-9]{4,5}[A-HJ-NP-Z0-9挂学警港澳]$/

function day(offset = 0) {
  // 业务日期固定使用 Asia/Shanghai（UTC+8），不跟随设备本地时区。
  return new Date(Date.now() + 8 * 3600000 + offset * 86400000).toISOString().slice(0, 10)
}
/** 验证日期格式、30 天预约窗口、门店时段及当前时间。 */
function future(date, slot) {
  if (typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date) || !slots.includes(slot)) return false
  const midnight = Date.parse(date + 'T00:00:00Z')
  return Number.isFinite(midnight) && new Date(midnight).toISOString().slice(0, 10) === date
    && date >= day() && date <= day(30) && Date.parse(date + 'T' + slot + ':00+08:00') > Date.now()
}
function active(order) { return ['pending', 'working'].includes(order.status) }
function money(fen) {
  const value=Number(fen)
  if(!Number.isSafeInteger(value))throw Error('金额数据无效')
  return (value/100).toFixed(2)
}
function yuanToFen(raw,minFen,maxFen) {
  const text=String(raw??'').trim(),match=/^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(text)
  if(!match)throw Error('请输入有效的元金额，最多两位小数')
  const sign=match[1]? -1:1
  const fen=sign*(Number(match[2])*100+Number((match[3]||'').padEnd(2,'0')))
  if(!Number.isSafeInteger(fen)||fen<minFen||fen>maxFen)throw Error('金额超出允许范围')
  return fen
}
function available(card, orders) {
  // 活跃工单已经预留次数，虽然尚未核销，也不能再次用于新预约。
  return card.total - card.used - orders.filter(o => o.cardId === card.id && active(o)).length
}
/** 生成客户端幂等请求编号；安全性和最终唯一约束由后端负责。 */
function id() { return Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 12) }

module.exports = { roles, statuses, slots, categories, platePattern, day, future, active, money, yuanToFen, available, id }
