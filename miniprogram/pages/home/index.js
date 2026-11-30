/** 会员首页：把共享业务快照整理为卡片、统计、近期预约和在售服务。 */
const {page} = require('../../lib/page')
const R = require('../../lib/rules')
const icons = {'清洗':'wash','养护':'tools','检测':'gauge'}
page({
  derive(s) {
    // 只把进行中工单纳入近期预约，并按到店日期和时段排序。
    const member = s.me.role === 'member'
    const list = s.orders.filter(R.active).sort((a,b) => (a.date+a.slot).localeCompare(b.date+b.slot))
    return {news:s.news||[],featured:(s.featured||[]).map(g=>({...g,price:R.money(g.price_fen)})),member, isAdmin:s.me.role === 'admin', next:list[0] || null,
      services:s.services.filter(v => v.active).map(v => Object.assign({},v,{icon:icons[v.category]||"tools"})),
      cardCount:s.cards.reduce((n,c) => n+c.left,0), vehicleCount:s.vehicles.length, openCount:list.length,
      pending:list.filter(o => o.status === 'pending').length, working:list.filter(o => o.status === 'working').length,
      done:s.orders.filter(o => o.status === 'done').length}
  },
  book(e) { wx.navigateTo({url:'/pages/booking/index?serviceId=' + encodeURIComponent(e.currentTarget.dataset.id)}) }
})
