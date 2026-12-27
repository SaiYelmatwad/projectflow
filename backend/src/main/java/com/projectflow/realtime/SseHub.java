package com.projectflow.realtime;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Connections held by this instance only. */
@Component
public class SseHub {
    private final Map<UUID, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID workflowId) {
        // Short timeout: reconnecting re-checks the token and membership.
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(5).toMillis());
        emitters.compute(workflowId, (id, set) -> {
            Set<SseEmitter> target = set == null ? ConcurrentHashMap.newKeySet() : set;
            target.add(emitter);
            return target;
        });
        emitter.onCompletion(() -> remove(workflowId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> remove(workflowId, emitter));
        send(workflowId, emitter, SseEmitter.event().comment("connected"));
        return emitter;
    }

    public void broadcast(WorkflowChanged event) {
        for (SseEmitter emitter : emitters.getOrDefault(event.workflowId(), Set.of())) {
            send(event.workflowId(), emitter, SseEmitter.event().name("workflow-changed").data(event));
        }
    }

    @Scheduled(fixedDelay = 20_000)
    public void heartbeat() {
        emitters.forEach((id, set) -> set.forEach(e -> send(id, e, SseEmitter.event().comment("ping"))));
    }

    private void send(UUID workflowId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            remove(workflowId, emitter);
        }
    }

    private void remove(UUID workflowId, SseEmitter emitter) {
        emitters.computeIfPresent(workflowId, (id, set) -> {
            set.remove(emitter);
            return set.isEmpty() ? null : set;
        });
    }
}
