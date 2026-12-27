package com.projectflow.realtime;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * After commit: evict the cache, then fan out through Redis. If Redis is unavailable,
 * deliver to this instance's clients directly. The listener container is managed here,
 * not as a bean, so that the application can start while Redis is down.
 */
@Component
public class EventBridge {
    private static final Logger log = LoggerFactory.getLogger(EventBridge.class);
    private static final String CHANNEL = "projectflow.events";

    private final RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    private final RedisConnectionFactory factory;
    private final StringRedisTemplate redis;
    private final GraphCache cache;
    private final SseHub hub;
    private final JsonMapper json;

    public EventBridge(RedisConnectionFactory factory, StringRedisTemplate redis, GraphCache cache,
                       SseHub hub, JsonMapper json) {
        this.factory = factory;
        this.redis = redis;
        this.cache = cache;
        this.hub = hub;
        this.json = json;
    }

    @PostConstruct
    void init() {
        container.setConnectionFactory(factory);
        container.addMessageListener(
                (message, pattern) -> hub.broadcast(json.readValue(message.getBody(), WorkflowChanged.class)),
                ChannelTopic.of(CHANNEL));
        container.afterPropertiesSet();
    }

    @Scheduled(fixedDelay = 10_000)
    void ensureSubscribed() {
        if (container.isListening()) return;
        try {
            if (!container.isRunning()) container.start();
        } catch (RuntimeException e) {
            log.warn("Redis subscription unavailable, will retry: {}", e.getMessage());
            container.stop();
        }
    }

    @TransactionalEventListener
    public void afterCommit(WorkflowChanged event) {
        cache.evict(event.workflowId());
        boolean published = false;
        try {
            redis.convertAndSend(CHANNEL, json.writeValueAsString(event));
            published = true;
        } catch (RuntimeException e) {
            log.warn("Redis publish failed: {}", e.getMessage());
        }
        if (!published || !container.isListening()) hub.broadcast(event);
    }

    @PreDestroy
    void shutdown() throws Exception {
        container.destroy();
    }
}
