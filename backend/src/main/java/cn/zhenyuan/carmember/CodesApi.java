package cn.zhenyuan.carmember;

import java.util.*;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.zhenyuan.carmember.Inputs.*;

/**
 * 会员出示码、门店二维码、顾客识别和销售小票接口。
 *
 * <p>会员出示码只保存摘要且两分钟失效，原始码仅在签发响应中出现。</p>
 */
@RestController
@RequestMapping("/api")
class CodesApi {
    private final JdbcTemplate db;
    private final Accounts accounts;
    CodesApi(JdbcTemplate db,Accounts accounts){this.db=db;this.accounts=accounts;}

    /** 复用统一的后台账号和模块授权规则。 */
    private void permitted(String h,String module) {
        accounts.manage(h, module);
    }

    /** 为当前会员签发一次性的身份码或卡券核销码。 */
    @Transactional @PostMapping("/member/code")
    Map<String,Object> issue(@RequestHeader("Authorization") String h,@RequestBody Map<String,String> body) throws Exception {
        accounts.lockShop();
        var me=accounts.resolve(h); me.allow("member"); String v=body.getOrDefault("voucherId","");
        if(!v.isEmpty()) row(db,"SELECT id FROM vouchers WHERE id=? AND member_id=? AND remaining>0 AND state='active' AND expires_at>?",v,me.id(),now());
        byte[] bytes=new byte[12];new SecureRandom().nextBytes(bytes);String code=HexFormat.of().formatHex(bytes);
        db.update("DELETE FROM show_codes WHERE expires_at<=? OR (owner_id=? AND COALESCE(voucher_id,'')=?)",now(),me.id(),v);
        long expiry=now()+120000;
        db.update("INSERT INTO show_codes VALUES(?,?,?,?)",Accounts.hash(code),me.id(),v.isEmpty()?null:v,expiry);
        return Map.of("code",code,"image",qrImage(code),"expires",expiry);
    }
    /** 生成指定启用门店的固定二维码。 */
    @GetMapping("/manage/store-code/{id}") Object storeCode(@RequestHeader("Authorization") String h,@PathVariable String id) throws Exception {
        permitted(h,"stores");var store=row(db,"SELECT name FROM stores WHERE id=? AND active=1",id);
        return Map.of("name",store.get("name"),"image",qrImage("ZYSHOP:"+id));
    }
    /** 将文本编码为可直接展示的 PNG Data URL。 */
    private String qrImage(String code) throws Exception {
        var qr=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,240,240);var image=new BufferedImage(240,240,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<240;y++) for(int x=0;x<240;x++) image.setRGB(x,y,qr.get(x,y)?0:0xffffff);
        var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);
        return "data:image/png;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());
    }
    /** 识别未绑定卡券的有效会员出示码。 */
    @Transactional @PostMapping("/manage/identify")
    Object identify(@RequestHeader("Authorization") String h,@RequestBody Map<String,String> n) {
        accounts.lockShop();permitted(h,"sales");
        return row(db,"SELECT a.id,a.name FROM show_codes c JOIN accounts a ON a.id=c.owner_id WHERE c.secret_hash=? AND c.expires_at>? AND c.voucher_id IS NULL",Accounts.hash(n.getOrDefault("code","")),now());
    }
    /** 查询销售单及其明细，供前端生成小票。 */
    @GetMapping("/manage/receipt/{id}") Object receipt(@RequestHeader("Authorization") String h,@PathVariable String id) {
        permitted(h,"sales");
        return Map.of("sale",row(db,"SELECT s.*,a.name AS customer,t.name AS store FROM sales s JOIN stores t ON t.id=s.store_id JOIN accounts a ON a.id=s.member_id WHERE s.id=?",id),
          "lines",db.queryForList("SELECT name,price_fen,quantity FROM sale_lines WHERE sale_id=? ORDER BY id",id));
    }
}

