package com.storeplanning.invplan.calc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.batch.BatchService;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.messaging.RabbitTopology;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 结果消费者：锁批次行，只在 RUNNING 时写入（重复送达、迟到结果都被丢弃），已有建议从不被改写（AC13、FR-056）。 */
@Component
public class CalcResultConsumer {
    private static final Logger log = LoggerFactory.getLogger(CalcResultConsumer.class);
    private final ObjectMapper mapper;
    private final BatchRepository batches;
    private final BatchService batchService;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CalcResultConsumer(ObjectMapper mapper, BatchRepository batches, BatchService batchService, JdbcTemplate jdbc,
                              TransactionTemplate tx, Clock clock) {
        this.mapper = mapper;
        this.batches = batches;
        this.batchService = batchService;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    enum Handled { WRITTEN, DROPPED, TIMED_OUT, FAILED, DUPLICATE }

    @RabbitListener(queues = RabbitTopology.RESULT_QUEUE, id = "calc-result")
    public void onResult(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        CalcMessages.Result res;
        try {
            res = mapper.readValue(message.getBody(), CalcMessages.Result.class);
        } catch (IOException e) {
            log.error("计算结果无法解析，已转入死信队列");
            channel.basicReject(tag, false);
            return;
        }
        try {
            Handled h = handle(res);
            channel.basicAck(tag, false);
            log.info("批次 {} 的计算结果：{}", res.batchNo(), h);
        } catch (DuplicateKeyException e) {
            channel.basicAck(tag, false);
            log.info("批次 {} 的计算结果重复，已忽略", res.batchNo());
        } catch (RuntimeException e) {
            log.error("批次 {} 的计算结果写入失败（{}），结果转入死信队列", res.batchNo(), e.getClass().getSimpleName());
            try {
                batches.markFailed(res.batchId(), "CALC_ERROR", clock.instant());
            } catch (RuntimeException ignored) {
                log.error("批次 {} 无法置为失败，由超时兜底", res.batchNo());
            }
            channel.basicReject(tag, false);
        }
    }

    Handled handle(CalcMessages.Result res) {
        return tx.execute(s -> {
            Optional<BatchRow> b = batches.findByIdForUpdate(res.batchId());
            if (b.isEmpty() || !"RUNNING".equals(b.get().status())) {
                return Handled.DROPPED;
            }
            Instant now = clock.instant();
            if (now.isAfter(b.get().startedAt().plus(batchService.timeout()))) {
                batches.markFailed(res.batchId(), "TIMEOUT", now);
                return Handled.TIMED_OUT;
            }
            if (!"SUCCEEDED".equals(res.outcome())) {
                batches.markFailed(res.batchId(), "CALC_ERROR", now);
                return Handled.FAILED;
            }
            jdbc.batchUpdate("INSERT INTO suggestion (batch_id, store_code, product_code, current_stock, forecast_from, forecast_to,"
                            + " forecast_sum, avg_daily_demand, safety_days, cycle_days, moq, suggested_stock, suggested_qty, moq_applied,"
                            + " status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')",
                    res.items().stream().map(i -> new Object[] {res.batchId(), i.storeCode(), i.productCode(), i.currentStock(),
                            Date.valueOf(LocalDate.parse(i.forecastFrom())), Date.valueOf(LocalDate.parse(i.forecastTo())), i.forecastSum(),
                            new BigDecimal(i.avgDailyDemand()), i.safetyDays(), i.cycleDays(), i.moq(), i.suggestedStock(),
                            i.suggestedQty(), i.moqApplied()}).toList());
            batches.markSucceeded(res.batchId(), res.items().size(), now);
            return Handled.WRITTEN;
        });
    }
}
