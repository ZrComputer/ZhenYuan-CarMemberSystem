/** 会员次卡只读页面；可用、预留和已核销次数由后端统一计算。 */
const {page} = require('../../lib/page')
page({derive(s) { return {cards:s.cards} }})
