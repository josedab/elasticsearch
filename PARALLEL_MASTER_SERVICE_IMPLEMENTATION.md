# Parallel Master Service Implementation Guide

## Overview

This document provides implementation details for the Parallel Master Service feature,
which enables concurrent execution of independent cluster state update tasks.

Related RFC: [rfcs/0008-master-service-parallel-execution.md](rfcs/0008-master-service-parallel-execution.md)

## Architecture

### Core Components

#### 1. DependencyKey (`DependencyKey.java`)

Represents a dependency scope for cluster state update tasks.

**Key Features:**
- Supports multiple dependency scopes: CLUSTER, INDEX, SHARD, TENANT
- Tasks with the same `DependencyKey` cannot execute in parallel
- Tasks with different `DependencyKey`s can potentially execute in parallel

**Usage:**
```java
// Index-level dependency
DependencyKey indexKey = DependencyKey.forIndex("my-index");

// Shard-level dependency
DependencyKey shardKey = DependencyKey.forShard(shardId);

// Cluster-level dependency (serializes with everything)
DependencyKey clusterKey = DependencyKey.forCluster();

// Tenant-level dependency
DependencyKey tenantKey = DependencyKey.forTenant("tenant-1");
```

#### 2. DependencyTracker (`DependencyTracker.java`)

Analyzes tasks and groups them by dependencies.

**Key Features:**
- Extracts `DependencyKey` from tasks
- Groups tasks by their dependencies
- Detects conflicts that would prevent parallel execution

**Interface:**
```java
public interface DependencyAware {
    DependencyKey getDependencyKey();
}
```

Tasks implementing this interface can participate in parallel execution.

#### 3. ClusterStateMerger (`ClusterStateMerger.java`)

Merges multiple cluster states computed in parallel.

**Key Features:**
- Merges routing tables, metadata, and cluster blocks
- Validates no conflicts between parallel updates
- Detects modifications to the same resources

**Safety:**
- Throws `IllegalStateException` if conflicts are detected
- Validates that all updates are based on the same base state

#### 4. ParallelMasterService (`ParallelMasterService.java`)

Extension of `MasterService` with parallel execution capability.

**Key Features:**
- Configurable thread pool for parallel execution
- Dynamic enable/disable via cluster settings
- Collects statistics about parallel execution performance

**Settings:**
- `cluster.master_service.parallel.enabled` (default: false)
- `cluster.master_service.parallel.threads` (default: num CPUs)
- `cluster.master_service.parallel.max_concurrent_groups` (default: 8)

## Implementation Status

### Completed Components

✅ **DependencyKey** - Dependency scope representation
✅ **DependencyTracker** - Task dependency analysis
✅ **ClusterStateMerger** - Parallel state merging
✅ **ParallelMasterService** - Parallel execution coordinator
✅ **ParallelExecutionMetrics** - Monitoring and metrics
✅ **Unit Tests** - Test coverage for core components
✅ **Documentation** - User-facing documentation

### Pending Work

The current implementation provides the **foundational framework** for parallel execution.
However, the following work is still required for full integration:

#### Phase 1: Integration (Not Yet Implemented)

1. **Task Execution Pipeline**
   - Modify batch processing to support parallel task groups
   - Implement parallel execution logic in `executeAndPublishBatch`
   - Add CompletableFuture-based parallel coordination

2. **State Merging Integration**
   - Integrate `ClusterStateMerger` into the execution pipeline
   - Add validation before and after merging
   - Implement rollback mechanisms for partial failures

3. **Publication Protocol**
   - Ensure merged states are published correctly
   - Maintain compatibility with existing publication protocol
   - Handle acknowledgments from parallel executions

#### Phase 2: Task Migration (Not Yet Implemented)

Tasks need to be updated to implement `DependencyAware`:

**High Priority:**
- `CreateIndexTask` → INDEX scope
- `DeleteIndexTask` → INDEX scope
- `UpdateSettingsTask` → INDEX scope
- `ShardStartedTask` → SHARD scope
- `ShardFailedTask` → SHARD scope

**Medium Priority:**
- `PutMappingTask` → INDEX scope
- `IndicesAliasesTask` → INDEX scope (if single index)
- Snapshot/restore tasks → depends on scope

**Low Priority (remain CLUSTER scope):**
- `VotingConfigUpdateTask`
- `MasterNodeChangePredicate`
- Global cluster settings tasks

#### Phase 3: Testing & Validation (Not Yet Implemented)

1. **Integration Tests**
   - Test parallel execution of independent tasks
   - Test serialization of dependent tasks
   - Test conflict detection and prevention
   - Test state merging correctness

2. **Performance Tests**
   - Benchmark serial vs parallel execution
   - Measure throughput improvements
   - Profile CPU and memory usage
   - Test under high load (>1000 ops/sec)

