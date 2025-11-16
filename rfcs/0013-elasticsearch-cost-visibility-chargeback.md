# RFC-0013: Elasticsearch Cost Visibility and Chargeback System

**Status**: Draft  
**Priority**: P2 (Medium)  
**Category**: Cost Optimization  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Implement comprehensive cost visibility and chargeback capabilities that track resource consumption per index, per team, and per query, enabling data-driven cost optimization decisions and fair cost allocation in multi-tenant environments.

## Motivation

### The Invisible Cost Problem

**Current state**: Elasticsearch costs are opaque
- Teams don't know their resource consumption
- No accountability for expensive queries
- Can't identify cost optimization opportunities
- No fair allocation in shared clusters

**Example scenario**: $50K/month Elasticsearch cluster
```
Who's consuming resources?
  Team A: ???
  Team B: ???
  Team C: ???
  Shared: ???

Which indices are expensive?
  logs-*: ???
  products: ???
  analytics-*: ???
```

**Without visibility**: No incentive to optimize, costs grow unbounded.

### Real-World Impact

**Case Study**: SaaS company with 100 teams, shared Elasticsearch
```
Problem:
  - Total cost: $85K/month
  - Top 3 teams: 70% of usage
  - Bottom 20 teams: 5% of usage
  - No one knows their contribution

After implementing chargeback:
  - Team A sees $45K/month bill → optimizes to $18K
  - Team B sees $15K/month → switches to ClickHouse for logs
  - Total cost: $38K/month ($47K saved = 55% reduction!)
```

**Key insight**: Visibility drives optimization.

---

## Detailed Design

### 1. Resource Consumption Tracking

```java
public class ResourceConsumptionTracker {
    
    public void trackQuery(SearchRequest request, SearchResponse response) {
        String costCenter = extractCostCenter(request);
        
        ConsumptionRecord record = new ConsumptionRecord(
            costCenter,
            response.getTook().millis(),
            estimateCPUMillis(response),
            estimateMemoryBytes(response),
            estimateNetworkBytes(response)
        );
        
        consumptionStore.record(record);
    }
}
```

### 2. Cost Calculation Engine

```java
public class CostCalculationEngine {
    
    public MonthlyCost calculateIndexCost(String index, YearMonth month) {
        ConsumptionMetrics metrics = getMetrics(index, month);
        
        // Storage costs
        double storageCost = 
            metrics.primaryStorageBytes * COST_PER_GB_HOT +
            metrics.replicaStorageBytes * COST_PER_GB_HOT +
            metrics.snapshotStorageBytes * COST_PER_GB_S3;
        
        // Compute costs
        double computeCost = 
            (metrics.indexingCPUMillis + metrics.searchCPUMillis) * 
            COST_PER_CPU_HOUR / (3600 * 1000);
        
        return new MonthlyCost(storageCost, computeCost, ...);
    }
}
```

### 3. Chargeback API

**Get cost breakdown**:
```bash
GET /_cost/summary?period=2024-11&group_by=cost_center

{
  "total_cost": 42500.00,
  "by_cost_center": [
    {
      "cost_center": "team-a",
      "total_cost": 18750.00,
      "percentage": 44.1,
      "breakdown": {
        "storage": 12000.00,
        "compute": 5500.00,
        "memory": 1000.00,
        "network": 250.00
      }
    }
  ]
}
```

### 4. Cost Tags

```json
PUT /my-index
{
  "settings": {
    "index.cost_center": "team-a",
    "index.application": "web-app",
    "index.owner": "john@company.com"
  }
}
```

### 5. Budget Enforcement

```bash
PUT /_cost/budget
{
  "cost_center": "team-a",
  "monthly_limit": 10000.00,
  "alert_threshold": 0.8
}
```

---

## Drawbacks

1. **Overhead**: Tracking adds CPU and storage overhead
2. **Complexity**: Cost models can be inaccurate
3. **Privacy**: Query-level tracking concerns
4. **Attribution**: Shared resources hard to allocate
5. **Gaming**: Teams may game the system

---

## Implementation Guidance

### Phase 1: Consumption Tracking (4 weeks)
- Metrics collection infrastructure
- Storage in time-series index
- Basic cost calculation

### Phase 2: Chargeback API (3 weeks)
- REST endpoints
- Cost aggregation
- Report generation

### Phase 3: Budget Enforcement (2 weeks)
- Budget configuration
- Alerting
- Optional enforcement

---

## Success Metrics

1. **Adoption**: Used in 30% of multi-tenant clusters
2. **Cost reduction**: 25-40% after chargeback
3. **Accuracy**: ±10% of actual costs
4. **Satisfaction**: 70% find helpful

---

## References

- [Elasticsearch Blog Post 10: Cost Optimization](../blog-posts/10-running-elasticsearch-cost-effectively-at-scale.md)
- [AWS Cost Explorer](https://aws.amazon.com/aws-cost-management/aws-cost-explorer/)
- [Kubernetes Cost Allocation](https://www.kubecost.com/)

---

**Status**: High value for multi-tenant deployments