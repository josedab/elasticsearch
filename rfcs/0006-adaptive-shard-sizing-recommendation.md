# RFC-0006: Adaptive Shard Sizing and Recommendation System

**Status**: Draft  
**Priority**: P1 (High)  
**Category**: Operational Simplicity  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Introduce an intelligent shard sizing system that automatically recommends optimal shard counts based on data volume, write patterns, query load, and cluster topology, replacing the error-prone manual configuration that leads to over-sharding epidemics.

## Motivation

### The Over-Sharding Epidemic

From analyzing production clusters, over-sharding is one of the most common anti-patterns:

**Typical bad configuration**:
```bash
GET /_cat/indices?v&h=index,pri,rep,docs.count,store.size
# logs-2024-01-01  5  1  10000    50mb   ← 10 MB per shard!
# logs-2024-01-02  5  1  12000    60mb
# logs-2024-01-03  5  1  9000     45mb
# ...
# 365 days × 5 shards × 2 (replicas) = 3,650 shards for tiny indices
```

**Impact**:
- **Master node**: Cluster state bloat (32GB heap for 50,000 shards)
- **Allocation**: Slow shard allocation (O(shards × nodes × deciders))
- **Queries**: Coordination overhead (scatter to 3,650 shards for search)
- **Memory**: Each shard consumes ~50MB heap minimum

**Root cause**: Users don't know how to calculate shard count, use legacy defaults (5 shards from ES 5.x era).

### Current State

**Elasticsearch provides**:
- `number_of_shards` setting (manual)
- No guidance on optimal value
- No validation (allows 1000 shards for 100MB index)

**Users resort to**:
- Google searches (outdated advice)
- Cargo-culting (copy from tutorials)
- Trial and error (creates problems in production)

### Best Practice Ranges (from analysis)

| **Shard Size** | **Evaluation** | **Use Case** |
|----------------|----------------|--------------|
| < 1 GB | ❌ Too small | Anti-pattern |
| 1-10 GB | ⚠️ Small | OK for testing |
| 10-50 GB | ✅ Optimal | General purpose |
| 50-100 GB | ✅ Good | Time-series, logs |
| 100-200 GB | ⚠️ Large | High-end only |
| > 200 GB | ❌ Too large | Recovery issues |

**Target**: 20-50GB per shard for most workloads

---

## Detailed Design

### 1. Recommendation Engine

```java
public class ShardSizingRecommendationEngine {
    
    public ShardRecommendation recommend(IndexCreationContext context) {
        // Collect inputs
        long expectedDataSizeBytes = context.getExpectedDataSize();
        long writeRateDocsPerSec = context.getWriteRate();
        long searchRateQPS = context.getSearchRate();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();
        WorkloadType workloadType = context.getWorkloadType();
        
        // Calculate constraints
        int shardsBySize = calculateByDataSize(expectedDataSizeBytes);
        int shardsByWriteLoad = calculateByWriteLoad(writeRateDocsPerSec);
        int shardsBySearchLoad = calculateBySearchLoad(searchRateQPS);
        int shardsByTopology = calculateByTopology(nodeCount);
        
        // Take maximum (limiting factor)
        int recommendedShards = Math.max(
            Math.max(shardsBySize, shardsByWriteLoad),
            Math.max(shardsBySearchLoad, shardsByTopology)
        );
        
        // Apply workload-specific adjustments
        recommendedShards = applyWorkloadAdjustments(recommendedShards, workloadType);
        
        // Clamp to reasonable range
        recommendedShards = Math.min(Math.max(recommendedShards, 1), 100);
        
        return new ShardRecommendation(
            recommendedShards,
            calculateConfidence(context),
            buildRationale(shardsBySize, shardsByWriteLoad, shardsBySearchLoad, shardsByTopology),
            calculateAlternatives(recommendedShards)
        );
    }
    
    private int calculateByDataSize(long expectedDataSizeBytes) {
        long targetShardSizeBytes = 30L * 1024 * 1024 * 1024; // 30 GB
        return (int) Math.ceil((double) expectedDataSizeBytes / targetShardSizeBytes);
    }
    
    private int calculateByWriteLoad(long writeRateDocsPerSec) {
        // Target: <5000 docs/sec per shard
        long maxDocsPerShardPerSec = 5000;
        return (int) Math.ceil((double) writeRateDocsPerSec / maxDocsPerShardPerSec);
    }
    
    private int calculateBySearchLoad(long searchRateQPS) {
        // Target: <50 QPS per shard
        long maxQPSPerShard = 50;
        return (int) Math.ceil((double) searchRateQPS / maxQPSPerShard);
    }
    
    private int calculateByTopology(int nodeCount) {
        // Target: 1-2 shards per node for even distribution
        return nodeCount * 2;
    }
}
```

