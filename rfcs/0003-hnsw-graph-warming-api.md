# RFC-0003: HNSW Graph Warming API

**Status**: Draft  
**Priority**: P1 (High)  
**Category**: Vector Search Performance  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Introduce a graph warming API to pre-load HNSW vector graphs into memory before search traffic, eliminating cold start penalties and enabling predictable query latency for vector search workloads.

## Motivation

### Current Cold Start Problem

HNSW graphs are memory-mapped from disk and loaded on-demand:

```java
// First query after segment creation or restart
KnnFloatVectorQuery query1 = new KnnFloatVectorQuery(...);
query1.search();  
// → Graph loads into page cache (100-200ms cold start penalty)

// Subsequent queries
KnnFloatVectorQuery query2 = new KnnFloatVectorQuery(...);
query2.search();  
// → Graph already in page cache (5-10ms)
```

**Impact**:
- **First query**: 100-200ms latency (10-20× slower than warm)
- **After restart**: All graphs cold (cluster-wide latency spike)
- **New segments**: Each new segment has cold graph
- **Unpredictable performance**: Same query varies 20× in latency

### Real-World Scenarios

**Scenario 1: Cluster Restart**
```
09:00 - Restart node-1 for upgrade
09:01 - Node-1 rejoins cluster
09:02 - First queries hit node-1: 150ms P99 ← Cold graphs!
09:10 - Queries normalized: 8ms P99 ← Warm graphs
```

**Impact**: 8 minutes of degraded performance

**Scenario 2: New Segment Creation**
```
15:30:00 - Refresh creates new segment (1GB vectors)
15:30:01 - First query hits new segment: 180ms
15:30:02 - Second query: 12ms
```

**Impact**: Every refresh creates cold start penalty

**Scenario 3: Rolling Deployment**
```
10:00 - Start rolling restart (12 nodes)
10:05 - Node 1-3 restarted (cold)
10:10 - Node 4-6 restarted (cold)
10:15 - Node 7-9 restarted (cold)
10:20 - Node 10-12 restarted (cold)
```

**Impact**: 20+ minutes of degraded cluster performance

### Competitive Landscape

**Pinecone**: Graphs always in memory (serverless architecture)

**Weaviate**: Pre-warming on startup (automatic)

**Qdrant**: 
```python
client.warmup(
    collection_name="articles",
    fields=["embedding"]
)
```

**Elasticsearch**: No warming mechanism (users send dummy queries)

---

## Detailed Design

### 1. Graph Warming API

**Warm specific indices and fields**:
```bash
POST /_vector/warm
{
  "indices": ["products", "articles"],
  "fields": ["title_embedding", "description_embedding"],
  "priority": "high",
  "async": false
}
```

**Response**:
```json
{
  "task": "abc123",
  "warming": {
    "total_graphs": 24,
    "total_bytes": 15728640000,
    "estimated_time_seconds": 45
  }
}
```

**Warm all vector fields**:
```bash
POST /_vector/warm
{
  "indices": ["products"],
  "async": true
}
```

**Warm on node**:
```bash
POST /_nodes/node-1,node-2/_vector/warm
{
  "indices": ["*"]
}
```

### 2. Automatic Warming Triggers

**On node startup**:
```yaml
# elasticsearch.yml
vector.auto_warm.enabled: true
vector.auto_warm.indices: ["products*", "articles*"]
vector.auto_warm.delay: 30s  # Wait for cluster stable
vector.auto_warm.priority: medium
```

**On segment creation**:
```json
{
  "settings": {
    "index.vector.warm_on_refresh": true,
    "index.vector.warm_threshold": "100mb"  // Only warm segments >100MB
  }
}
```

**On shard allocation**:
```
Shard allocated to new node → Automatically warm graphs before serving traffic
```

### 3. Warming Implementation

