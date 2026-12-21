package com.storeplanning.invplan.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 交换机 invplan.calc（direct）、请求/结果队列及死信队列，均持久化。 */
@Configuration
public class RabbitTopology {
    public static final String EXCHANGE = "invplan.calc";
    public static final String DLX = "invplan.calc.dlx";
    public static final String REQUEST_QUEUE = "invplan.calc.request";
    public static final String RESULT_QUEUE = "invplan.calc.result";
    public static final String REQUEST_DLQ = "invplan.calc.request.dlq";
    public static final String RESULT_DLQ = "invplan.calc.result.dlq";
    public static final String REQUEST_KEY = "request";
    public static final String RESULT_KEY = "result";

    @Bean
    public Declarables calcTopology() {
        DirectExchange ex = new DirectExchange(EXCHANGE, true, false);
        DirectExchange dlx = new DirectExchange(DLX, true, false);
        Queue request = QueueBuilder.durable(REQUEST_QUEUE).deadLetterExchange(DLX).deadLetterRoutingKey(REQUEST_DLQ).build();
        Queue result = QueueBuilder.durable(RESULT_QUEUE).deadLetterExchange(DLX).deadLetterRoutingKey(RESULT_DLQ).build();
        Queue requestDlq = QueueBuilder.durable(REQUEST_DLQ).build();
        Queue resultDlq = QueueBuilder.durable(RESULT_DLQ).build();
        Binding b1 = BindingBuilder.bind(request).to(ex).with(REQUEST_KEY);
        Binding b2 = BindingBuilder.bind(result).to(ex).with(RESULT_KEY);
        Binding b3 = BindingBuilder.bind(requestDlq).to(dlx).with(REQUEST_DLQ);
        Binding b4 = BindingBuilder.bind(resultDlq).to(dlx).with(RESULT_DLQ);
        return new Declarables(ex, dlx, request, result, requestDlq, resultDlq, b1, b2, b3, b4);
    }
}
