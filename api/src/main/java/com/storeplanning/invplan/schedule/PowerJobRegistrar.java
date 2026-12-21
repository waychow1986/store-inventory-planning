package com.storeplanning.invplan.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.config.AppProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tech.powerjob.client.PowerJobClient;
import tech.powerjob.common.enums.ExecuteType;
import tech.powerjob.common.enums.Protocol;
import tech.powerjob.common.enums.ProcessorType;
import tech.powerjob.common.enums.TimeExpressionType;
import tech.powerjob.common.request.http.SaveJobInfoRequest;
import tech.powerjob.common.response.JobInfoDTO;
import tech.powerjob.common.response.ResultDTO;
import tech.powerjob.worker.PowerJobSpringWorker;
import tech.powerjob.worker.common.PowerJobWorkerConfig;
import tech.powerjob.worker.common.constants.StoreStrategy;

/**
 * 启动后在后台向 PowerJob 注册（失败每 30 秒重试，不影响健康检查）：断言应用（不存在则以管理员账号创建）、
 * 按名称创建或更新定时任务、启动内嵌 worker（HTTP 协议，端口 27777）。
 */
@Component
public class PowerJobRegistrar implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(PowerJobRegistrar.class);
    private static final Duration RETRY = Duration.ofSeconds(30);
    private static final Duration ERROR_AFTER = Duration.ofMinutes(10);
    private final AppProperties.PowerJob cfg;
    private final ApplicationContext context;
    private final ObjectMapper mapper;
    private final Clock clock;
    private volatile boolean running;
    private volatile PowerJobClient client;
    private volatile Long jobId;
    private volatile PowerJobSpringWorker worker;
    private Thread thread;

    public PowerJobRegistrar(AppProperties props, ApplicationContext context, ObjectMapper mapper, Clock clock) {
        this.cfg = props.powerjob();
        this.context = context;
        this.mapper = mapper;
        this.clock = clock;
    }

    public boolean registered() {
        return client != null && jobId != null;
    }

    public Optional<PowerJobClient> client() {
        return Optional.ofNullable(client);
    }

    public Optional<Long> jobId() {
        return Optional.ofNullable(jobId);
    }

    @Override
    public void start() {
        running = true;
        if (!cfg.enabled() || cfg.address() == null || cfg.address().isBlank()) {
            log.warn("未配置 PowerJob 地址，定时计算未注册");
            return;
        }
        thread = new Thread(this::loop, "powerjob-registrar");
        thread.setDaemon(true);
        thread.start();
    }

    private void loop() {
        Instant firstFailure = null;
        boolean errorLogged = false;
        while (running && !(registered() && worker != null)) {
            try {
                register();
                log.info("已在 PowerJob 注册定时任务 {}（{}）", cfg.jobName(), cfg.cron());
                return;
            } catch (Exception e) {
                Instant now = clock.instant();
                if (firstFailure == null) {
                    firstFailure = now;
                }
                if (!errorLogged && Duration.between(firstFailure, now).compareTo(ERROR_AFTER) >= 0) {
                    log.error("PowerJob 注册连续失败超过 10 分钟（{}）", e.getClass().getSimpleName());
                    errorLogged = true;
                } else {
                    log.warn("PowerJob 注册失败，{} 秒后重试（{}）", RETRY.toSeconds(), e.getClass().getSimpleName());
                }
                try {
                    Thread.sleep(RETRY.toMillis());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    synchronized void register() throws Exception {
        if (!registered()) {
            registerJob();
        }
        startWorker();
    }

    private void registerJob() throws Exception {
        PowerJobClient c;
        try {
            c = new PowerJobClient(cfg.address(), cfg.appName(), cfg.appPassword());
        } catch (Exception e) {
            if (!String.valueOf(e.getMessage()).contains("INVALID_APP")) {
                throw e;
            }
            log.info("PowerJob 中没有应用 {}，以管理员账号创建", cfg.appName());
            new PowerJobAdminApi(cfg.address(), mapper).createApp(cfg.adminUsername(), cfg.adminPassword(), cfg.appName(), cfg.appPassword());
            c = new PowerJobClient(cfg.address(), cfg.appName(), cfg.appPassword());
        }
        Long id = ensureJob(c);
        client = c;
        jobId = id;
    }

    private Long ensureJob(PowerJobClient c) {
        ResultDTO<List<JobInfoDTO>> all = c.fetchAllJob();
        if (!all.isSuccess()) {
            throw new IllegalStateException("无法读取 PowerJob 任务列表");
        }
        JobInfoDTO existing = all.getData() == null ? null
                : all.getData().stream().filter(j -> cfg.jobName().equals(j.getJobName())).findFirst().orElse(null);
        String processor = ScheduledCalcProcessor.class.getName();
        if (existing != null && cfg.cron().equals(existing.getTimeExpression()) && processor.equals(existing.getProcessorInfo())
                && Integer.valueOf(1).equals(existing.getStatus())) {
            return existing.getId();
        }
        SaveJobInfoRequest req = new SaveJobInfoRequest();
        if (existing != null) {
            req.setId(existing.getId());
        }
        req.setJobName(cfg.jobName());
        req.setJobDescription("每天定时计算库存计划（库存计划系统自动维护）");
        req.setTimeExpressionType(TimeExpressionType.CRON);
        req.setTimeExpression(cfg.cron());
        req.setExecuteType(ExecuteType.STANDALONE);
        req.setProcessorType(ProcessorType.BUILT_IN);
        req.setProcessorInfo(processor);
        req.setMaxInstanceNum(1);
        req.setInstanceRetryNum(0);
        req.setTaskRetryNum(0);
        req.setEnable(true);
        ResultDTO<Long> saved = c.saveJob(req);
        if (!saved.isSuccess()) {
            throw new IllegalStateException("无法保存 PowerJob 任务");
        }
        log.info("已{} PowerJob 任务 {}", existing == null ? "创建" : "更新", cfg.jobName());
        return saved.getData();
    }

    private void startWorker() throws Exception {
        if (worker != null) {
            return;
        }
        PowerJobWorkerConfig wc = new PowerJobWorkerConfig();
        wc.setAppName(cfg.appName());
        wc.setPort(cfg.workerPort());
        wc.setServerAddress(List.of(cfg.address()));
        wc.setProtocol(Protocol.HTTP);
        wc.setStoreStrategy(StoreStrategy.MEMORY);
        wc.setAllowLazyConnectServer(true);
        PowerJobSpringWorker w = new PowerJobSpringWorker(wc);
        w.setApplicationContext(context);
        w.afterPropertiesSet();
        worker = w;
        log.info("PowerJob worker 已启动，端口 {}", cfg.workerPort());
    }

    @Override
    public void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
        if (worker != null) {
            try {
                worker.destroy();
            } catch (Exception e) {
                log.warn("关闭 PowerJob worker 时出错（{}）", e.getClass().getSimpleName());
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** 立即运行一次定时任务（测试造数入口），返回 PowerJob 实例编号。 */
    public long runNow() {
        PowerJobClient c = client;
        Long id = jobId;
        if (c == null || id == null) {
            throw new IllegalStateException("PowerJob 尚未注册");
        }
        ResultDTO<Long> r = c.runJob(id, null, 0);
        if (!r.isSuccess()) {
            throw new IllegalStateException("PowerJob 未能运行任务");
        }
        return r.getData();
    }
}