```java
public class VectorGraphWarmer {
    private final IndicesService indicesService;
    private final ThreadPool threadPool;
    
    public WarmingTask warmGraphs(
        String[] indices,
        String[] fields,
        Priority priority
    ) {
        List<GraphWarmingJob> jobs = new ArrayList<>();
        
        for (String index : indices) {
            IndexService indexService = indicesService.indexService(index);
            for (IndexShard shard : indexService.shards()) {
                Engine.Searcher searcher = shard.acquireSearcher("graph_warming");
                try {
                    for (LeafReaderContext ctx : searcher.getIndexReader().leaves()) {
                        for (String field : fields) {
                            jobs.add(new GraphWarmingJob(ctx, field));
                        }
                    }
                } finally {
                    searcher.close();
                }
            }
        }
        
        // Execute warming jobs based on priority
        ExecutorService executor = threadPool.executor(
            priority == Priority.HIGH ? ThreadPool.Names.WARMER : ThreadPool.Names.GENERIC
        );
        
        return new WarmingTask(jobs, executor);
    }
}

class GraphWarmingJob implements Runnable {
    private final LeafReaderContext context;
    private final String fieldName;
    
    @Override
    public void run() {
        // Load graph into page cache by iterating
        KnnVectorValues values = context.reader().getVectorValues(fieldName);
        HnswGraph graph = getHnswGraph(values);
        
        // Touch all graph nodes (forces mmap read)
        int entry = graph.entryNode();
        Set<Integer> visited = new HashSet<>();
        warmNode(graph, entry, 0, visited);
    }
    
    private void warmNode(HnswGraph graph, int node, int layer, Set<Integer> visited) {
        if (visited.contains(node)) return;
        visited.add(node);
        
        // Read neighbors (forces page load)
        graph.seek(layer, node);
        int neighbor;
        while ((neighbor = graph.nextNeighbor()) != NO_MORE_DOCS) {
            warmNode(graph, neighbor, layer, visited);
        }
        
        // Recurse to lower layers
        if (layer > 0) {
            warmNode(graph, node, layer - 1, visited);
        }
    }
}
```

### 4. Monitoring and Progress

**Warming status**:
```bash
GET /_vector/warm/abc123

{
  "task_id": "abc123",
  "status": "running",
  "progress": {
    "completed_graphs": 18,
    "total_graphs": 24,
    "percent": 75,
    "elapsed_time_millis": 34000,
    "estimated_remaining_millis": 11000
  },
  "details": [
    {
      "index": "products",
      "shard": 0,
      "field": "embedding",
      "status": "completed",
      "bytes_warmed": 2147483648,
      "duration_millis": 12000
    },
    {
      "index": "products",
      "shard": 1,
      "field": "embedding",
      "status": "running",
      "bytes_warmed": 1073741824,
      "duration_millis": 8000
    }
  ]
}
```

**Cancel warming**:
```bash
DELETE /_vector/warm/abc123
```

### 5. Integration with Allocation Awareness

**Delay shard serving until warmed**:
```yaml
cluster.routing.allocation.awareness.attributes: rack
cluster.routing.allocation.vector_warm_before_search: true
```

**Behavior**:
```
1. Shard allocated to node-5
2. Warm vector graphs (background)
3. Mark shard as WARMED_INITIALIZING (new state)
4. Once warmed, transition to STARTED
5. Begin serving search traffic
```

**Benefits**: Eliminates cold start for newly allocated shards

### 6. Persistent Graph Cache (Advanced)

**Optional persistent caching**:
```yaml
# elasticsearch.yml
vector.persistent_cache.enabled: true
vector.persistent_cache.path: /var/lib/elasticsearch/graph_cache
vector.persistent_cache.max_size: 100gb
```

**On shutdown**:
```java
@Override
public void onIndexShardClosed(ShardId shardId, IndexShard shard) {
    if (persistentCacheEnabled) {
        // Snapshot warmed graphs to disk
        persistGraphCache(shard, cacheDirectory);
    }
}
```

**On startup**:
```java
@Override
public void afterIndexShardStarted(IndexShard shard) {
    if (persistentCacheEnabled && cacheExists(shard)) {
        // Restore graphs from cache
        restoreGraphCache(shard, cacheDirectory);
    }
}
```

**Benefits**: Zero cold start after restarts (if graphs unchanged)

---

## Drawbacks

1. **Resource consumption**: Warming consumes CPU, memory, disk I/O
2. **Delayed availability**: Shards not searchable until warmed (if enabled)
3. **Complexity**: New API surface and configuration options
4. **Storage overhead**: Persistent cache requires 2× graph storage
5. **Coordination complexity**: Managing warming across distributed cluster

---

## Alternatives

### Alternative 1: Automatic dummy queries

Elasticsearch automatically sends dummy queries to warm graphs.

**Pros**: No user action needed  
**Cons**: 
- Wastes query resources
- Inefficient (only warms accessed paths, not full graph)
- Hard to control timing

**Verdict**: Not recommended

### Alternative 2: mlock graphs in memory

Use Linux `mlock` to pin graphs in memory.

```yaml
vector.mlock_graphs: true
```

