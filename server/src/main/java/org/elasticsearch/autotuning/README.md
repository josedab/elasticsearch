# Elasticsearch Auto-Tuning Framework

This package contains the implementation of the Elasticsearch Auto-Tuning Framework as specified in RFC-0004.

## Overview

The auto-tuning framework automatically optimizes critical Elasticsearch configuration parameters based on workload patterns, eliminating the need for manual tuning and reducing operational complexity.

## Architecture

### Core Components

1. **Metrics Collection** (`metrics/`)
   - `IndexMetrics`: Captures index-level metrics (write rate, search rate, latency, etc.)
   - `NodeMetrics`: Captures node-level metrics (heap usage, shard count, query rate)
   - `CircuitBreakerMetrics`: Captures circuit breaker usage patterns

2. **Workload Detection** (`workload/`)
   - `WorkloadProfile`: Enum defining workload types (LOGS, SEARCH, ANALYTICS, VECTOR_SEARCH, MIXED)
   - `WorkloadDetector`: Classifies workload based on metrics
   - `WorkloadProfilePreset`: Predefined optimized settings for each workload type

3. **Optimizers** (`optimizer/`)
   - `ShardCountOptimizer`: Recommends optimal shard count based on data size and throughput
   - `ReplicaCountOptimizer`: Recommends replica count based on query load and criticality
   - `RefreshIntervalOptimizer`: Optimizes refresh interval based on write/search patterns
   - `HeapSizeOptimizer`: Calculates optimal heap size (respects 31GB CompressedOops limit)
   - `CircuitBreakerOptimizer`: Auto-adjusts circuit breaker limits based on usage

4. **Recommendation Engine** (`recommendation/`)
   - `ConfigurationRecommendation`: Represents a configuration change recommendation
   - `RecommendationEngine`: Coordinates optimizers to generate recommendations

5. **Safe Application** (`applier/`)
   - `SafeConfigurationApplicator`: Applies changes with canary deployment
   - `MetricsSnapshot`: Captures performance metrics for before/after comparison

6. **REST API** (`../rest/action/autotuning/`)
   - `GET /_auto_tuning/status`: Get auto-tuning status and statistics
   - `GET /_auto_tuning/recommendations`: Get pending recommendations
   - `POST /_auto_tuning/apply/{id}`: Apply a specific recommendation

7. **Service** (`AutoTuningService`)
   - Main coordinator service
   - Manages lifecycle and periodic recommendation generation

## Configuration

### Cluster-Level Settings

```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.auto_tuning.enabled": true,
    "cluster.auto_tuning.mode": "advisory",  # advisory, auto_apply, or manual
    "cluster.auto_tuning.aggressive": false,
    "cluster.auto_tuning.learn_period": "7d",
    "cluster.auto_tuning.components": ["shards", "replicas", "refresh_interval", "circuit_breakers"],
    "cluster.workload_profile": "mixed"  # logs, search, analytics, vector_search, or mixed
  }
}
```

### Index-Level Settings

```bash
PUT /my-index/_settings
{
  "index.auto_tuning.enabled": true,
  "index.auto_tuning.target": "balanced",  # latency, throughput, or balanced
  "index.auto_tuning.aggressive": false,
  "index.auto_tuning.exclude": []  # Components to exclude from tuning
}
```

## Usage Examples

### Get Auto-Tuning Status

```bash
GET /_auto_tuning/status
```

Response:
```json
{
  "enabled": true,
  "mode": "advisory",
  "learning_since": "2024-11-16T10:00:00Z",
  "learning_complete": false,
  "statistics": {
    "recommendations_generated": 12,
    "recommendations_applied": 5,
    "recommendations_rejected": 2,
    "pending_recommendations": 5
  }
}
```

### Get Recommendations

```bash
GET /_auto_tuning/recommendations
```

Response:
```json
{
  "count": 2,
  "recommendations": [
    {
      "id": "abc123",
      "index": "logs-2024.11",
      "setting": "index.refresh_interval",
      "current_value": "1s",
      "recommended_value": "5s",
      "reason": "High write rate (20K docs/sec) with low search rate (5 QPS). Slower refresh would improve indexing throughput by 25%.",
      "impact": "LOW",
      "confidence": "VERY_HIGH",
      "auto_apply": true,
      "approval_required": false
    }
  ]
}
```

### Apply a Recommendation

```bash
POST /_auto_tuning/apply/abc123
```

Response:
```json
{
  "recommendation_id": "abc123",
  "applied": true,
  "message": "Recommendation applied successfully"
}
```

## Workload Profiles

### LOGS Profile
- **Use Case**: Application logs, metrics, events
- **Optimizations**:
  - 5s refresh interval (throughput over latency)
  - 0 replicas (data in pipeline)
  - Best compression
  - Async translog

### E-COMMERCE Profile (SEARCH)
- **Use Case**: Product catalogs, content search
- **Optimizations**:
  - 1s refresh interval (real-time)
  - 1 replica (availability)
  - Query cache enabled
  - Pagination support

### VECTOR_SEARCH Profile
- **Use Case**: Semantic search, recommendations
- **Optimizations**:
  - K-NN optimizations
  - Higher circuit breaker limits
  - Vector warming on allocation

### ANALYTICS Profile
- **Use Case**: Business intelligence, dashboards
- **Optimizations**:
  - 5s refresh interval (tolerate staleness)
  - Best compression
  - High docvalue field limits
  - High max buckets for aggregations

## Safety Mechanisms

1. **Canary Deployment**: Changes are first applied to a subset of shards
2. **Performance Monitoring**: Metrics are captured before and after changes
3. **Automatic Rollback**: Changes are reverted if performance degrades
4. **Approval Requirements**: High-impact changes require manual approval
5. **Learning Period**: Default 7-day learning period before auto-applying

## Impact Levels

- **NONE**: No disruption
- **LOW**: Dynamic setting, immediate effect
- **MEDIUM**: Requires shard rebalancing
- **HIGH**: Requires reindex
- **CRITICAL**: Requires cluster restart

## Confidence Levels

- **LOW**: 60-70% confident
- **MEDIUM**: 70-85% confident
- **HIGH**: 85-95% confident
- **VERY_HIGH**: 95%+ confident

## Implementation Status

This is Phase 1 (Advisory Mode) implementation:
- ✅ Metrics collection infrastructure
- ✅ Workload detection
- ✅ Optimizer implementations
- ✅ Recommendation engine
- ✅ REST API endpoints
- ✅ Workload profile presets
- ✅ Safe configuration applicator
- ⏳ Full metrics collection (placeholder implementation)
- ⏳ Machine learning integration (planned for Phase 3)

## Testing

Unit tests are located in:
- `server/src/test/java/org/elasticsearch/autotuning/`

Run tests:
```bash
./gradlew :server:test --tests "org.elasticsearch.autotuning.*"
```

## Future Enhancements

### Phase 2: Auto-Apply Mode (Planned)
- Full integration with metrics collection
- Automatic application of low-risk recommendations
- Enhanced monitoring and alerting

### Phase 3: Advanced Learning (Planned)
- Machine learning for pattern prediction
- Anticipatory auto-tuning (scale before load spikes)
- Multi-tenant optimization
- A/B testing framework

## References

- RFC-0004: Elasticsearch Auto-Tuning Framework
- Design Document: `rfcs/0004-elasticsearch-auto-tuning-framework.md`
