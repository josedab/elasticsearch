# RFC-0010: Adaptive Circuit Breaker Limits

**Status**: Draft  
**Priority**: P1 (High)  
**Category**: Memory Management  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Replace fixed circuit breaker limits with adaptive limits that automatically adjust based on workload patterns, heap utilization trends, and historical memory usage, preventing OOM crashes while maximizing available resources for query processing.

## Motivation

### Current Fixed Limits Problem

From [`HierarchyCircuitBreakerService`](server/src/main/java/org/elasticsearch/indices/breaker/HierarchyCircuitBreakerService.java) analysis:

```java
// Fixed limits (immutable after startup)
FIELDDATA: 40% of heap
REQUEST: 60% of heap
PARENT: 95% of heap (real memory mode) or 70% (estimated)
```

**Problems**:

1. **Conservative defaults** leave resources unused
2. **Aggressive limits** cause unnecessary failures  
3. **One-size-fits-all** doesn't adapt to workload
4. **No learning** from historical patterns

### Real-World Scenarios

**Scenario 1: Over-Provisioned Cluster**
```
Heap: 32GB
REQUEST limit: 60% = 19.2GB
Actual usage: Peak 12GB (37.5% of heap)
Unused headroom: 7.2GB (22.5% wasted capacity)
```

**Impact**: Could serve 60% more queries, but circuit breaker prevents it.

**Scenario 2: Under-Provisioned Cluster**
```
Heap: 32GB
REQUEST limit: 60% = 19.2GB
Actual usage: Frequently trips at 19GB
Real issue: Queries are too complex, not heap size
```

**Impact**: Circuit breaker trips, but doesn't solve root cause.

**Scenario 3: Variable Workload**
```
Off-peak (night): REQUEST usage ~5GB
Peak (day): REQUEST usage ~18GB

Fixed limit: 19.2GB all the time
Better: Dynamic 10GB off-peak, 20GB peak
```

### Competitive Landscape

**PostgreSQL**: Auto-adjusting work_mem based on load  
**MongoDB**: Dynamic memory allocation based on working set  
**Elasticsearch**: Fixed limits (outdated approach)

---

## Detailed Design

### 1. Adaptive Limit Adjustment

```java
public class AdaptiveCircuitBreakerService extends HierarchyCircuitBreakerService {
    private final CircuitBreakerLimitsLearner learner;
    private final ScheduledExecutorService adjuster;
    
    public AdaptiveCircuitBreakerService(...) {
        super(...);
        
        // Adjust limits every 5 minutes
        adjuster.scheduleAtFixedRate(
            this::adjustLimits,
            5, 5, TimeUnit.MINUTES
        );
    }
    
    private void adjustLimits() {
        for (CircuitBreaker.Name breakerName : List.of(REQUEST, FIELDDATA)) {
            CircuitBreaker breaker = getBreaker(breakerName);
            MemoryUsageStats stats = learner.getStats(breakerName);
            
            double currentLimit = breaker.getLimit();
            double actualPeak = stats.getP99UsageBytes();
            double totalHeap = getTotalHeapBytes();
            
            // Calculate optimal limit with safety margin
            double optimalLimit = actualPeak * 1.25;  // 25% safety margin
            double optimalPercent = optimalLimit / totalHeap;
            
            // Adjust gradually (don't shock the system)
            double currentPercent = currentLimit / totalHeap;
            double newPercent = 0.9 * currentPercent + 0.1 * optimalPercent;  // 10% move
            
            // Clamp to reasonable range
            newPercent = Math.max(0.4, Math.min(0.8, newPercent));
            
            // Apply new limit
            if (Math.abs(newPercent - currentPercent) > 0.05) {  // 5% threshold
                updateBreakerLimit(breakerName, newPercent);
                logger.info("Adjusted {} breaker from {}% to {}% based on usage patterns",
                    breakerName, currentPercent * 100, newPercent * 100);
            }
        }
    }
}
```

### 2. Usage Statistics Collection

