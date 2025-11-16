# Elasticsearch Cost Visibility and Chargeback

This package implements comprehensive cost tracking and chargeback capabilities for Elasticsearch, enabling organizations to understand resource consumption and allocate costs fairly across teams and applications.

## Overview

The cost tracking system provides:

- **Resource Consumption Tracking**: Monitors CPU, memory, network, and storage usage per index and cost center
- **Cost Calculation**: Converts resource usage into monetary costs using configurable rates
- **Chargeback API**: REST endpoints for retrieving cost breakdowns
- **Cost Tags**: Index-level metadata for cost attribution
- **Budget Enforcement**: Set limits and receive alerts when budgets are exceeded

## Architecture

### Core Components

1. **ConsumptionRecord**: Data model for individual resource consumption events
2. **ResourceConsumptionTracker**: Tracks and aggregates resource usage
3. **CostCalculationEngine**: Calculates monetary costs from resource metrics
4. **CostTrackingService**: Main service coordinating all cost tracking operations
5. **REST API**: Endpoints for accessing cost data

### Data Flow

```
Search/Index Request
    ↓
ResourceConsumptionTracker (captures metrics)
    ↓
CostCalculationEngine (calculates costs)
    ↓
REST API (exposes data)
```

## Usage

### 1. Tag Indices with Cost Centers

When creating an index, add cost metadata:

```bash
PUT /my-index
{
  "settings": {
    "index.cost.center": "team-a",
    "index.cost.application": "web-app",
    "index.cost.owner": "john@company.com",
    "index.cost.environment": "production"
  }
}
```

### 2. Retrieve Cost Statistics

Get cost breakdown by index:

```bash
GET /_cost/stats
```

Response:
```json
{
  "total_cost": "425.50",
  "breakdown": [
    {
      "identifier": "logs-2024",
      "total_cost": "125.75",
      "percentage": "29.5",
      "costs": {
        "storage": "80.00",
        "compute": "35.50",
        "memory": "8.25",
        "network": "2.00"
      }
    }
  ]
}
```

Get cost breakdown by cost center:

```bash
GET /_cost/stats?group_by=cost_center
```

### 3. Set Budget Limits

Configure monthly budget for a cost center:

```bash
PUT /_cost/budget
{
  "cost_center": "team-a",
  "monthly_limit": 10000.00,
  "alert_threshold": 0.8
}
```

This will trigger alerts when team-a reaches 80% of their $10,000 monthly budget.

## Configuration

### Cluster Settings

Configure cost rates at the cluster level:

```bash
PUT /_cluster/settings
{
  "persistent": {
    "cost.tracking.enabled": true,
    "cost.rate.storage_per_gb_month": 0.10,
    "cost.rate.cpu_per_hour": 0.05,
    "cost.rate.memory_per_gb_hour": 0.01,
    "cost.rate.network_per_gb": 0.09
  }
}
```

### Default Rates

- **Storage**: $0.10 per GB/month
- **CPU**: $0.05 per CPU hour
- **Memory**: $0.01 per GB-hour
- **Network**: $0.09 per GB transferred

These rates approximate AWS pricing but can be customized for your environment.

## API Reference

### GET /_cost/stats

Retrieve cost statistics.

**Parameters:**
- `group_by` (optional): `index` or `cost_center` (default: `index`)

**Response:**
- `total_cost`: Total cost across all resources
- `breakdown`: Array of cost breakdowns per identifier

### PUT /_cost/budget

Set budget limit for a cost center.

**Request Body:**
- `cost_center`: Cost center identifier
- `monthly_limit`: Maximum monthly spend in USD
- `alert_threshold`: Percentage (0-1) at which to trigger alerts

## Implementation Details

### Cost Estimation

The system estimates costs using the following formulas:

1. **Storage Cost** = (Storage GB) × (Rate per GB/month) / 730 hours
2. **Compute Cost** = (CPU milliseconds) × (Rate per CPU hour) / (3,600,000 ms)
3. **Memory Cost** = (Memory GB-hours) × (Rate per GB-hour)
4. **Network Cost** = (Network GB) × (Rate per GB)

### Resource Metrics

- **CPU Time**: Estimated as 2x wall clock time for search queries
- **Memory**: Estimated based on number of hits (10KB per hit)
- **Network**: Estimated based on response size (5KB per hit)
- **Storage**: Actual disk usage from shard statistics

Note: These are conservative estimates. For production use, consider integrating with actual system metrics.

### Performance Considerations

- Uses `LongAdder` for lock-free metric updates
- Metrics are cached with configurable TTL
- Minimal overhead on query execution path
- Can be disabled with `cost.tracking.enabled: false`

## Use Cases

### Multi-Tenant Environments

```bash
# Team A's indices
PUT /team-a-logs
{"settings": {"index.cost.center": "team-a"}}

# Team B's indices
PUT /team-b-analytics
{"settings": {"index.cost.center": "team-b"}}

# Get costs by team
GET /_cost/stats?group_by=cost_center
```

### Chargeback Reporting

```bash
# Monthly cost report
GET /_cost/stats?group_by=cost_center

# Generate invoices based on cost breakdown
# Allocate shared cluster costs fairly
```

### Cost Optimization

```bash
# Identify expensive indices
GET /_cost/stats

# Investigate high-cost indices
# Optimize queries, reduce replicas, or archive old data
```

## Future Enhancements

Potential improvements for future versions:

1. **Historical Tracking**: Store cost data in time-series index for trend analysis
2. **Real-time Alerts**: Integrate with alerting framework for budget notifications
3. **Cost Forecasting**: Predict future costs based on usage trends
4. **Query-level Attribution**: Track costs per individual query
5. **Integration with Cloud Providers**: Import actual infrastructure costs
6. **Cost Dashboards**: Pre-built Kibana dashboards for cost visualization

## Testing

Run unit tests:

```bash
./gradlew test --tests "org.elasticsearch.cost.*"
```

## References

- RFC-0013: Elasticsearch Cost Visibility and Chargeback
- Blog Post: Running Elasticsearch Cost-Effectively at Scale
- AWS Cost Explorer
- Kubernetes Cost Allocation (kubecost)
