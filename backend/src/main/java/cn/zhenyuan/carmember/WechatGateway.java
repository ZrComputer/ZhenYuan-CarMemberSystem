package cn.zhenyuan.carmember;

import java.nio.file.Files;
import java.nio.file.Path;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.refund.RefundService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 延迟创建微信支付、退款及回调验签客户端。
 *
 * <p>只有首次调用支付能力时才读取商户配置和密钥文件；私钥内容始终由微信 SDK
 * 从受控文件读取，不进入日志或 API 响应。</p>
 */
@Component
class WechatGateway {
    private final Environment env;
    private JsapiServiceExtension payments;
    private RefundService refunds;
    private NotificationParser parser;
    WechatGateway(Environment env){this.env=env;}
    /** 读取必需配置，缺失时用不泄露具体密钥名的消息拒绝服务。 */
    String required(String key){String value=env.getProperty(key,"");if(value.isBlank())throw new ApiProblem(503,"门店尚未配置完整微信支付信息");return value;}

    /** 线程安全地完成一次 SDK 初始化。 */
    private synchronized void configure(){
        if(!env.getProperty("car.channels.wechat-pay",Boolean.class,false))throw new ApiProblem(503,"门店尚未开通微信支付");
        if(payments!=null)return;
        String privatePath=required("WX_PAY_PRIVATE_KEY_PATH"),publicPath=required("WX_PAY_PUBLIC_KEY_PATH");
        if(!Files.isReadable(Path.of(privatePath))||!Files.isReadable(Path.of(publicPath)))throw new ApiProblem(503,"微信支付密钥文件尚未就绪");
        try{
            var config=new RSAPublicKeyConfig.Builder().merchantId(required("WX_PAY_MCH_ID"))
                .merchantSerialNumber(required("WX_PAY_SERIAL")).privateKeyFromPath(privatePath)
                .publicKeyFromPath(publicPath).publicKeyId(required("WX_PAY_PUBLIC_KEY_ID")).apiV3Key(required("WX_PAY_V3_KEY")).build();
            var notification=new RSAPublicKeyNotificationConfig.Builder().publicKeyFromPath(publicPath)
                .publicKeyId(required("WX_PAY_PUBLIC_KEY_ID")).apiV3Key(required("WX_PAY_V3_KEY")).build();
            parser=new NotificationParser(notification);
            refunds=new RefundService.Builder().config(config).build();
            payments=new JsapiServiceExtension.Builder().config(config).build();
        }catch(ApiProblem error){throw error;}
        catch(RuntimeException error){throw new ApiProblem(503,"微信支付证书配置无效，请联系管理员核对");}
    }
    /** @return 已配置的 JSAPI 支付客户端 */
    JsapiServiceExtension payments(){configure();return payments;}
    /** @return 已配置的退款客户端 */
    RefundService refunds(){configure();return refunds;}
    /** @return 已配置的微信支付回调验签解析器 */
    NotificationParser parser(){configure();return parser;}
}
