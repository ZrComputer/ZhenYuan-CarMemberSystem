package cn.zhenyuan.carmember;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 后台定时任务开关。
 *
 * <p>维护进程永不启用调度；Web 进程仅在 {@code car.jobs.enabled=true} 时启用。
 * 配置缺失时沿用历史行为，默认开启。</p>
 */
@Configuration
@org.springframework.context.annotation.Profile("!maintenance")
@EnableScheduling
@ConditionalOnProperty(name = "car.jobs.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfiguration { }
