package cn.zhenyuan.carmember;

import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.exc.JsonNodeException;

/**
 * 表示可以安全返回给 API 调用方的业务异常。
 *
 * <p>异常中的状态码决定 HTTP 响应状态，消息用于向调用方说明可处理的失败原因。
 * 不应把数据库语句、密钥、堆栈或其他内部实现细节放入消息中。</p>
 */
class ApiProblem extends RuntimeException {

    /** 要返回给调用方的 HTTP 状态码。 */
    final int status;

    /**
     * 创建业务异常。
     *
     * @param status  HTTP 状态码
     * @param message 可以安全展示给调用方的错误信息
     */
    ApiProblem(int status, String message) {
        super(message);
        this.status = status;
    }

    /**
     * 断言请求条件成立，否则按参数错误拒绝请求。
     *
     * @param condition 必须满足的条件
     * @param message   条件不满足时返回的提示
     * @throws ApiProblem 条件不满足时抛出状态码为 400 的业务异常
     */
    static void require(boolean condition, String message) {
        if (!condition) {
            throw new ApiProblem(400, message);
        }
    }
}

/**
 * 将控制器异常转换为稳定且不泄露内部信息的 JSON 响应。
 *
 * <p>所有响应至少包含 {@code message} 字段。未预期异常会记录完整服务端日志，
 * 但客户端只收到通用提示和由请求过滤器生成的 requestId，便于排查问题。</p>
 */
@RestControllerAdvice
class ApiErrors {
    private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

    /** 将缺失参数、类型不匹配和 JSON 节点转换失败统一映射为 400。 */
    @ExceptionHandler({
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class,
        JsonNodeException.class
    })
    ResponseEntity<Map<String, String>> invalidParameter(Exception error) {
        return ResponseEntity.badRequest()
            .body(Map.of("message", "请求参数格式不正确"));
    }

    /**
     * 处理缺失的必需请求头。
     *
     * <p>缺少 Authorization 表示尚未登录，返回 401；微信支付签名头等其他
     * 必需请求头缺失属于请求格式错误，返回 400。</p>
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<Map<String, String>> missingHeader(
            MissingRequestHeaderException error) {
        if ("Authorization".equalsIgnoreCase(error.getHeaderName())) {
            return ResponseEntity.status(401)
                .body(Map.of("message", "请先登录"));
        }

        return ResponseEntity.badRequest()
            .body(Map.of("message", "缺少必要请求头"));
    }

    /** 将不存在的静态资源或路由映射为 404。 */
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, String>> missingResource(Exception error) {
        return ResponseEntity.status(404)
            .body(Map.of("message", "资源不存在"));
    }

    /** 将路由存在但 HTTP 方法不受支持的请求映射为 405。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, String>> invalidMethod(Exception error) {
        return ResponseEntity.status(405)
            .body(Map.of("message", "请求方法不支持"));
    }

    /** 数据库连接或事务无法建立时返回临时不可用状态。 */
    @ExceptionHandler(CannotCreateTransactionException.class)
    ResponseEntity<Map<String, String>> databaseUnavailable() {
        return ResponseEntity.status(503)
            .body(Map.of("message", "数据库连接暂不可用，请联系管理员核对连接配置"));
    }

    /** 唯一约束、外键约束等数据完整性冲突统一映射为 409。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> constraint() {
        return ResponseEntity.status(409)
            .body(Map.of("message", "记录重复或关联对象无效，请刷新后检查输入"));
    }

    /** 悲观锁竞争失败时提示调用方保留原请求编号重试。 */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    ResponseEntity<Map<String, String>> busy() {
        return ResponseEntity.status(409)
            .body(Map.of("message", "数据正在被处理，请保留原请求编号重试"));
    }

    /** 按业务异常携带的状态码和安全消息构造响应。 */
    @ExceptionHandler(ApiProblem.class)
    ResponseEntity<Map<String, String>> handle(ApiProblem error) {
        return ResponseEntity.status(error.status)
            .body(Map.of("message", error.getMessage()));
    }

    /** 将无法解析的请求体映射为 400。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> handleUnreadable(
            HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest()
            .body(Map.of("message", "请求内容不是有效的JSON"));
    }

    /**
     * 捕获其他未预期异常。
     *
     * <p>服务端日志保留异常堆栈，响应不回显异常消息，以防泄露内部实现。</p>
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> unexpected(Exception error) {
        String requestId = Objects.toString(MDC.get("requestId"), "");
        LOG.error("未处理的服务异常 requestId={}", requestId, error);

        return ResponseEntity.internalServerError().body(Map.of(
            "message", "服务暂时不可用，请提供请求编号联系管理员",
            "requestId", requestId
        ));
    }
}
