/** 账户页面：维护会员称呼、旧会员绑定、账号编号复制和退出登录。 */
const {page} = require('../../lib/page')
page({
  data:{editing:false,name:''},
  derive(s) { return {initial:s.me.name.slice(0,1)} },
  async logout() {try{await require('../../lib/api').logout();wx.exitMiniProgram()}catch(e){wx.showToast({title:e.message,icon:'none'})}},
  // 绑定码由门店现场签发且短时有效，成功后重新加载完整会员状态。
  bindOld() { wx.showModal({title:'绑定门店已有会员',editable:true,placeholderText:'输入店长现场提供的绑定码',success:async r=>{
    if(!r.confirm || !r.content)return;try{await require('../../lib/api').bindOffline(r.content.trim());await this.reload()}catch(e){wx.showToast({title:e.message,icon:'none'})}}}) },
  edit() { this.setData({editing:true, name:this.data.me.name}) },
  closeEdit() { this.setData({editing:false}) },
  copyId() { wx.setClipboardData({data:this.data.me.id}) },
  nameInput(e) { this.setData({name:e.detail.value}) },
  async saveName() {
    if (await this.submit({type:'profile',name:this.data.name.trim()},'称呼已保存')) this.closeEdit()
  }
})
