# Adaptive Circuit Breaker Implementation

This document describes the implementation of RFC-0010: Adaptive Circuit Breaker Limits for Elasticsearch.

## Overview

The adaptive circuit breaker automatically adjusts memory limits based on historical usage patterns, replacing fixed limits with intelligent, self-tuning constraints that maximize resource utilization while maintaining stability.

## Implementation Status

✅ **Phase 1: Core Infrastructure (Completed)**

This implementation provides the foundation for adaptive circuit breaker limits:

### Components Implemented

1. **CircularBuffer** (`CircularBuffer.java`)
   - Fixed-size ring buffer for efficient historical data storage
   - Maintains up to 2016 snapshots (7 days at 5-minute intervals)
   - Thread-safe operations for concurrent access

2. **MemorySnapshot** (`MemorySnapshot.java`)
   - Immutable record of memory usage at a point in time
   - Tracks request breaker, fielddata breaker, and total heap usage
   - Records circuit breaker trip events

3. **MemoryUsageStats** (`MemoryUsageStats.java`)
   - Statistical analysis results (P50, P95, P99 percentiles)
   - Trip counting over 24h and 7d periods
   - Trend detection (INCREASING, STABLE, DECREASING)

4. **MemoryUsageStatsCollector** (`MemoryUsageStatsCollector.java`)
   - Periodic collection of memory snapshots
   - Percentile calculation for historical data
   - Trend analysis using quarter-based comparison

5. **AdaptiveCircuitBreakerService** (`AdaptiveCircuitBreakerService.java`)
   - Extends HierarchyCircuitBreakerService
   - Scheduled collection and adjustment tasks
   - Configurable safety margins and adjustment rates
   - Per-breaker enable/disable controls

6. **AdaptiveCircuitBreakerStats** (`AdaptiveCircuitBreakerStats.java`)
   - Monitoring and observability statistics
   - XContent serialization for REST API exposure
   - Tracks adjustments, recommendations, and headroom utilization

### Configuration Settings

All settings are registered in `ClusterSettings.java` and are dynamically updatable:

**Global Settings:**
- `indices.breaker.adaptive.enabled` (default: false)
- `indices.breaker.adaptive.adjustment_interval` (default: 5m)
- `indices.breaker.adaptive.collection_interval` (default: 1m)
- `indices.breaker.adaptive.safety_margin` (default: 1.25)
- `indices.breaker.adaptive.max_adjustment_rate` (default: 0.1)

**Per-Breaker Settings:**
- `indices.breaker.request.adaptive` (default: true)
- `indices.breaker.request.min_limit` (default: 40%)
- `indices.breaker.request.max_limit` (default: 80%)
- `indices.breaker.fielddata.adaptive` (default: true)
- `indices.breaker.fielddata.min_limit` (default: 30%)
- `indices.breaker.fielddata.max_limit` (default: 60%)

### Test Coverage

Three comprehensive test suites ensure correctness:

1. **CircularBufferTests** (`CircularBufferTests.java`)
   - Empty buffer behavior
   - Circular overwriting when full
   - Clear and capacity management
   - Multi-cycle operations

2. **MemoryUsageStatsCollectorTests** (`MemoryUsageStatsCollectorTests.java`)
   - Collection and analysis workflow
   - Empty data handling
   - History size limits
   - Null safety

3. **AdaptiveCircuitBreakerServiceTests** (`AdaptiveCircuitBreakerServiceTests.java`)
   - Enable/disable toggling
   - Dynamic settings updates
   - Adjustment logic with sufficient data
   - Task lifecycle management

### Documentation

- User-facing documentation: `docs/reference/modules/adaptive-circuit-breaker.asciidoc`
- Configuration examples (conservative, aggressive, selective)
- Monitoring and troubleshooting guidance
- Best practices for production deployment

## Algorithm

The adaptive adjustment algorithm:

```
1. Collect memory snapshot every 1 minute (default)
2. Every 5 minutes (default), analyze historical data:
   - Calculate P99 usage from last 2000+ snapshots
   - Apply safety margin: optimal_limit = P99 × 1.25
   - Adjust for recent trips: if trips_24h > 0, reduce by 10%
   - Adjust for trend: if increasing, add 10% headroom
3. Gradually move toward optimal:
   - new_limit = current + (optimal - current) × 0.1
   - Only adjust if change > 5%
4. Enforce constraints:
   - Clamp to [min_limit, max_limit]
   - Respect per-breaker enable/disable flags
```

## Safety Mechanisms

1. **Gradual Adjustment**: Max 10% change per interval prevents shock
2. **Safety Margins**: 25% buffer above P99 prevents edge case trips
3. **Conservative on Trips**: Automatically reduces aggressiveness when trips occur
4. **Configurable Bounds**: Min/max limits prevent runaway adjustments
5. **Per-Breaker Control**: Can disable adaptive mode for individual breakers
6. **Learning Period**: Requires minimum 10 data points before adjusting