**Pros**: Graphs never evicted  
**Cons**:
- Requires significant RAM
- Not portable (Linux-specific)
- Can cause system instability if overused

**Verdict**: Too risky for general use

### Alternative 3: Eager loading (always warm)

Load all graphs on segment creation.

**Pros**: No cold starts ever  
**Cons**: 
- Significant indexing overhead
- Memory pressure during indexing
- Not scalable for large indices

**Verdict**: Not practical

### Alternative 4: Client-side warming

Users responsible for sending warming queries.

**Pros**: Zero Elasticsearch changes  
**Cons**: 
- Requires user coordination
- Inefficient
- Error-prone

**Verdict**: Current workaround, not acceptable long-term

---

## Unresolved Questions

1. **Warming prioritization**: How to prioritize graphs when resources limited?
   - By access frequency?
   - By shard criticality?
   - User-specified priority?
   
2. **Partial warming**: What if warming times out partway?
   - Should partial warming be kept?
   - How to resume?

3. **Memory pressure**: What if warming would exceed available memory?
   - Reject warming request?
   - Warm subset?
   - Evict other caches?

4. **Cross-AZ warming**: Should warming happen on all replicas?
   - Proposed: Yes, warm primary and all replicas

5. **Warming metrics**: What metrics to expose?
   - Proposed: warming_time, graph_size, cache_hit_rate

---

## Implementation Guidance

### Phase 1: Basic Warming API (3 weeks)

**Week 1: Core Infrastructure**
```java
// New class: VectorGraphWarmer
- warmGraphs(indices, fields) → WarmingTask
- GraphWarmingJob (Runnable)
- Warming status tracking
```

**Week 2: REST API**
```java
// New REST handler: RestVectorWarmAction
POST /_vector/warm
GET /_vector/warm/{task_id}
DELETE /_vector/warm/{task_id}
```

**Week 3: Testing**
- Unit tests for warming logic
- Integration tests with real indices
- Performance benchmarks (cold vs warm)

### Phase 2: Automatic Warming (2 weeks)

**Week 4: On Startup**
```java
// Integrate with IndicesService
@Override
public void onNodeStarted() {
    if (autoWarmEnabled) {
        warmConfiguredIndices();
    }
}
```

**Week 5: On Allocation**
```java
// Integrate with IndexShard
@Override
public void afterShardStarted(IndexShard shard) {
    if (warmBeforeSearch) {
        warmShardGraphs(shard).get();  // Block until warmed
    }
}
```

### Phase 3: Persistent Cache (4 weeks)

**Week 6-7: Cache Infrastructure**
- Cache file format
- Checksum validation
- Version compatibility

**Week 8-9: Integration**
- Snapshot on shutdown
- Restore on startup
- Cache eviction policies

### Phase 4: Advanced Features (2 weeks)

**Week 10: Intelligent Warming**
- Warm based on query frequency
- Predictive warming (access patterns)

**Week 11: Monitoring**
- Warming metrics
- Cache hit rates
- Performance dashboards

---

## Success Metrics

1. **Cold start elimination**: 0% queries with >50ms latency due to graph loading
2. **Restart recovery**: <2 minutes to warm state after node restart
3. **Predictable latency**: P99/P50 latency ratio <3.0 (vs >10.0 currently)
4. **Resource efficiency**: Warming uses <10% CPU during off-peak
5. **Adoption**: Used in 50%+ of vector search deployments within 6 months

---

## Security and Permissions

**New privilege**: `manage_vector_warming`

```json
{
  "cluster": ["manage_vector_warming"],
  "indices": [
    {
      "names": ["products"],
      "privileges": ["warm_vectors"]
    }
  ]
}
```

**Rationale**: Warming consumes cluster resources, should be privileged operation.

---

## API Specification

### Warm Request

```json
POST /_vector/warm
{
  "indices": ["index1", "index2"],          // Required
  "fields": ["embedding", "image_vector"],  // Optional (default: all)
  "priority": "high",                        // Optional: low, medium, high
  "async": true,                            // Optional: background task
  "wait_for_completion": false,             // Optional: block until done
  "timeout": "5m"                           // Optional: max time to wait
}
```

### Warm Response

```json
{
  "task": "oTUltX4IQMOUUVeiohTt8A:12345",
  "acknowledged": true,
  "warming": {
    "indices": 2,
    "shards": 12,
    "graphs": 24,
    "total_bytes": 15728640000,
    "estimated_time_seconds": 45
  }
}
```

### Status Request

```bash
GET /_vector/warm/oTUltX4IQMOUUVeiohTt8A:12345
```

