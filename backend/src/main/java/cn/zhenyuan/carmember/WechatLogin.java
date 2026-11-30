package cn.zhenyuan.carmember;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.JacksonException;

/** 使用微信 {@code jscode2session} 接口把一次性登录 code 换取 OpenID。 */
@Component
class WechatLogin {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String appId;
    private final String secret;

    WechatLogin(ObjectMapper mapper, @Value("${car.wechat.appid}") String appId, @Value("${car.wechat.secret}") String secret) {
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(4));
        timeouts.setReadTimeout(Duration.ofSeconds(6));
        this.client = RestClient.builder().baseUrl("https://api.weixin.qq.com").requestFactory(timeouts).build();
        this.mapper = mapper;
        this.appId = appId;
        this.secret = secret;
    }

    /**
     * 在服务端向微信交换用户身份。
     *
     * @param code 小程序 {@code wx.login} 返回的一次性凭证
     * @return 微信 OpenID；AppSecret 不会返回客户端
     */
    String exchange(String code) {
        ApiProblem.require(code != null && code.matches("[A-Za-z0-9_-]{1,128}"), "微信登录凭证无效");
        if (appId.isBlank() || secret.isBlank()) throw new ApiProblem(503, "门店尚未配置微信登录");
        try {
            String json = client.get().uri(b -> b.path("/sns/jscode2session")
                .queryParam("appid", appId).queryParam("secret", secret).queryParam("js_code", code)
                .queryParam("grant_type", "authorization_code").build()).retrieve().body(String.class);
            if (json == null) throw new ApiProblem(502, "微信登录服务未返回数据");
            var result = mapper.readTree(json);
            String openId = result.path("openid").asString("");
            if (openId.isBlank()) throw new ApiProblem(401, "微信登录凭证已失效，请重试");
            return openId;
        } catch (RestClientException | JacksonException e) {
            throw new ApiProblem(502, "暂时无法连接微信登录服务");
        }
    }
}
