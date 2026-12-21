package com.storeplanning.invplan.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class CalcPublisher {
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;

    public CalcPublisher(RabbitTemplate rabbit, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.mapper = mapper;
    }

    public void sendRequest(CalcMessages.Request r) {
        send(RabbitTopology.REQUEST_KEY, CalcMessages.requestId(r.batchNo()), r);
    }

    public void sendResult(CalcMessages.Result r) {
        send(RabbitTopology.RESULT_KEY, CalcMessages.resultId(r.batchNo()), r);
    }

    private void send(String key, String messageId, Object body) {
        MessageProperties props = new MessageProperties();
        props.setMessageId(messageId);
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        try {
            rabbit.send(RabbitTopology.EXCHANGE, key, new Message(mapper.writeValueAsBytes(body), props));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
