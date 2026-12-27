package com.projectflow.realtime;

import com.projectflow.workflow.Views.Graph;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Cache-aside. Every Redis failure degrades to a database read. */
@Component
public class GraphCache {
    private static final Logger log = LoggerFactory.getLogger(GraphCache.class);
    private static final Duration TTL = Duration.ofSeconds(30);

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    public GraphCache(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public Optional<Graph> get(UUID workflowId) {
        try {
            String value = redis.opsForValue().get(key(workflowId));
            return value == null ? Optional.empty() : Optional.of(json.readValue(value, Graph.class));
        } catch (RuntimeException e) {
            log.warn("Cache read failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public void put(Graph graph) {
        try {
            redis.opsForValue().set(key(graph.workflow().id()), json.writeValueAsString(graph), TTL);
        } catch (RuntimeException e) {
            log.warn("Cache write failed: {}", e.getMessage());
        }
    }

    public void evict(UUID workflowId) {
        try {
            redis.delete(key(workflowId));
        } catch (RuntimeException e) {
            log.warn("Cache eviction failed, entry expires within {}: {}", TTL, e.getMessage());
        }
    }

    private static String key(UUID id) {
        return "pf:graph:" + id;
    }
}
