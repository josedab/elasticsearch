# RFC-0011: Incremental Segment Merging for Write Amplification Reduction

**Status**: Draft  
**Priority**: P2 (Medium)  
**Category**: Performance Optimization  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Introduce incremental segment merging that reuses unchanged blocks from source segments instead of rewriting entire segments, reducing I/O amplification by 60-75% for time-series and append-mostly workloads.

## Motivation

### The Write Amplification Problem

From storage layer analysis (Blog Post 07), Lucene's merge process has significant I/O amplification:

**Current merge behavior**:
```
Segment A: 100MB (10K docs)
Segment B: 100MB (10K docs)
Merge A + B:
  Read: 200MB
  Write: 200MB
  Total I/O: 400MB (2× data size)
```

**Over document lifetime** (typical):
```
Write → Segment 1 (10MB)
Merge → Segment 2 (100MB)   ← 1st rewrite
Merge → Segment 3 (1GB)     ← 2nd rewrite
Merge → Segment 4 (10GB)    ← 3rd rewrite

Total writes: 10MB × 4 = 40MB
I/O amplification: 4×
```

**For write-heavy workload** (50K docs/sec):
```
Daily writes: 50K × 86,400 = 4.3B docs × 1KB = 4.3TB
With 4× amplification: 17.2TB actual disk writes
```

**Impact on hardware**:
- SSD wear (limited write cycles)
- Disk bandwidth saturation
- CPU cycles for compression/decompression
- Query latency spikes during large merges

### Opportunity: Incremental Merging

**Key insight**: For time-series and append-mostly data, most blocks are **unchanged** during merge.

**Example** (time-series data):
```
Segment A: [2024-01-01 00:00 - 01:00] - 100MB, 50 blocks
Segment B: [2024-01-01 01:00 - 02:00] - 100MB, 50 blocks

Merge A + B:
  Overlap: 0% (non-overlapping time ranges)
  
Current: Read 200MB, write 200MB = 400MB I/O
Proposed: Link to 100 blocks = 100KB metadata I/O (99.95% reduction!)
```

**Even with updates**:
```
Segment A: 100MB, 20% updated (20MB changed, 80MB unchanged)
Segment B: 100MB, 100% new data

Current: Read 200MB, write 200MB = 400MB I/O
Proposed: 
  - Rewrite changed 20MB from A
  - Link 80MB unchanged from A  
  - Write 100MB from B
  - Total: 120MB write + 20MB read = 140MB I/O (65% reduction)
```

---

## Detailed Design

### 1. Block-Level Segment References

**Lucene segment with block references**:
```
segment_3 (merged):
  metadata.json:
    {
      "blocks": [
        {"source": "segment_3", "offset": 0, "length": 20MB},
        {"source": "segment_1", "offset": 10MB, "length": 40MB},
        {"source": "segment_2", "offset": 0, "length": 100MB}
      ],
      "dependencies": ["segment_1", "segment_2"]
    }
```

### 2. Merge Strategy

```java
public class IncrementalMergePolicy extends FilterMergePolicy {
    
    @Override
    public MergeSpecification findMerges(MergeContext mergeContext) throws IOException {
        MergeSpecification baseSpec = super.findMerges(mergeContext);
        if (baseSpec == null) return null;
        
        for (OneMerge merge : baseSpec.merges) {
            MergeAnalysis analysis = analyzeMerge(merge);
            
            if (analysis.getUnchangedRatio() > 0.5) {
                merge.setMergeStrategy(MergeStrategy.INCREMENTAL);
            }
        }
        
        return baseSpec;
    }
}
```

---

## Drawbacks

1. **Complexity**: Major Lucene refactoring required
2. **Reference chains**: Need to bound reference depth
3. **Deletion complexity**: Can't delete referenced segments
4. **Read overhead**: Small penalty for following references
5. **Compaction**: Eventually need traditional merge

---

## Alternatives

### Alternative 1: Better Merge Scheduling

**Pros**: Simpler  
**Cons**: Doesn't solve I/O amplification

### Alternative 2: Append-Only Segments

**Pros**: Zero merge overhead  
**Cons**: Too many segments hurt queries

---

## Implementation Guidance

**Requires Lucene core changes** (12-18 months):
- Months 1-2: Design and RFC
- Months 3-8: Block reference implementation
- Months 9-12: Merge policy integration
- Months 13-15: Testing
- Months 16-18: Elasticsearch integration

---

## Success Metrics

1. **I/O reduction**: 60-75% for time-series workloads
2. **SSD lifespan**: 2-3× longer
3. **Merge CPU**: 40-60% reduction
4. **Query performance**: No degradation

---

## References

- [Elasticsearch Blog Post 07: Storage Layer](../blog-posts/07-elasticsearch-storage-segments-translog-durability.md)
- [LSM-Tree Design](https://www.cs.umb.edu/~poneil/lsmtree.pdf)
- [Lucene Merge Policy](https://github.com/apache/lucene)

---

**Status**: Long-term, requires Lucene collaboration