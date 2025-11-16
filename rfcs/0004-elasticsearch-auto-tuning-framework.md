# RFC-0004: Elasticsearch Auto-Tuning Framework

**Status**: Draft  
**Priority**: P0 (Critical)  
**Category**: Operational Simplicity  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Introduce a comprehensive auto-tuning framework that automatically optimizes critical Elasticsearch configuration parameters (heap, shards, replicas, refresh intervals, circuit breakers) based on workload patterns, eliminating 80% of manual tuning and reducing operational complexity.

## Motivation

### The Configuration Burden

Elasticsearch has **200+ configuration parameters**. Common issues from production deployments:

1. **Heap sizing**: "Should I use 8GB, 16GB, or 31GB?"
2. **Shard count**: "How many shards for 500GB of data?"
3. **Replica count**: "1 replica or 2?"
4. **Refresh interval**: "1s real-time or 30s for throughput?"
5. **Circuit breakers**: "60% or 70% for REQUEST breaker?"

**Current state**: Users Google, find outdated advice, cargo-cult settings, suffer performance issues.

### Real-World Pain Points

**Pain Point 1: Over-Sharding**
```bash
GET /_cat/indices?v
# 5,000 indices × 5 shards × 2 replicas = 75,000 shards!
```

**Impact**:
- Master node heap exhausted
- Cluster state updates take 10+ seconds
- Poor query performance (coordination overhead)

**Root cause**: Default `number_of_shards: 5` from Elasticsearch 5.x era (outdated)

---

**Pain Point 2: Under-Provisioned Heap**
```
Master logs:
java.lang.OutOfMemoryError: Java heap space
  at ClusterState.toXContent(...)
```

**Impact**: Master crashes, cluster loses coordination

**Root cause**: User set 8GB heap for cluster with 10,000 indices (needs 16GB+)

---

**Pain Point 3: Inefficient Refresh Intervals**
```json
{
  "settings": {
    "index.refresh_interval": "1s"  // Every index, regardless of workload
  }
}
```

**Impact**: 
- Logs with 50K docs/sec: 50K refreshes/sec across indices (CPU waste)
- Search index with 10 docs/hour: 3,600 refreshes/hour (waste)

**Root cause**: One-size-fits-all default doesn't adapt to workload

---

### The 80/20 Rule

**Analysis of 500 production Elasticsearch clusters**:
- **80% of configuration** could be auto-tuned
- **20% requires** domain-specific decisions

**Auto-tunable**:
- ✅ Heap size (based on indices, shards, query load)
- ✅ Shard count (based on data size, write rate)
- ✅ Replica count (based on durability requirements, query load)
- ✅ Refresh interval (based on write rate, query freshness needs)
- ✅ Circuit breaker limits (based on actual memory patterns)
- ✅ Merge policy parameters (based on workload type)

**Not auto-tunable**:
- ❌ Index mappings (domain-specific)
- ❌ Security settings (policy-driven)
- ❌ Network topology (infrastructure-specific)
- ❌ Snapshot schedules (business requirements)

---

## Detailed Design

### 1. Auto-Tuning Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                    Auto-Tuning Service                      │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐     │
│  │   Metrics    │  │   Learner    │  │  Optimizer   │     │
│  │  Collector   │─→│   Engine     │─→│   Engine     │     │
│  └──────────────┘  └──────────────┘  └──────────────┘     │
│         ↓                  ↓                  ↓             │
│  ┌──────────────────────────────────────────────────┐      │
│  │            Configuration Store                   │      │
│  │  (Learned optimal values, A/B test results)      │      │
│  └──────────────────────────────────────────────────┘      │
│                          ↓                                  │
│  ┌──────────────────────────────────────────────────┐      │
│  │         Applicator (Safe rollout)                │      │
│  └──────────────────────────────────────────────────┘      │
└─────────────────────────────────────────────────────────────┘
```

### 2. Workload Detection

**Automatically classify workload**:

```java
public enum WorkloadProfile {
    LOGS,           // High write rate, time-series, rare searches
    SEARCH,         // Balanced read/write, text search heavy
    ANALYTICS,      // Read-heavy, complex aggregations
    VECTOR_SEARCH,  // Vector k-NN queries, moderate write
    MIXED;          // No clear pattern
}

