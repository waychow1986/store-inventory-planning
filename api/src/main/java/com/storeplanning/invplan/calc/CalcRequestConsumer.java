package com.storeplanning.invplan.calc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.messaging.CalcPublisher;
import com.storeplanning.invplan.messaging.RabbitTopology;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** 计算消费者：QUEUED→RUNNING，按锁定版本计算，结果作为消息发出；出错立即发失败结果（计划 5.3、D-17）。 */
@Component
public class CalcRequestConsumer {
    private static final Logger log = LoggerFactory.getLogger(CalcRequestConsumer.class);
    private final ObjectMapper mapper;
    private final BatchRepository batches;
    private final CalcService calc;
    private final CalcPublisher publisher;
    private final CalcHold hold;
    private final Clock clock;

    public CalcRequestConsumer(ObjectMapper mapper, BatchRepository batches, CalcService calc, CalcPublisher publisher, CalcHold hold,
                               Clock clock) {
        this.mapper = mapper;
        this.batches = batches;
        this.calc = calc;
        this.publisher = publisher;
        this.hold = hold;
        this.clock = clock;
    }

    @RabbitListener(queues = RabbitTopology.REQUEST_QUEUE, id = "calc-request")
    public void onRequest(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        CalcMessages.Request req;
        try {
            req = mapper.readValue(message.getBody(), CalcMessages.Request.class);
        } catch (IOException e) {
            log.error("计算请求无法解析，已转入死信队列");
            channel.basicReject(tag, false);
            return;
        }
        if (batches.markRunning(req.batchId()) == 0) {
            log.info("批次 {} 不在排队中，忽略计算请求", req.batchNo());
            channel.basicAck(tag, false);
            return;
        }
        try {
            hold.awaitRelease(req.batchNo());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            CalcMessages.Result result = calc.compute(req.batchId(), req.batchNo(), req.paramVersionNo(), LocalDate.parse(req.calcDate()));
            publisher.sendResult(result);
            channel.basicAck(tag, false);
            log.info("批次 {} 计算完成，{} 条建议，结果已发出", req.batchNo(), result.items().size());
        } catch (RuntimeException e) {
            log.error("批次 {} 计算出错（{}）", req.batchNo(), e.getClass().getSimpleName());
            fail(req, channel, tag);
        }
    }

    private void fail(CalcMessages.Request req, Channel channel, long tag) throws IOException {
        try {
            publisher.sendResult(new CalcMessages.Result(req.batchId(), req.batchNo(), req.paramVersionNo(), "FAILED", "CALC_ERROR", List.of()));
            channel.basicAck(tag, false);
            return;
        } catch (RuntimeException sendError) {
            log.error("批次 {} 的失败结果发送失败（{}），改为直接置为失败", req.batchNo(), sendError.getClass().getSimpleName());
        }
        try {
            batches.markFailed(req.batchId(), "CALC_ERROR", clock.instant());
            channel.basicAck(tag, false);
        } catch (RuntimeException dbError) {
            log.error("批次 {} 无法置为失败（{}），请求转入死信队列，由超时兜底", req.batchNo(), dbError.getClass().getSimpleName());
            channel.basicReject(tag, false);
        }
    }
}