```java
public class MemoryUsageStatsCollector {
    private final CircularBuffer<MemorySnapshot> history;
    
    public static class MemorySnapshot {
        private final Instant timestamp;
        private final long requestBreakerBytes;
        private final long fielddataBreakerBytes;
        private final long totalHeapBytes;
        private final long usedHeapBytes;
        private final boolean wasTripped;
    }
    
    public void collect() {
        MemorySnapshot snapshot = new MemorySnapshot(
            Instant.now(),
            getBreaker(REQUEST).getUsed(),
            getBreaker(FIELDDATA).getUsed(),
            getTotalHeap(),
            getUsedHeap(),
            checkIfTripped()
        );
        
        history.add(snapshot);
    }
    
    public MemoryUsageStats analyze() {
        return new MemoryUsageStats(
            calculatePercentile(history, 0.50),  // P50
            calculatePercentile(history, 0.95),  // P95
            calculatePercentile(history, 0.99),  // P99
            countTrips(history),
            detectTrends(history)
        );
    }
}
```

### 3. Configuration

**Enable adaptive breakers**:
```bash
PUT /_cluster/settings
{
  "persistent": {
    "indices.breaker.adaptive.enabled": true,
    "indices.breaker.adaptive.adjustment_interval": "5m",
    "indices.breaker.adaptive.safety_margin": 1.25,
    "indices.breaker.adaptive.max_adjustment_rate": 0.1
  }
}
```

**Per-breaker configuration**:
```json
{
  "persistent": {
    "indices.breaker.request.adaptive": true,
    "indices.breaker.request.min_limit": "40%",
    "indices.breaker.request.max_limit": "80%",
    "indices.breaker.fielddata.adaptive": false
  }
}
```

### 4. Safety Mechanisms

**Conservative adjustment**:
```java
private double calculateSafeLimit(MemoryUsageStats stats) {
    double p99Usage = stats.getP99UsageBytes();
    double totalHeap = getTotalHeapBytes();
    
    // Start with p99 + safety margin
    double baseLimit = p99Usage * safetyMargin;
    
    // If circuit breaker has tripped recently, be more conservative
    if (stats.getTripsLast24h() > 0) {
        baseLimit *= 0.9;  // Reduce by 10%
    }
    
    // If no trips and consistent headroom, be more aggressive
    if (stats.getTripsLast7d() == 0 && p99Usage < baseLimit * 0.8) {
        baseLimit *= 1.1;  // Increase by 10%
    }
    
    return baseLimit;
}
```

**Gradual rollback on regression**:
```java
private void monitorAdjustmentImpact(String breakerName, double oldLimit, double newLimit) {
    // Track metrics for 15 minutes
    MemorySnapshot before = captureMetrics();
    Thread.sleep(15 * 60 * 1000);
    MemorySnapshot after = captureMetrics();
    
    // If more trips after adjustment, rollback
    if (after.trips > before.trips + 5) {
        logger.warn("Adaptive adjustment caused more trips, rolling back");
        updateBreakerLimit(breakerName, oldLimit);
    }
}
```

### 5. Load-Based Adjustment

```java
public class LoadAwareLimitAdjuster {
    
    public void adjustForLoad(ClusterLoad load) {
        double loadFactor = calculateLoadFactor(load);
        
        if (loadFactor > 0.9) {
            // High load - be conservative (prevent cascading failures)
            decreaseLimits(0.95);
        } else if (loadFactor < 0.5) {
            // Low load - be aggressive (utilize headroom)
            increaseLimits(1.05);
        }
    }
    
    private double calculateLoadFactor(ClusterLoad load) {
        return Math.max(
            load.getCpuPercent() / 100.0,
            load.getQueryRate() / maxQueryRate,
            load.getIndexingRate() / maxIndexingRate
        );
    }
}
```

---

## Drawbacks

