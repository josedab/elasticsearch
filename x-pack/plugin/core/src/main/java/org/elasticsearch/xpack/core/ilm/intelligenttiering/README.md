# Intelligent Storage Tiering

This package implements RFC-0009: Intelligent Storage Tiering with Automatic Migration.

## Overview

The intelligent storage tiering system automatically migrates indices between hot, warm, cold, and frozen tiers based on actual access patterns rather than fixed age-based rules. This approach can reduce storage costs by 25-40% while maintaining performance for frequently accessed data.

## Components

### 1. IndexAccessTracker

Tracks access patterns for indices and calculates a "heat" score based on query frequency over different time windows.

**Key Features:**
- Tracks query counts over 24h, 7d, and 30d windows
- Calculates access heat with decay function (recent access weighted more heavily)
- Provides serialization support for distributed cluster communication

**Heat Levels:**
- `HOT`: Accessed multiple times per day (heat > 100)
- `WARM`: Accessed multiple times per week (heat > 10)
- `COLD`: Accessed occasionally, monthly (heat > 1)
- `FROZEN`: Rarely accessed, quarterly or less (heat <= 1)

### 2. IntelligentTieringService

Evaluates whether indices should be migrated between tiers based on access patterns and cost considerations.

**Key Features:**
- Cost-benefit analysis for migrations
- Minimum observation period to avoid reactive migrations
- Configurable tier distance threshold
- ROI calculation (savings must exceed migration cost within 30 days)

### 3. AccessPatternLearner

Detects recurring patterns in access behavior for predictive pre-warming.

**Supported Patterns:**
- **Daily**: Detects peak hours (e.g., business hours 9-5)
- **Weekly**: Detects peak days (e.g., Monday reporting)
- **Monthly**: Detects peak dates (e.g., end-of-month processing)

### 4. IntelligentTieringSettings

Configuration settings for intelligent tiering at both cluster and index levels.

**Cluster Settings:**
- `cluster.intelligent_tiering.enabled`: Enable/disable globally
- `cluster.intelligent_tiering.evaluation_interval`: How often to evaluate (default: 6h)
- `cluster.intelligent_tiering.min_observation_days`: Minimum observation period (default: 7 days)

**Index Settings:**
- `index.intelligent_tiering.enabled`: Enable/disable per index
- `index.intelligent_tiering.heat_thresholds.hot_queries_per_day`: Threshold for HOT tier (default: 50)
- `index.intelligent_tiering.heat_thresholds.warm_queries_per_week`: Threshold for WARM tier (default: 20)
- `index.intelligent_tiering.heat_thresholds.cold_queries_per_month`: Threshold for COLD tier (default: 5)
- `index.intelligent_tiering.cost_aware`: Enable cost-benefit analysis (default: true)
- `index.intelligent_tiering.min_tier`: Minimum tier constraint (values: hot, warm, cold, frozen)

### 5. IntelligentTieringAction

ILM action that can be used in lifecycle policies to enable intelligent tiering.

### 6. IntelligentTieringStep

ILM step that performs the actual evaluation and migration.

## Usage

### Enable at Cluster Level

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

### Enable for Specific Index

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

### Use in ILM Policy

```json
PUT /_ilm/policy/my-policy
{
  "policy": {
    "phases": {
      "hot": {
        "actions": {
          "intelligent_tiering": {
            "enabled": true
          }
        }
      },
      "warm": {
        "min_age": "7d",
        "actions": {
          "intelligent_tiering": {
            "enabled": true
          }
        }
      },
      "cold": {
        "min_age": "30d",
        "actions": {
          "intelligent_tiering": {
            "enabled": true
          }
        }
      }
    }
  }
}
```

## Implementation Notes

### Current Limitations

1. **Access Metrics Collection**: The current implementation uses placeholder metrics. In production, this would integrate with:
   - Index Stats API for real-time query counts
   - Monitoring indices for historical data
   - Custom metrics collector running on a schedule

2. **Pattern Learning**: Pattern detection requires historical data. The system needs to run for at least the minimum observation period before making intelligent decisions.

3. **Cost Model**: The cost calculations use estimated AWS pricing. These should be configured based on actual infrastructure costs.

### Future Enhancements

1. **Machine Learning Integration**: Use ML models to predict future access patterns
2. **Multi-datacenter Support**: Consider data locality and transfer costs
3. **Custom Cost Models**: Allow users to configure their own tier pricing
4. **Access Pattern Visualization**: Dashboard showing access patterns and tier recommendations
5. **Automatic Rollback**: Detect performance degradation after migration and auto-rollback

## Testing

Run the tests with:

```bash
./gradlew :x-pack:plugin:core:test --tests "*intelligenttiering*"
```

## References

- [RFC-0009](../../../../../../../../../rfcs/0009-intelligent-storage-tiering-automation.md)
- [AWS S3 Intelligent-Tiering](https://aws.amazon.com/s3/storage-classes/intelligent-tiering/)
- [Elasticsearch ILM Documentation](https://www.elastic.co/guide/en/elasticsearch/reference/current/index-lifecycle-management.html)