### 2. API for Recommendations

**Get recommendation before creating index**:
```bash
POST /_shard_sizing/recommend
{
  "expected_data_size": "500gb",
  "write_rate": "10000/s",
  "search_rate": "200/s",
  "workload_type": "logs",
  "retention_days": 30
}
```

**Response**:
```json
{
  "recommendation": {
    "number_of_shards": 24,
    "confidence": "high",
    "rationale": {
      "by_data_size": "500GB ÷ 30GB target = 17 shards",
      "by_write_load": "10,000 docs/sec ÷ 5,000 max/shard = 2 shards",
      "by_search_load": "200 QPS ÷ 50 max/shard = 4 shards",
      "by_topology": "12 nodes × 2 = 24 shards",
      "limiting_factor": "topology",
      "explanation": "Recommended 24 shards for even distribution across 12 data nodes (2 shards per node)"
    },
    "alternatives": [
      {
        "shards": 12,
        "description": "Minimum viable (1 shard per node)",
        "tradeoffs": "Lower parallelism, potential hotspots"
      },
      {
        "shards": 36,
        "description": "Higher parallelism (3 shards per node)",
        "tradeoffs": "More overhead, better for high query load"
      }
    ],
    "warnings": []
  }
}
```

### 3. Validation on Index Creation

**Warn on suspicious configurations**:
```bash
PUT /my-index
{
  "settings": {
    "number_of_shards": 50
  }
}

# Response (if expected size is small):
{
  "acknowledged": true,
  "index": "my-index",
  "warnings": [
    {
      "type": "over_sharding",
      "severity": "warning",
      "message": "50 shards recommended for indices >1TB. Your index is likely smaller. Consider 3-5 shards instead.",
      "recommendation": {
        "number_of_shards": 3,
        "reason": "Based on cluster size (12 nodes) and default sizing"
      },
      "override": "Add '?override_shard_warning=true' to proceed with 50 shards"
    }
  ]
}
```

**Reject extreme over-sharding** (optional strict mode):
```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.sharding.validation.mode": "strict"  // Options: off, warn, strict
  }
}

# Now creating index with 1000 shards:
PUT /my-index
{
  "settings": {
    "number_of_shards": 1000
  }
}

# Response:
{
  "error": {
    "type": "invalid_shard_count_exception",
    "reason": "1000 shards exceeds recommended maximum of 100 for your cluster",
    "recommendation": "Use /_shard_sizing/recommend API to get optimal shard count"
  }
}
```

### 4. Automatic Shard Sizing

**New setting**: `number_of_shards: "auto"`

```json
PUT /my-index
{
  "settings": {
    "number_of_shards": "auto",
    "auto_shard_sizing": {
      "expected_data_size": "500gb",
      "expected_write_rate": "10000/s",
      "target_shard_size": "30gb"
    }
  }
}
```

**Elasticsearch calculates optimal shards automatically**:
```
500GB ÷ 30GB = 17 shards
Round to factor of node count (12): 18 shards
Create index with 18 shards
```

### 5. Index Templates with Smart Defaults

```json
PUT /_index_template/logs_template
{
  "index_patterns": ["logs-*"],
  "template": {
    "settings": {
      "number_of_shards": "auto",
      "auto_shard_sizing": {
        "workload_type": "logs",
        "target_shard_size": "50gb",  // Larger for logs
        "min_shards": 3,
        "max_shards": 50
      }
    }
  }
}
```

**Result**: All `logs-*` indices automatically get optimal shard count.

### 6. Learning from Historical Data

```java
public class HistoricalShardSizingLearner {
    
    public void learn(String indexPattern, ShardMetrics metrics) {
        // Track actual shard sizes over time
        List<ShardSnapshot> history = getHistory(indexPattern);
        
        // Calculate actual growth rate
        double growthRateGBPerDay = calculateGrowthRate(history);
        
        // Calculate actual write rate
        double avgWriteRate = calculateAvgWriteRate(history);
        
        // Update recommendation model
        updateModel(indexPattern, growthRateGBPerDay, avgWriteRate);
    }
    
    public ShardRecommendation recommendFromHistory(String indexPattern, int daysRetention) {
        // Use learned patterns
        double expectedSizeGB = getGrowthRate(indexPattern) * daysRetention;
        double expectedWriteRate = getAvgWriteRate(indexPattern);
        
        return recommend(expectedSizeGB, expectedWriteRate, ...);
    }
}
```

**Example**:
```bash
# After 30 days of logs-app-* indices:
GET /_shard_sizing/learned/logs-app-*

{
  "pattern": "logs-app-*",
  "learned": {
    "avg_daily_size": "25gb",
    "avg_write_rate": "8500/s",
    "recommended_shards": 18,
    "confidence": "very_high",
    "based_on": "45 days of historical data"
  }
}
```