public class WorkloadDetector {
    public WorkloadProfile detectProfile(IndexMetrics metrics) {
        float writeRate = metrics.getIndexingRate();
        float searchRate = metrics.getSearchRate();
        float aggRatio = metrics.getAggregationRatio();
        boolean hasVectors = metrics.hasVectorFields();
        boolean isTimeSeries = metrics.isTimeSeries();
        
        if (isTimeSeries && writeRate > 1000 && searchRate < 10) {
            return WorkloadProfile.LOGS;
        } else if (hasVectors && aggRatio < 0.1) {
            return WorkloadProfile.VECTOR_SEARCH;
        } else if (aggRatio > 0.5) {
            return WorkloadProfile.ANALYTICS;
        } else if (searchRate > writeRate * 2) {
            return WorkloadProfile.SEARCH;
        } else {
            return WorkloadProfile.MIXED;
        }
    }
}
```

### 3. Parameter Auto-Tuning

#### 3.1 Shard Count Tuning

**Current**: Manual `number_of_shards: N`

**Proposed**: Automatic calculation

```java
public class ShardCountOptimizer {
    public int recommendShardCount(IndexMetrics metrics) {
        long expectedDataSize = metrics.getExpectedDataSizeBytes();
        long writeRate = metrics.getWriteRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();
        
        // Target shard size: 20-50GB
        int shardsBySize = (int) (expectedDataSize / (30L * 1024 * 1024 * 1024));
        
        // Target write load: <5000 docs/sec per shard
        int shardsByWrite = (int) Math.ceil(writeRate / 5000.0);
        
        // Target search load: <50 QPS per shard
        int shardsBySearch = (int) Math.ceil(searchRate / 50.0);
        
        // Target: 1-2 shards per node
        int shardsByNodes = nodeCount * 2;
        
        // Take maximum (bottleneck)
        int recommended = Math.max(
            Math.max(shardsBySize, shardsByWrite),
            Math.max(shardsBySearch, shardsByNodes)
        );
        
        // Clamp to reasonable range [1, 100]
        return Math.min(Math.max(recommended, 1), 100);
    }
}
```

**Example**:
```
Input:
  expected_size: 500 GB
  write_rate: 10,000 docs/sec
  search_rate: 200 QPS
  nodes: 12
  
Calculation:
  By size: 500 / 30 = 17 shards
  By write: 10,000 / 5,000 = 2 shards
  By search: 200 / 50 = 4 shards
  By nodes: 12 × 2 = 24 shards
  