1. **Unpredictability**: Limits change over time (users may not expect)
2. **Oscillation risk**: Limits may oscillate if not damped properly
3. **Learning period**: Requires 7-14 days to learn patterns
4. **Complexity**: More complex than fixed limits
5. **Monitoring**: Need to track limit changes and impacts
6. **Debugging**: Harder to debug when limits are dynamic

---

## Alternatives

### Alternative 1: Manual Tuning with Recommendations

**Approach**: Keep fixed limits, but recommend adjustments.

**Pros**: User maintains control  
**Cons**: Doesn't reduce operational burden

**Verdict**: Good as Phase 1 (advisory mode)

### Alternative 2: Workload Profiles

**Approach**: Pre-defined profiles (logs, search, analytics).

**Pros**: Simple, predictable  
**Cons**: Still not adapting to actual usage

**Verdict**: Complementary (profiles set initial limits)

### Alternative 3: Off-Heap Spillover

**Approach**: Spill to off-heap when breaker near limit.

**Pros**: Never trip breaker  
**Cons**: Off-heap access slower, complexity

**Verdict**: Complementary (RFC-0011)

---

## Unresolved Questions

1. **Adjustment frequency**: Every 5 minutes or adaptive based on volatility?
   - Proposed: 5 minutes default, increase for stable workloads

2. **Trip handling**: Should trips immediately trigger limit decrease?
   - Proposed: Yes, but gradually (avoid overreaction)

3. **Heap size changes**: How to handle when heap size changes (node restart)?
   - Proposed: Reset to defaults, re-learn

4. **Multi-breaker coordination**: Should parent breaker be adaptive?
   - Proposed: Yes, but conservatively (sum of children + buffer)

5. **User override**: Can users still set fixed limits?
   - Proposed: Yes, disable adaptive per-breaker

---

## Implementation Guidance

### Phase 1: Advisory Mode (4 weeks)

**Week 1-2**: Statistics collection
```java
- MemoryUsageStatsCollector
- Circular buffer for history
- Percentile calculation
```

**Week 3-4**: Recommendation engine
```java
- Analyze historical usage
- Recommend optimal limits
- Expose via API
```

### Phase 2: Auto-Adjustment (3 weeks)

**Week 5-6**: Adaptive adjustment
```java
- AdaptiveCircuitBreakerService
- Gradual limit adjustment
- Safety mechanisms
```

**Week 7**: Testing and validation
- Chaos engineering tests
- Load variation tests
- Regression detection

### Phase 3: Advanced Learning (3 weeks)

**Week 8-9**: Pattern-based adjustment
- Daily/weekly pattern detection
- Predictive limit adjustment
- Load-aware tuning

**Week 10**: Production validation
- Monitoring and alerting
- Documentation
- Rollout planning

---

## Success Metrics

1. **Resource utilization**: 15-25% better heap utilization
2. **Trip reduction**: 30-50% fewer circuit breaker trips
3. **Performance**: 10-20% more queries served (better resource use)
4. **Stability**: No increase in OOM incidents
5. **Adoption**: Enabled by default in Elasticsearch 9.1

---

## Monitoring

**Adaptive breaker dashboard**:
```bash
GET /_nodes/stats/breaker/adaptive

{
  "nodes": {
    "node-1": {
      "adaptive_breakers": {
        "request": {
          "current_limit_percent": 65.3,
          "recommended_limit_percent": 67.8,
          "adjustments_last_24h": 8,
          "p99_usage_percent": 58.1,
          "trips_prevented": 3,
          "headroom_utilized": "15%"
        }
      }
    }
  }
}
```

---

## References

- [Elasticsearch Blog Post 08: Memory Management](../blog-posts/08-elasticsearch-memory-management-circuit-breakers.md)
- [`HierarchyCircuitBreakerService.java`](https://github.com/elastic/elasticsearch/blob/main/server/src/main/java/org/elasticsearch/indices/breaker/HierarchyCircuitBreakerService.java)
- PostgreSQL memory management (inspiration)

---

**Status**: High-impact for resource utilization, ready for prototyping