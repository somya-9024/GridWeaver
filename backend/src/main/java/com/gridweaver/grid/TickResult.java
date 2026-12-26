package com.gridweaver.grid;

import com.gridweaver.model.AuditEvent;
import com.gridweaver.model.GridNode;
import com.gridweaver.model.PowerFlow;
import com.gridweaver.model.ZoneStats;
import java.util.List;

/** Everything a dashboard needs after one engine tick. */
public record TickResult(
    long ts,
    List<ZoneStats> zones,
    List<PowerFlow> flows,
    List<GridNode> changedNodes,
    List<AuditEvent> auditEvents,
    int totalNodes,
    long tickMicros) {}