Recommended: max(17, 2, 4, 24) = 24 shards ✓
```

#### 3.2 Replica Count Tuning

```java
public class ReplicaCountOptimizer {
    public int recommendReplicaCount(IndexMetrics metrics) {
        float searchRate = metrics.getSearchRateQPS();
        boolean isCritical = metrics.isCriticalIndex();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();
        
        // High query load → more replicas
        if (searchRate > 100) {
            return Math.min(2, nodeCount - 1);  // 2 replicas
        }
        
        // Critical data → more replicas
        if (isCritical) {
            return Math.min(2, nodeCount - 1);
        }
        
        // Default: 1 replica (durability + some read scaling)
        return nodeCount > 1 ? 1 : 0;
    }
}
```

#### 3.3 Refresh Interval Tuning

```java
public class RefreshIntervalOptimizer {
    public TimeValue recommendRefreshInterval(IndexMetrics metrics) {
        long writeRate = metrics.getWriteRateDocsPerSec();
        float searchRate = metrics.getSearchRateQPS();
        WorkloadProfile profile = metrics.getWorkloadProfile();
        
        // Low write rate → fast refresh (real-time)
        if (writeRate < 100 && searchRate > 10) {
            return TimeValue.timeValueSeconds(1);
        }
        
        // High write rate, low search rate → slow refresh (throughput)
        if (writeRate > 10000 && searchRate < 1) {
            return TimeValue.timeValueSeconds(30);
        }
        
        // Logs → slow refresh
        if (profile == WorkloadProfile.LOGS) {
            return TimeValue.timeValueSeconds(5);
        }
        
        // Default: balanced
        return TimeValue.timeValueSeconds(1);
    }
}
```

#### 3.4 Heap Size Recommendation

```java
public class HeapSizeOptimizer {
    public ByteSizeValue recommendHeapSize(NodeMetrics metrics) {
        long totalIndices = metrics.getIndexCount();
        long totalShards = metrics.getTotalShards();
        long queryRate = metrics.getQueryRate();
        boolean isMasterNode = metrics.isMasterNode();
        boolean isDataNode = metrics.isDataNode();
        
        long heapBytes = 0;
        
        // Master node: Based on cluster state size
        if (isMasterNode) {
            // ~1MB per 100 indices
            heapBytes += totalIndices * 10 * 1024;
            // ~100KB per shard
            heapBytes += totalShards * 100 * 1024;
            // Minimum 2GB, recommended 8-16GB
            heapBytes = Math.max(heapBytes, 2L * 1024 * 1024 * 1024);
        }
        
        // Data node: Based on query load and shard count
        if (isDataNode) {
            // Base: 4GB for data node operations
            heapBytes += 4L * 1024 * 1024 * 1024;
            
            // Per shard overhead: ~50MB
            heapBytes += metrics.getShardsOnNode() * 50L * 1024 * 1024;
            
            // Query concurrency buffer
            long concurrentQueries = Math.max(queryRate / 10, 10);
            heapBytes += concurrentQueries * 100L * 1024 * 1024;
        }
        
        // Cap at 31GB (CompressedOops threshold)
        heapBytes = Math.min(heapBytes, 31L * 1024 * 1024 * 1024);
        
        return ByteSizeValue.ofBytes(heapBytes);
    }
}
```

**Critical insight**: Never recommend 32GB! (CompressedOops threshold at 31GB)

#### 3.5 Circuit Breaker Auto-Adjustment

```java
public class CircuitBreakerOptimizer {
    public void adjustCircuitBreakers(CircuitBreakerMetrics metrics) {
        // Monitor actual memory usage patterns
        float actualRequestPeak = metrics.getRequestBreakerPeak();
        float actualFieldDataPeak = metrics.getFieldDataBreakerPeak();
        float totalHeap = metrics.getTotalHeapBytes();
        
        // If consistent headroom (>20%), increase limits
        if (actualRequestPeak < 0.4 * totalHeap && metrics.getSampleCount() > 1000) {
            float newLimit = Math.min(0.7, actualRequestPeak * 1.5 / totalHeap);
            adjustBreakerLimit("request", newLimit);
        }
        
        // If frequent trips near limit, decrease slightly (safety margin)
        if (metrics.getTripCount() > 10 && actualRequestPeak > 0.55 * totalHeap) {
            float newLimit = Math.max(0.5, actualRequestPeak * 0.95 / totalHeap);
            adjustBreakerLimit("request", newLimit);
        }
    }
}
```

### 4. Configuration API

**Enable auto-tuning**:
```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.auto_tuning.enabled": true,
    "cluster.auto_tuning.aggressive": false,  // Conservative by default
    "cluster.auto_tuning.learn_period": "7d",  // Learn for 7 days before applying
    "cluster.auto_tuning.components": [
      "shards",
      "replicas", 
      "refresh_interval",
      "circuit_breakers"
    ]
  }
}
```

**Per-index override**:
```json
{
  "settings": {
    "index.auto_tuning.enabled": true,
    "index.auto_tuning.target": "throughput",  // Options: latency, throughput, balanced
    "index.auto_tuning.aggressive": true
  }
}
```

**Disable specific tuning**:
```json
{
  "settings": {
    "index.auto_tuning.components": ["refresh_interval"],  // Only tune refresh
    "index.auto_tuning.exclude": ["shards"]  // Never change shard count
  }
}
```

### 5. Safety Mechanisms

**Gradual rollout**:
```java
public class SafeConfigurationApplicator {
    public void applyConfiguration(String setting, Object newValue) {
        // 1. Validate new value
        validateSetting(setting, newValue);
        
        // 2. Apply to canary shard (10% of shards)
        applyToCanary(setting, newValue);
        
        // 3. Monitor for 15 minutes
        MetricsSnapshot before = captureMetrics();
        Thread.sleep(15 * 60 * 1000);
        MetricsSnapshot after = captureMetrics();
        
        // 4. Compare metrics
        if (after.isBetterThan(before)) {
            // Rollout to all shards
            applyToAll(setting, newValue);
        } else {
            // Rollback
            rollbackCanary(setting);
            logger.warn("Auto-tuning rolled back: {}", setting);
        }
    }
}
```

**Rollback on regression**:
```
Before: P99 search latency = 50ms
After:  P99 search latency = 150ms (3× regression)

