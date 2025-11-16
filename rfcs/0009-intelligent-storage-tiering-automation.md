# RFC-0009: Intelligent Storage Tiering with Automatic Migration

**Status**: Draft  
**Priority**: P1 (High)  
**Category**: Cost Optimization  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Introduce an intelligent storage tiering system that automatically migrates indices between hot, warm, cold, and frozen tiers based on actual access patterns rather than fixed age-based rules, reducing storage costs by 40-60% while maintaining performance for frequently accessed data.

## Motivation

### Current ILM Limitations

Elasticsearch's Index Lifecycle Management (ILM) uses **age-based policies**:

```json
{
  "policy": {
    "phases": {
      "hot": {"min_age": "0d"},
      "warm": {"min_age": "7d"},
      "cold": {"min_age": "30d"},
      "frozen": {"min_age": "90d"},
      "delete": {"min_age": "365d"}
    }
  }
}
```

**Problem**: Age ≠ access patterns!

**Examples of mismatch**:

1. **Recent but unused data**:
   - Logs from failed deployment (1 day old, never queried)
   - Still in hot tier (expensive SSD)
   - Should be in cold tier immediately

2. **Old but frequently accessed**:
   - Reference data (1 year old, queried 1000×/day)
   - Moved to frozen tier (S3, slow)
   - Should be in hot tier

3. **Bursty access patterns**:
   - Audit logs (accessed during quarterly compliance review)
   - Cold most of year, but hot during review
   - Should auto-promote/demote

### Cost Impact

**Scenario**: 100TB data across tiers

**Age-based ILM** (current):
```
Hot tier (0-7 days):   10TB × $0.10/GB/month = $1,000
Warm tier (7-30 days): 20TB × $0.08/GB/month = $1,600
Cold tier (30-90 days): 30TB × $0.023/GB/month = $690
Frozen (90-365 days): 40TB × $0.004/GB/month = $160

Total: $3,450/month
```

**Access-based tiering** (proposed):
```
Hot tier (accessed daily):     5TB × $0.10/GB/month = $500
Warm tier (accessed weekly):   15TB × $0.08/GB/month = $1,200
Cold tier (accessed monthly):  30TB × $0.023/GB/month = $690
Frozen (accessed rarely):      50TB × $0.004/GB/month = $200

Total: $2,590/month
Savings: $860/month ($10,320/year) = 25% reduction
```

**Better resource utilization** = lower costs + better performance

---

## Detailed Design

### 1. Access Pattern Tracking

```java
public class IndexAccessTracker {
    
    public static class AccessMetrics {
        private final String indexName;
        private final Instant lastAccessed;
        private final long queryCount24h;
        private final long queryCount7d;
        private final long queryCount30d;
        private final double avgQueryLatency;
        private final long bytesScanned;
        
        public AccessHeat calculateHeat() {
            // Decay function: recent access weighted more
            double heat = 
                queryCount24h * 1.0 +
                queryCount7d * 0.3 +
                queryCount30d * 0.1;
            
            if (heat > 100) return AccessHeat.HOT;
            if (heat > 10) return AccessHeat.WARM;
            if (heat > 1) return AccessHeat.COLD;
            return AccessHeat.FROZEN;
        }
    }
    
    public enum AccessHeat {
        HOT,      // Accessed multiple times per day
        WARM,     // Accessed multiple times per week
        COLD,     // Accessed occasionally (monthly)
        FROZEN;   // Rarely accessed (quarterly or less)
    }
}
```

### 2. Automatic Tier Migration

```java
public class IntelligentTieringService {
    
    public void evaluateTierMigration(Index index) {
        AccessMetrics metrics = accessTracker.getMetrics(index);
        AccessHeat currentHeat = metrics.calculateHeat();
        DataTier currentTier = getCurrentTier(index);
        DataTier recommendedTier = mapHeatToTier(currentHeat);
        
        if (shouldMigrate(currentTier, recommendedTier, metrics)) {
            scheduleMigration(index, currentTier, recommendedTier);
        }
    }
    
    private boolean shouldMigrate(DataTier current, DataTier recommended, AccessMetrics metrics) {
        // Don't migrate for small differences
        if (Math.abs(current.ordinal() - recommended.ordinal()) < 2) {
            return false;
        }
        
        // Require sustained pattern (not one-off spike)
        if (metrics.getObservationDays() < 7) {
            return false;
        }
        
        // Consider migration cost vs benefit
        long migrationCost = estimateMigrationCost(metrics.getIndexSize());
        long monthlySavings = calculateSavings(current, recommended, metrics.getIndexSize());
        
        // ROI: savings must exceed migration cost within 30 days
        return monthlySavings > migrationCost;
    }
}
```

### 3. Configuration

**Enable intelligent tiering**:
```json
PUT /_cluster/settings
{
  "persistent": {
    "cluster.intelligent_tiering.enabled": true,
    "cluster.intelligent_tiering.evaluation_interval": "6h",
    "cluster.intelligent_tiering.min_observation_days": 7
  }
}
```

**Per-index configuration**:
```json
PUT /my-index/_settings
{
  "index.intelligent_tiering.enabled": true,
  "index.intelligent_tiering.heat_thresholds": {
    "hot_queries_per_day": 50,
    "warm_queries_per_week": 20,
    "cold_queries_per_month": 5
  },
  "index.intelligent_tiering.cost_aware": true,
  "index.intelligent_tiering.min_tier": "warm"
}
```

### 4. Predictive Pre-Warming

```java
public class AccessPatternLearner {
    
    public Optional<AccessPattern> detectPattern(List<AccessMetrics> history) {
        // Detect daily pattern
        if (hasPattern(history, Duration.ofDays(1))) {
            return Optional.of(new DailyPattern(extractPeakHours(history)));
        }
        
        // Detect weekly pattern
        if (hasPattern(history, Duration.ofDays(7))) {
            return Optional.of(new WeeklyPattern(extractPeakDays(history)));
        }
        
        // Detect monthly pattern
        if (hasPattern(history, Duration.ofDays(30))) {
            return Optional.of(new MonthlyPattern(extractPeakDates(history)));
        }
        
        return Optional.empty();
    }
}
```

---

## Success Metrics

1. **Cost reduction**: 25-40% storage cost reduction
2. **Performance**: P99 query latency unchanged or improved
3. **Accuracy**: 80% of migrations based on correct access patterns
4. **User satisfaction**: 70% prefer access-based over age-based
5. **Adoption**: Used in 40% of clusters within 1 year

---

## References

- [Elasticsearch Blog Post 07: Storage and Durability](../blog-posts/07-elasticsearch-storage-segments-translog-durability.md)
- [Elasticsearch Blog Post 10: Cost Optimization](../blog-posts/10-running-elasticsearch-cost-effectively-at-scale.md)
- [AWS S3 Intelligent-Tiering](https://aws.amazon.com/s3/storage-classes/intelligent-tiering/)
- [ILM Documentation](https://www.elastic.co/guide/en/elasticsearch/reference/current/index-lifecycle-management.html)

---

**Status**: High ROI, ready for prototyping