3. **Chaos Tests**
   - Random failures during parallel execution
   - Master failover during parallel execution
   - Network partitions during publication
   - Resource exhaustion scenarios

4. **Correctness Validation**
   - Verify no data loss
   - Verify no inconsistencies
   - Verify proper ordering semantics
   - Compare parallel vs serial results

#### Phase 4: Production Hardening (Not Yet Implemented)

1. **Monitoring & Observability**
   - Expose metrics via REST API
   - Add logging for debugging
   - Create dashboards for monitoring
   - Alert on high conflict rates

2. **Auto-Tuning**
   - Automatic thread pool sizing
   - Adaptive parallelism based on load
   - Automatic fallback to serial on errors

3. **Documentation**
   - Migration guide for plugin developers
   - Performance tuning guide
   - Troubleshooting guide

## How to Use (Current Implementation)

### 1. Create a Dependency-Aware Task

```java
public class MyIndexTask implements ClusterStateTaskListener, DependencyAware {
    private final String indexName;

    public MyIndexTask(String indexName) {
        this.indexName = indexName;
    }

    @Override
    public DependencyKey getDependencyKey() {
        return DependencyKey.forIndex(indexName);
    }

    @Override
    public void onFailure(Exception e) {
        // Handle failure
    }
}
```

### 2. Enable Parallel Execution

```bash
PUT /_cluster/settings
{
  "persistent": {
    "cluster.master_service.parallel.enabled": true,
    "cluster.master_service.parallel.threads": 4
  }
}
```

### 3. Monitor Performance

```bash
GET /_cluster/stats
```

## Testing

### Run Unit Tests

```bash
./gradlew :server:test --tests "org.elasticsearch.cluster.service.DependencyKeyTests"
./gradlew :server:test --tests "org.elasticsearch.cluster.service.DependencyTrackerTests"
./gradlew :server:test --tests "org.elasticsearch.cluster.service.ClusterStateMergerTests"
```

### Example Test

```java
public void testParallelExecution() {
    DependencyTracker tracker = new DependencyTracker();

    List<TestTask> tasks = Arrays.asList(
        new TestTask(DependencyKey.forIndex("index-1")),
        new TestTask(DependencyKey.forIndex("index-2")),
        new TestTask(DependencyKey.forIndex("index-3"))
    );

    Map<DependencyKey, List<TestTask>> groups = tracker.groupByDependencies(tasks);

    // These tasks should be in 3 different groups (can run in parallel)
    assertEquals(3, groups.size());
}
```

## Design Decisions

### 1. Conservative Default (Disabled)

Parallel execution is **disabled by default** because:
- It's an experimental feature requiring extensive validation
- Potential for subtle bugs in concurrent execution
- Not all tasks implement `DependencyAware` yet
- Users should opt-in explicitly

### 2. Cluster-Level Fallback

Tasks not implementing `DependencyAware` get `CLUSTER` scope:
- Ensures safety (serializes unknown tasks)
- Backward compatible with existing code
- Provides incremental migration path

### 3. Conflict Detection

Strict validation prevents concurrent modification:
- Better to serialize than risk inconsistency
- Conflicts indicate bugs in dependency tracking
- Can be relaxed in future versions if proven safe

### 4. Thread Pool Sizing

Default to number of CPU cores:
- Balances parallelism with overhead
- Prevents excessive context switching
- Can be tuned based on workload

## Future Enhancements

### 1. Optimistic Concurrency

Execute speculatively and resolve conflicts on merge:
- Higher parallelism potential
- Requires more sophisticated conflict resolution
- May waste work on rollbacks

### 2. Adaptive Parallelism

Automatically adjust based on:
- Current load and queue depth
- Historical conflict rates
- Available system resources
- Success/failure rates

### 3. Fine-Grained Dependencies

Support for:
- Field-level dependencies in mappings
- Setting-level dependencies
- Cross-index dependencies (aliases, templates)

### 4. Distributed Parallel Execution

Distribute parallel task groups across multiple masters:
- Requires coordination protocol
- Increases complexity significantly
- Potential for even higher throughput

## Known Limitations

1. **Not Fully Integrated**: Core framework only, not yet wired into execution pipeline
2. **No Task Migration**: Existing tasks don't implement `DependencyAware`
3. **Limited Testing**: Unit tests only, no integration or performance tests
4. **Experimental Status**: Subject to significant changes
5. **Overhead**: Dependency analysis adds latency for small batches

## Contributing

To extend this implementation:

1. Implement `DependencyAware` in your tasks
2. Add appropriate dependency scopes
3. Test parallel execution thoroughly
4. Update documentation with findings

## References

- RFC: [rfcs/0008-master-service-parallel-execution.md](rfcs/0008-master-service-parallel-execution.md)
- Documentation: [docs/reference/cluster/parallel-master-service.asciidoc](docs/reference/cluster/parallel-master-service.asciidoc)
- Related Issue: Cluster state update throughput bottleneck