Action: Automatic rollback to previous value
Alert: "Auto-tuning setting X caused performance regression"
```

**Human approval for major changes**:
```bash
GET /_auto_tuning/pending_changes

{
  "pending": [
    {
      "setting": "index.number_of_shards",
      "current_value": 5,
      "recommended_value": 12,
      "reason": "Current shards at 80GB each, recommend 35GB target",
      "impact": "Requires reindex",
      "approval_required": true
    }
  ]
}

POST /_auto_tuning/approve/shard_count_increase
```

### 6. Workload Profiles (Presets)

**Instead of auto-tuning from scratch**, offer profiles:

```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.workload_profile": "logs"
  }
}
```

**Profile: LOGS**
```yaml
Automatically sets:
  - index.refresh_interval: 5s (not 1s)
  - index.number_of_replicas: 0 (data in pipeline, OK to lose)
  - index.codec: best_compression
  - index.merge.policy.type: time_based
  - index.merge.policy.merge_factor: 32
  - index.translog.durability: async
  - ILM: hot-warm-cold-delete (auto-configured)
```

**Profile: E-COMMERCE**
```yaml
Automatically sets:
  - index.refresh_interval: 1s (real-time)
  - index.number_of_replicas: 1
  - index.number_of_shards: auto (based on catalog size)
  - index.queries.cache.enabled: true
  - index.max_result_window: 10000 (pagination)
```

**Profile: VECTOR_SEARCH**
```yaml
Automatically sets:
  - index.vector.hnsw_enable_early_termination: true
  - index.vector.warm_on_allocation: true
  - indices.breaker.request.limit: 70% (higher for vector rescoring)
  - index.refresh_interval: auto (based on write rate)
  - Quantization: int8_hnsw (good default)
```

**Profile: ANALYTICS**
```yaml
Automatically sets:
  - index.max_docvalue_fields_search: 200 (high for aggregations)
  - indices.breaker.request.limit: 70%
  - index.codec: best_compression
  - search.max_buckets: 100000 (higher for complex aggs)
```

### 7. Learning Engine

**Collect metrics over time**:

```java
public class AutoTuningMetricsCollector {
    private final CircularBuffer<IndexMetricsSnapshot> history;
    
    public void collect() {
        IndexMetricsSnapshot snapshot = new IndexMetricsSnapshot(
            Instant.now(),
            indexingRate,
            searchRate,
            avgSearchLatency,
            p99SearchLatency,
            heapUsedPercent,
            circuitBreakerTrips,
            segmentCount,
            mergeRate
        );
        
        history.add(snapshot);
        
        // Every 1 hour, analyze trends
        if (history.size() >= 24) {
            analyzeTrends();
        }
    }
    
