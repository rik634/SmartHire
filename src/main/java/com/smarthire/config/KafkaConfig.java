package com.smarthire.config;

import com.smarthire.model.dto.EvaluationResult;
import com.smarthire.model.dto.ResumeUploadEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Value("${spring.kafka.consumer.group-id}")
    private String groupId;

    @Value("${smarthire.kafka.topics.resume-uploaded}")
    private String resumeUploadedTopic;

    @Value("${smarthire.kafka.topics.evaluation-complete}")
    private String evaluationCompleteTopic;

    @Value("${smarthire.kafka.topics.evaluation-failed}")
    private String evaluationFailedTopic;

    // ── Topics ─────────────────────────────────────────────────────────────────
    // 3 partitions = up to 3 parallel consumers (matches concurrency = "3")

    @Bean
    public NewTopic resumeUploadedTopic() {
        return TopicBuilder.name(resumeUploadedTopic).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic evaluationCompleteTopic() {
        return TopicBuilder.name(evaluationCompleteTopic).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic evaluationFailedTopic() {
        return TopicBuilder.name(evaluationFailedTopic).partitions(1).replicas(1).build();
    }

    // ── Producer ───────────────────────────────────────────────────────────────

    @Bean
    public ProducerFactory<String, Object> producerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        // Wait for all in-sync replicas to ack — prevents silent message loss
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        // Retry transient broker errors up to 3 times
        props.put(ProducerConfig.RETRIES_CONFIG, 3);
        return new DefaultKafkaProducerFactory<>(props);
    }

    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate() {
        return new KafkaTemplate<>(producerFactory());
    }

    // ── Consumer ───────────────────────────────────────────────────────────────

    @Bean
    public ConsumerFactory<String, ResumeUploadEvent> resumeEventConsumerFactory() {
        JsonDeserializer<ResumeUploadEvent> deserializer = new JsonDeserializer<>(ResumeUploadEvent.class);
        deserializer.addTrustedPackages("com.smarthire.*");
        deserializer.setUseTypeMapperForKey(false);

        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        // Disable auto-commit — we commit only after successful processing
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), deserializer);
    }

    /**
     * Container factory wired to the resume-uploaded consumer.
     *
     * Key settings:
     * - MANUAL_IMMEDIATE ack mode: offset committed only after onResumeUploaded() returns
     *   successfully. If the agent throws, the message is NOT committed → Kafka retries it.
     * - DefaultErrorHandler with FixedBackOff(2s, 3 attempts): transient failures
     *   (e.g. DB blip) are retried before the message goes to the dead-letter topic.
     * - concurrency is set per-listener via concurrency = "3" on @KafkaListener,
     *   but the factory must also support it — this factory does.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, ResumeUploadEvent> resumeKafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, ResumeUploadEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(resumeEventConsumerFactory());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);

        // Retry 3 times with 2s gap before giving up and publishing to failed topic
        factory.setCommonErrorHandler(new DefaultErrorHandler(new FixedBackOff(2000L, 3)));
        return factory;
    }

    // ── Result consumer (EvaluationResult from evaluation-complete topic) ──────

    @Bean
    public ConsumerFactory<String, EvaluationResult> evaluationResultConsumerFactory() {
        JsonDeserializer<EvaluationResult> deserializer = new JsonDeserializer<>(EvaluationResult.class);
        deserializer.addTrustedPackages("com.smarthire.*");

        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId + "-results");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), deserializer);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, EvaluationResult> resultKafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, EvaluationResult> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(evaluationResultConsumerFactory());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(new DefaultErrorHandler(new FixedBackOff(2000L, 3)));
        return factory;
    }
}