### Cancel Request

```bash
DELETE /_vector/warm/oTUltX4IQMOUUVeiohTt8A:12345
```

---

## Configuration Options

### Node-level Settings

```yaml
# elasticsearch.yml

# Enable automatic warming on startup
vector.auto_warm.enabled: true
vector.auto_warm.indices: ["products*", "articles*"]
vector.auto_warm.delay: 30s
vector.auto_warm.priority: medium

# Persistent graph cache
vector.persistent_cache.enabled: false
vector.persistent_cache.path: /var/lib/elasticsearch/graph_cache
vector.persistent_cache.max_size: 100gb

# Warming thread pool
thread_pool.warmer.size: 4
thread_pool.warmer.queue_size: 10
```

### Index-level Settings

```json
{
  "settings": {
    "index.vector.warm_on_refresh": false,
    "index.vector.warm_on_allocation": true,
    "index.vector.warm_threshold": "100mb",
    "index.vector.warm_priority": "high"
  }
}
```

### Cluster-level Settings

```bash
PUT /_cluster/settings
{
  "persistent": {
    "vector.warming.max_concurrent_graphs": 8,
    "vector.warming.throttle_bytes_per_sec": "500mb"
  }
}
```

---

## Monitoring and Observability

### Metrics Exposed

```bash
GET /_nodes/stats/vector_warming

{
  "nodes": {
    "node-1": {
      "vector_warming": {
        "current_warming_tasks": 2,
        "completed_warming_tasks": 145,
        "failed_warming_tasks": 3,
        "total_graphs_warmed": 892,
        "total_bytes_warmed": 1258291200000,
        "total_warming_time_millis": 456789,
        "cache_hits": 1245,
        "cache_misses": 892
      }
    }
  }
}
```

### Query-level Metrics

```json
{
  "profile": {
    "shards": [{
      "vector_search": {
        "graph_load_time_nanos": 125000,
        "graph_was_cold": false,
        "warming_task_id": "abc123"
      }
    }]
  }
}
```

---

## Implementation Complexity

### Files to Create
1. `VectorGraphWarmer.java` - Core warming logic
2. `RestVectorWarmAction.java` - REST API handler
3. `GraphWarmingTask.java` - Task management
4. `PersistentGraphCache.java` - Optional caching

### Files to Modify
1. `IndicesService.java` - Integrate startup warming
2. `IndexShard.java` - Integrate allocation warming
3. `InternalEngine.java` - Track graph load times

**Estimated effort**: 8-11 weeks total

---

## Performance Analysis

### Warming Overhead

**Time to warm** (varies by graph size):

| **Vectors** | **Dims** | **Graph Size** | **Warm Time** | **Method** |
|-------------|----------|----------------|---------------|------------|
| 1M | 768 | 96 MB | 3-5s | Graph traversal |
| 10M | 768 | 960 MB | 30-45s | Graph traversal |
| 100M | 768 | 9.6 GB | 5-8min | Graph traversal |
| 100M | 1536 | 19.2 GB | 10-15min | Graph traversal |

**Optimizations**:
- Parallel warming across segments
- Sequential I/O (better for HDD)
- Throttling to avoid I/O saturation

### Resource Requirements

**CPU**: 1-2 cores per warming task (graph traversal)  
**Memory**: Graph size (mmap'd into page cache)  
**Disk I/O**: Sequential reads (500 MB/s on SSD)  
**Network**: Zero (local operation)

**Recommendation**: Warm during off-peak hours or on node startup

---

## Rollout Strategy

### Phase 1: Manual Warming (Months 1-3)

- Release warming API
- Document best practices
- Gather feedback from early adopters

### Phase 2: Automatic Warming (Months 4-6)

- Enable automatic warming on allocation
- Add persistent cache support
- Optimize warming performance

### Phase 3: Default Behavior (Months 7-9)

- Enable auto-warming by default for new indices
- Integrate with rolling restart procedures
- Add intelligent warming (access pattern based)

---

## References

- [Elasticsearch Blog Post 06: HNSW Algorithm](../blog-posts/06-hnsw-in-elasticsearch-vector-indexing.md)
- [Lucene HNSW Graph Structure](https://github.com/apache/lucene/blob/main/lucene/core/src/java/org/apache/lucene/util/hnsw/HnswGraph.java)
- [Qdrant Warming Documentation](https://qdrant.tech/documentation/guides/optimization/#warming-up)
- Linux mmap and page cache behavior

---

**Status**: Ready for implementation and benchmarking