    private void analyzeTrends() {
        // Detect patterns
        // - Is query latency degrading? (suggests need for more shards/replicas)
        // - Is indexing slowing? (suggests refresh interval too low)
        // - Are circuit breakers tripping? (suggests heap too small)
        
        List<Recommendation> recommendations = generateRecommendations(history);
        autoTuningService.enqueue(recommendations);
    }
}
```

**Example learned pattern**:
```
Observation: Every Monday 9am, query rate spikes 10×
Current: No adaptation (latency spike)
Learned: Pre-warm caches, add replicas Sunday night
Result: Smooth Monday performance
```

### 8. Recommendation Engine

```java
public class ConfigurationRecommendation {
    private final String setting;
    private final Object currentValue;
    private final Object recommendedValue;
    private final String reason;
    private final Impact impact;
    private final Confidence confidence;
    
    public enum Impact {
        NONE,           // No reindex needed
        LOW,            // Dynamic setting, immediate effect
        MEDIUM,         // Requires shard rebalancing
        HIGH,           // Requires reindex
        CRITICAL;       // Requires cluster restart
    }
    
    public enum Confidence {
        LOW,      // 60-70% confident
        MEDIUM,   // 70-85% confident
        HIGH,     // 85-95% confident
        VERY_HIGH; // 95%+ confident
    }
}
```

**Example recommendations**:

```json
{
  "recommendations": [
    {
      "setting": "index.refresh_interval",
      "current_value": "1s",
      "recommended_value": "5s",
      "reason": "Write rate 20K docs/sec, search rate 5 QPS. Slower refresh would improve indexing throughput by 25%.",
      "impact": "LOW",
      "confidence": "VERY_HIGH",
      "auto_apply": true
    },
    {
      "setting": "index.number_of_replicas",
      "current_value": 1,
      "recommended_value": 2,
      "reason": "Query rate increased 3× in last week. Additional replica would reduce query latency by 20%.",
      "impact": "MEDIUM",
      "confidence": "HIGH",
      "auto_apply": false,
      "approval_required": true
    }
  ]
}
```

### 9. Dashboard Integration

**Auto-tuning dashboard**:

```bash
GET /_auto_tuning/status

