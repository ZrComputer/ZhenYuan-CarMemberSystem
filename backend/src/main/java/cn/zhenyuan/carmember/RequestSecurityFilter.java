package cn.zhenyuan.carmember;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * 为所有请求统一设置安全响应头、请求编号、来源检查和登录限流。
 *
 * <p>还会阻止尚未修改初始密码的工作账号执行后台写操作。完整请求日志只记录
 * 方法、路径、状态和耗时，不记录 Authorization、密码或请求体。</p>
 */
@Component
class RequestSecurityFilter extends OncePerRequestFilter {
    /** 单个来源在一分钟窗口内的登录请求计数。 */
    private record Window(long minute, AtomicInteger count) { }
    private final ConcurrentHashMap<String, Window> attempts = new ConcurrentHashMap<>();
    private final Accounts accounts;
    private final WebAccounts users;
    private final Environment env;
    private final ObjectMapper json;

    RequestSecurityFilter(Accounts accounts, WebAccounts users, Environment env, ObjectMapper json) {
        this.accounts=accounts; this.users=users; this.env=env; this.json=json;
    }

    /** 执行请求级安全检查；拒绝响应同时返回可用于日志定位的 requestId。 */
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id=UUID.randomUUID().toString();
        response.setHeader("X-Request-Id",id);
        response.setHeader("X-Content-Type-Options","nosniff");
        response.setHeader("X-Frame-Options","DENY");
        response.setHeader("Referrer-Policy","same-origin");
        response.setHeader("Content-Security-Policy","default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'");
        if(request.isSecure()) response.setHeader("Strict-Transport-Security","max-age=31536000");
        if(request.getRequestURI().startsWith("/api/")) response.setHeader("Cache-Control","no-store");
        MDC.put("requestId",id);
        long start=System.nanoTime();
        try {
            String path=request.getRequestURI();
            if(request.getContentLengthLong()>1_048_576) { fail(response,413,"请求内容过大",id);return; }
            if(path.equals("/api/manage/login") || path.equals("/api/login")) {
                long minute=System.currentTimeMillis()/60000;
                if(attempts.size()>10000) attempts.entrySet().removeIf(entry->entry.getValue().minute()<minute);
                if(attempts.size()>10000) { fail(response,429,"请求过于频繁，请稍后再试",id);return; }
                Window window=attempts.compute(request.getRemoteAddr(),(key,old)->old==null||old.minute()!=minute?new Window(minute,new AtomicInteger()):old);
                if(window.count().incrementAndGet()>30) { response.setHeader("Retry-After","60");fail(response,429,"登录请求过于频繁，请稍后再试",id);return; }
            }
            boolean mutation=java.util.Set.of("POST","PUT","PATCH","DELETE").contains(request.getMethod());
            String origin=request.getHeader("Origin");
            if(mutation && origin!=null && !origin.isBlank()) {
                String local=request.getScheme()+"://"+request.getServerName()
                    + ((request.getServerPort()==80||request.getServerPort()==443)?"":":"+request.getServerPort());
                String configured=env.getProperty("car.public-url","").replaceAll("/+$","");
                if(!origin.equals(local) && !origin.equals(configured)) { fail(response,403,"请求来源不允许",id);return; }
            }
            if(mutation && path.startsWith("/api/manage/") && !path.equals("/api/manage/login") && !path.equals("/api/manage/password")
                    && request.getHeader("Authorization")!=null) {
                try {
                    var actor=accounts.resolve(request.getHeader("Authorization"));
                    if(users.mustChangePassword(actor.id())) { fail(response,403,"请先修改初始密码",id);return; }
                } catch(ApiProblem e) { fail(response,e.status,e.getMessage(),id);return; }
            }
            chain.doFilter(request,response);
        } finally {
            if(request.getRequestURI().startsWith("/api/")) LoggerFactory.getLogger(RequestSecurityFilter.class)
                .info("request={} method={} path={} status={} durationMs={}",id,request.getMethod(),request.getRequestURI(),response.getStatus(),(System.nanoTime()-start)/1_000_000);
            MDC.remove("requestId");
        }
    }

    /** 在过滤器阶段输出统一 JSON 错误，避免继续进入控制器。 */
    private void fail(HttpServletResponse response,int status,String message,String requestId) throws IOException {
        response.setStatus(status);response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(json.writeValueAsString(Map.of("message",message,"requestId",requestId)));
    }
}