---

## Drawbacks

1. **Estimation errors**: Recommendations based on estimates may be wrong
2. **Changing workloads**: Initial recommendation may become suboptimal
3. **Reindexing complexity**: Changing shards requires reindex
4. **User trust**: Users may not trust automated recommendations
5. **Edge cases**: Unusual workloads may need manual tuning

---

## Alternatives

### Alternative 1: Fixed Smart Defaults

**Approach**: Better defaults based on cluster size.

```
1-3 nodes: number_of_shards = 1
4-9 nodes: number_of_shards = 3
10-20 nodes: number_of_shards = 5
20+ nodes: number_of_shards = 10
```

**Pros**: Simple, no estimation needed  
**Cons**: Ignores data size, write rate, etc.

**Verdict**: Good baseline, but recommendations better

### Alternative 2: Configuration Wizard

**Approach**: Interactive wizard at cluster setup.

**Pros**: One-time guidance  
**Cons**: Doesn't adapt, requires user input

**Verdict**: Complementary (use for initial setup)

### Alternative 3: Do Nothing

**Approach**: Keep current manual configuration.

**Pros**: Zero development effort  
**Cons**: Over-sharding problem continues

**Verdict**: Not acceptable (problem is too widespread)

---

## Unresolved Questions

1. **Confidence thresholds**: When to warn vs block vs auto-apply?
   - Proposed: High confidence (>90%) = auto-apply, Medium (70-90%) = suggest, Low (<70%) = warn only

2. **Dynamic resizing**: Should Elasticsearch automatically change shard count?
   - Proposed: No (requires reindex), but warn when current sizing is suboptimal

3. **Multi-index patterns**: How to recommend for data streams?
   - Proposed: Recommend based on per-backing-index size

4. **User overrides**: How to handle when user explicitly sets shards?
   - Proposed: Respect user choice, but add warning if far from recommendation

5. **Historical data requirements**: How much history needed for learning?
   - Proposed: Minimum 7 days, optimal 30 days

---

## Implementation Guidance

### Phase 1: Recommendation API (4 weeks)

**Week 1-2**: Core recommendation engine
```java
- ShardSizingRecommendationEngine
- Calculate by size/write/search/topology
- Rationale generation
```

**Week 3**: REST API
```java
- RestShardSizingRecommendAction
- POST /_shard_sizing/recommend
- Parameter validation
```

**Week 4**: Testing
- Unit tests for calculation logic
- Integration tests with various inputs
- Edge case handling

### Phase 2: Validation and Warnings (3 weeks)

**Week 5-6**: Index creation validation
```java
- Validate on PUT /index
- Generate warnings for suspicious configs
- Configurable validation mode (off/warn/strict)
```

**Week 7**: Templates integration
- Validate template configurations
- Warn on template creation

### Phase 3: Auto Sizing (3 weeks)

**Week 8-9**: Auto shard calculation
```java
- Support number_of_shards: "auto"
- Calculate from metadata hints
- Integration with data streams
```

**Week 10**: Documentation and examples

### Phase 4: Historical Learning (4 weeks)

**Week 11-12**: Learning infrastructure
```java
- Collect shard metrics over time
- Store in cluster state
- Pattern recognition
```

**Week 13-14**: Learned recommendations
- Use historical data for better estimates
- Confidence scoring
- Anomaly detection

---

## Success Metrics

1. **Adoption**: 40% of new indices use recommendations within 6 months
2. **Accuracy**: 80% of recommendations are ±20% of optimal
3. **Over-sharding reduction**: 50% reduction in <5GB/shard indices
4. **User satisfaction**: 70% of users find recommendations helpful
5. **Defaults improvement**: 30% better resource utilization cluster-wide

---

## Configuration Examples

### Basic Recommendation Request

```bash
POST /_shard_sizing/recommend
{
  "expected_data_size": "100gb",
  "retention_days": 7
}

# Response:
{
  "number_of_shards": 5,
  "confidence": "medium",
  "rationale": "100GB ÷ 20GB target = 5 shards"
}
```

### Advanced Recommendation