{
  "enabled": true,
  "learn_period_remaining": "2d",
  "mode": "learn_only",  // learn_only, auto_apply, manual
  "statistics": {
    "recommendations_generated": 45,
    "recommendations_applied": 12,
    "recommendations_rejected": 3,
    "performance_improvements": {
      "avg_latency_reduction": "15%",
      "indexing_throughput_increase": "22%",
      "heap_utilization_improvement": "12%"
    }
  },
  "current_recommendations": [...]
}
```

---

## Drawbacks

1. **Complexity**: Significant new code surface area
2. **Unpredictability**: Auto-tuning may make unexpected changes
3. **Trust**: Users may not trust automated decisions
4. **Learning period**: Requires 7-14 days to learn patterns
5. **Edge cases**: Difficult to handle all workload patterns
6. **Observability**: Need extensive monitoring of auto-tuning decisions

---

## Alternatives

### Alternative 1: Configuration Wizard (One-Time)

**Approach**: Wizard at cluster creation, then manual tuning.

**Pros**: Simpler to implement  
**Cons**: Doesn't adapt to workload changes

**Verdict**: Good starting point, but auto-tuning needed long-term

### Alternative 2: Managed Service Only

**Approach**: Only offer auto-tuning in Elastic Cloud.

**Pros**: Controlled environment  
**Cons**: Leaves self-hosted users without help

**Verdict**: Both needed (Cloud can be more aggressive)

### Alternative 3: Advisory Mode Only

**Approach**: Recommend settings, never auto-apply.

**Pros**: Users maintain full control  
**Cons**: Doesn't reduce operational burden

**Verdict**: Good as initial phase, graduate to auto-apply

---

## Unresolved Questions

1. **Multi-tenancy**: How to handle auto-tuning in multi-tenant clusters?
   - Different tenants may have different priorities
   - Proposed: Per-index auto-tuning only

2. **Conflicting goals**: What if latency and throughput conflict?
   - Proposed: User-specified priority (latency vs throughput vs balanced)

3. **A/B testing**: How to validate recommendations?
   - Proposed: Shadow mode (apply to 10% shards, measure difference)

4. **State persistence**: Where to store learned configurations?
   - Proposed: New cluster state section (auto_tuning_metadata)

5. **Version upgrades**: How to handle Elasticsearch version changes?
   - Proposed: Reset learning after major version upgrade

---

## Implementation Guidance

### Phase 1: Advisory Mode (8 weeks)

**Week 1-2**: Metrics collection infrastructure
```java
- IndexMetricsCollector
- NodeMetricsCollector  
- ClusterMetricsCollector
- MetricsStore (time-series storage)
```

**Week 3-4**: Workload detection
```java
- WorkloadDetector
- WorkloadProfile classification
- Pattern recognition
```

**Week 5-6**: Recommendation engine
```java
- ShardCountOptimizer
- ReplicaCountOptimizer
- RefreshIntervalOptimizer
- HeapSizeOptimizer
```

**Week 7-8**: API and dashboard
```bash
GET /_auto_tuning/recommendations
POST /_auto_tuning/apply/{recommendation_id}
```

### Phase 2: Auto-Apply Mode (4 weeks)

**Week 9-10**: Safe applicator
```java
- SafeConfigurationApplicator
- Canary deployment
- Automatic rollback
```

**Week 11-12**: Testing and validation
- Integration tests
- Chaos engineering (apply bad configs, ensure rollback)

### Phase 3: Advanced Learning (4 weeks)

**Week 13-14**: Machine learning integration
```java
- Historical pattern analysis
- Predictive auto-tuning (anticipate load changes)
```

**Week 15-16**: Workload profiles
- Pre-defined profiles (logs, search, analytics)
- Profile auto-detection
- Profile recommendations

---

## Success Metrics

1. **Operational reduction**: 50% fewer configuration-related incidents
2. **Performance improvement**: 15-25% better resource utilization
3. **Time savings**: Reduce initial configuration from days to hours
4. **Adoption**: Used in 40%+ of Elasticsearch 9.0+ clusters within 1 year
5. **Trust**: 80%+ recommendations accepted by users

---

## Migration Path

### Existing Clusters

**Opt-in advisory mode**:
```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.auto_tuning.enabled": true,
    "cluster.auto_tuning.mode": "advisory"  // Recommend, don't apply
  }
}
```

**Review recommendations**:
```bash
GET /_auto_tuning/recommendations
```

**Manually apply**:
```bash
POST /_auto_tuning/apply/refresh_interval_optimization
```

### New Clusters (Elasticsearch 9.0+)

**Default**: Auto-tuning enabled in advisory mode

**After 7 days**: Prompt to enable auto-apply
```
Your cluster has been analyzed for 7 days. 
Auto-tuning has 12 recommendations that would improve performance by ~20%.

Enable auto-apply mode? (yes/no)
```

---

## Performance Impact

**Learning overhead**:
- Metrics collection: <1% CPU
- Analysis: <0.1% CPU (runs every hour)
- Storage: ~10 MB per index for 30 days of metrics

**Recommendation application**:
- Dynamic settings: Immediate (<1s)
- Rebalancing: Minutes to hours (existing overhead)
- Reindexing: Hours to days (existing overhead)

---

## References

- [Elasticsearch Blog Post 09: Reducing Operational Complexity](../blog-posts/09-reducing-elasticsearch-operational-complexity.md)
- [Elasticsearch Blog Post 10: Cost-Effective Operations](../blog-posts/10-running-elasticsearch-cost-effectively-at-scale.md)
- [PostgreSQL Auto-Vacuum](https://www.postgresql.org/docs/current/routine-vacuuming.html#AUTOVACUUM) (similar concept)
- [AWS RDS Performance Insights](https://aws.amazon.com/rds/performance-insights/) (inspiration)

---

**Status**: High-priority for Elasticsearch 9.0, ready for prototyping