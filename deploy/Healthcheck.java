import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Docker 容器健康检查入口。
 *
 * <p>仅访问容器内部的就绪探针；HTTP 200 表示应用及数据库均可用，
 * 其他状态、超时或网络异常均返回非零退出码。</p>
 */
public final class Healthcheck {

    private static final URI READY_ENDPOINT = URI.create("http://127.0.0.1:8080/health/ready");

    private Healthcheck() {
    }

    public static void main(String[] args) {
        try {
            var client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
            var request = HttpRequest.newBuilder(READY_ENDPOINT)
                .timeout(Duration.ofSeconds(3))
                .GET()
                .build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            System.exit(status == 200 ? 0 : 1);
        } catch (Exception ignored) {
            System.exit(1);
        }
    }
}