```bash
POST /_shard_sizing/recommend
{
  "expected_data_size": "2tb",
  "write_rate": "50000/s",
  "search_rate": "500/s",
  "workload_type": "logs",
  "retention_days": 30,
  "cluster_topology": {
    "data_nodes": 24,
    "node_type": "i3en.2xlarge"
  }
}

# Response:
{
  "number_of_shards": 48,
  "number_of_replicas": 0,
  "confidence": "high",
  "rationale": {
    "by_data_size": "2TB ÷ 50GB target = 40 shards",
    "by_write_load": "50,000 docs/sec ÷ 2,000 max/shard = 25 shards",
    "by_search_load": "500 QPS ÷ 50 max/shard = 10 shards",
    "by_topology": "24 nodes × 2 = 48 shards",
    "recommendation": "48 shards (2 per node for even distribution)"
  },
  "estimated_performance": {
    "docs_per_shard_per_sec": 1042,
    "qps_per_shard": 10,
    "shard_size": "42gb"
  },
  "additional_settings": {
    "number_of_replicas": 0,
    "refresh_interval": "5s",
    "index.codec": "best_compression"
  }
}
```

### Learning from Pattern

```bash
GET /_shard_sizing/learned/logs-app-*

{
  "pattern": "logs-app-*",
  "learned_stats": {
    "indices_analyzed": 45,
    "avg_daily_size": "35gb",
    "avg_docs_per_day": 15000000,
    "avg_write_rate": "8500/s",
    "avg_search_rate": "25/s"
  },
  "recommendation": {
    "number_of_shards": 12,
    "confidence": "very_high",
    "rationale": "Based on 45 days of actual data for this pattern"
  }
}
```

---

## Validation Modes

### Mode 1: OFF (backward compatible)

```yaml
cluster.sharding.validation.mode: off
```

No validation, all shard counts accepted.

### Mode 2: WARN (recommended default)

```yaml
cluster.sharding.validation.mode: warn
```

Generate warnings for suboptimal configurations, but allow creation.

### Mode 3: STRICT (enterprise mode)

```yaml
cluster.sharding.validation.mode: strict
cluster.sharding.max_shards_per_index: 100
cluster.sharding.min_shard_size_gb: 1
```

Reject index creation if:
- Shards > 100
- Expected shard size < 1GB (if data size known)
- Shards > 2× recommended value

---

## Integration Points

### 1. Index Creation

```java
// In MetadataCreateIndexService
private void validateShardCount(CreateIndexClusterStateUpdateRequest request, ClusterState state) {
    int requestedShards = request.settings().getAsInt("number_of_shards", 1);
    
    ShardRecommendation recommendation = shardSizingEngine.recommend(
        createContext(request)
    );
    
    ValidationMode mode = getValidationMode();
    
    if (mode == ValidationMode.STRICT) {
        if (requestedShards > recommendation.getRecommended() * 2) {
            throw new InvalidShardCountException(
                "Requested " + requestedShards + " shards, recommended " + 
                recommendation.getRecommended()
            );
        }
    } else if (mode == ValidationMode.WARN) {
        if (requestedShards != recommendation.getRecommended()) {
            addWarning(response, recommendation);
        }
    }
}
```

### 2. Data Streams

```java
// Automatic shard sizing for data stream backing indices
public int calculateShardsForBackingIndex(DataStream dataStream, int generation) {
    // Learn from previous backing indices
    List<Index> previousIndices = dataStream.getIndices().subList(0, Math.min(10, generation));
    
    HistoricalMetrics metrics = collectMetrics(previousIndices);
    
    return shardSizingEngine.recommendFromHistory(metrics);
}
```

### 3. Monitoring and Alerting

```bash
GET /_shard_sizing/audit

{
  "over_sharded_indices": [
    {
      "index": "logs-2024-01-01",
      "shards": 5,
      "avg_shard_size": "10mb",
      "recommended_shards": 1,
      "waste_score": 80,
      "action": "Consider reindexing with 1 shard"
    }
  ],
  "under_sharded_indices": [
    {
      "index": "products",
      "shards": 3,
      "avg_shard_size": "150gb",
      "recommended_shards": 12,
      "performance_impact": "high",
      "action": "Consider reindexing with 12 shards for better performance"
    }
  ]
}
```

---

## Performance Impact

**Recommendation calculation**:
- Time: <10ms (simple math)
- Memory: <1MB (metadata only)
- CPU: Negligible

**Validation overhead**:
- Per index creation: +5-10ms (negligible)
- Network: None (local calculation)

**Historical learning**:
- Background collection: <1% CPU
- Storage: ~100KB per index pattern
- Update frequency: Every 6 hours

---

## References

- [Elasticsearch Blog Post 01: Cluster Coordination](../blog-posts/01-elasticsearch-cluster-coordination-beyond-basics.md)
- [Elasticsearch Blog Post 09: Operational Complexity](../blog-posts/09-reducing-elasticsearch-operational-complexity.md)
- [Elasticsearch Blog Post 10: Cost Optimization](../blog-posts/10-running-elasticsearch-cost-effectively-at-scale.md)
- [Elasticsearch Sharding Guide](https://www.elastic.co/guide/en/elasticsearch/reference/current/size-your-shards.html)

---

**Status**: Ready for implementation, high community value