package com.projectflow.realtime;

import java.util.List;
import java.util.UUID;

/** A change notification. Clients refetch state; the event is not the source of truth. */
public record WorkflowChanged(UUID workflowId, String type, List<UUID> taskIds) {}