## Usage Example

```bash
# Enable adaptive circuit breakers
PUT /_cluster/settings
{
  "persistent": {
    "indices.breaker.adaptive.enabled": true,
    "indices.breaker.adaptive.safety_margin": 1.25,
    "indices.breaker.request.max_limit": "75%"
  }
}

# Monitor adjustments in logs
# Look for messages like:
# "Adjusted request breaker from 19.2GB (60.0%) to 20.5GB (64.1%)
#  based on p99=15.8GB, trips=0"
```

## Future Enhancements (Not in This Implementation)

These are planned for future phases but not included in this initial implementation:

### Phase 2: Advanced Learning
- Pattern-based adjustment (daily/weekly cycles)
- Predictive limit adjustment based on time of day
- Load-aware tuning (CPU, query rate, indexing rate)
- Machine learning for anomaly detection

### Phase 3: Monitoring & Observability
- REST API endpoint: `GET /_nodes/stats/breaker/adaptive`
- Metrics for trips prevented
- Headroom utilization tracking
- Adjustment history in node stats

### Phase 4: Production Hardening
- Rollback mechanism for regression detection
- A/B testing framework for tuning
- Chaos engineering test suite
- Performance impact analysis

## Files Changed/Created

### New Files
- `server/src/main/java/org/elasticsearch/indices/breaker/CircularBuffer.java`
- `server/src/main/java/org/elasticsearch/indices/breaker/MemorySnapshot.java`
- `server/src/main/java/org/elasticsearch/indices/breaker/MemoryUsageStats.java`
- `server/src/main/java/org/elasticsearch/indices/breaker/MemoryUsageStatsCollector.java`
- `server/src/main/java/org/elasticsearch/indices/breaker/AdaptiveCircuitBreakerService.java`
- `server/src/main/java/org/elasticsearch/indices/breaker/AdaptiveCircuitBreakerStats.java`
- `server/src/test/java/org/elasticsearch/indices/breaker/CircularBufferTests.java`
- `server/src/test/java/org/elasticsearch/indices/breaker/MemoryUsageStatsCollectorTests.java`
- `server/src/test/java/org/elasticsearch/indices/breaker/AdaptiveCircuitBreakerServiceTests.java`
- `docs/reference/modules/adaptive-circuit-breaker.asciidoc`

### Modified Files
- `server/src/main/java/org/elasticsearch/common/settings/ClusterSettings.java` (added adaptive settings)

## Integration Points

To fully integrate the adaptive circuit breaker service, additional changes would be needed:

1. **Node Module**: Wire up `AdaptiveCircuitBreakerService` in node construction
2. **REST API**: Add handlers for adaptive stats endpoints
3. **Metrics**: Integrate with Elasticsearch metrics/telemetry
4. **Lifecycle**: Ensure proper startup/shutdown in cluster lifecycle

These integration points are intentionally left for follow-up work to keep this implementation focused on the core adaptive logic.

## Testing Strategy

### Unit Tests (Implemented)
- Component-level testing of CircularBuffer, StatsCollector, and Service
- Mockito for dependency injection in tests
- Edge case coverage (empty data, null handling, bounds)

### Integration Tests (Recommended)
- End-to-end testing in a real cluster
- Load testing with variable workloads
- Chaos testing (kill nodes, inject failures)
- Long-running soak tests (7+ days)

### Performance Tests (Recommended)
- Overhead measurement for collection task
- Memory footprint of circular buffer
- Adjustment latency impact on requests

## Known Limitations

1. **Trip Detection**: Current implementation has simplified trip tracking
2. **Network Isolation**: No cross-node coordination of limits
3. **Cold Start**: Requires 7-14 days to learn patterns effectively
4. **Pattern Recognition**: Basic trend detection, not ML-based
5. **Parent Breaker**: Does not adjust parent breaker limit

## Deployment Recommendations

1. **Start Disabled**: Ship with adaptive mode disabled by default
2. **Gradual Rollout**: Enable on dev → staging → subset of prod → full prod
3. **Monitor Closely**: Watch for increased trips or memory issues
4. **Tune Conservatively**: Start with higher safety margins (1.3-1.5)
5. **Document Changes**: Log all limit adjustments for audit trail

## Success Metrics

Track these metrics to evaluate effectiveness:

- **Resource Utilization**: Heap usage should increase (more efficient)
- **Trip Reduction**: Fewer unnecessary trips in stable workloads
- **Throughput**: More queries served with same hardware
- **Stability**: No increase in OOM incidents
- **Adoption**: Usage rate in production clusters

## References

- RFC: `rfcs/0010-adaptive-circuit-breaker-limits.md`
- Blog Post: `blog-posts/08-elasticsearch-memory-management-circuit-breakers.md`
- Elasticsearch Circuit Breaker Docs: https://www.elastic.co/guide/en/elasticsearch/reference/current/circuit-breaker.html
