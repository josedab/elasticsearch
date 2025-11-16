# RFC-0012: Learned Index Structures for Term Lookup Acceleration

**Status**: Draft  
**Priority**: P2 (Medium)  
**Category**: Performance Optimization  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Replace traditional binary search in Lucene's term dictionary with machine-learned models that predict term locations, achieving 10-100× speedup for term lookup operations in the inverted index.

## Motivation

### Current Term Lookup Performance

From [`FST`](https://lucene.apache.org/core/) (Finite State Transducer) analysis:

**Current approach**: Binary search on sorted terms
```
Term Dictionary: 1,000,000 unique terms (sorted)
Lookup "elasticsearch":
  1. FST prefix lookup "e" → offset 250,000
  2. Binary search from offset 250,000
  3. Comparisons: ~log2(100,000) ≈ 17 string comparisons
  4. Time: 50-100 microseconds
```

**For high-frequency queries** (10,000 QPS):
```
10,000 queries/sec × 3 terms/query × 17 comparisons = 510,000 comparisons/sec
CPU cycles: ~10-15% just for term lookup
```

### Opportunity: Learned Index Structures

**Research insight**: "The Case for Learned Index Structures" (Kraska et al., 2018)

**Key idea**: Machine learning model predicts term location
```
Instead of:
  Binary search: ~17 comparisons
  
Use ML model:
  model.predict("elasticsearch") → offset ~892,340
  Verify: 1-2 comparisons
```

**Potential speedup**: 10-100× for term lookup

---

## Detailed Design

### 1. Learned FST (L-FST)

```java
public class LearnedFST extends FST {
    private final RMIModel[] models;  // Recursive Model Index
    private final FST fallbackFST;    // For cold terms
    
    public long lookup(BytesRef term) {
        // Try learned model first
        long predictedOffset = models[0].predict(term);
        
        // Search small range around prediction
        long actualOffset = binarySearchRange(
            term, 
            predictedOffset - 100,  // Window size
            predictedOffset + 100
        );
        
        if (actualOffset != NOT_FOUND) {
            return actualOffset;  // Found (common case)
        }
        
        // Fall back to traditional FST (rare terms)
        return fallbackFST.lookup(term);
    }
}
```

### 2. Model Architecture

**Recursive Model Index (RMI)**:
```
Layer 0: Root model (entire term space)
  ↓ predicts which layer-1 model to use
Layer 1: 100 models (each covers 1% of term space)
  ↓ predicts offset within range
Lookup: O(1) with small constant
```

**Implementation**:
```java
public class RMIModel {
    private final double[] weights;  // Linear regression weights
    private final int inputDims;     // Term hash features
    
    public long predict(BytesRef term) {
        // Extract features from term
        double[] features = extractFeatures(term);
        
        // Linear model: offset = w0 + w1*f1 + w2*f2 + ...
        double prediction = weights[0];
        for (int i = 0; i < inputDims; i++) {
            prediction += weights[i + 1] * features[i];
        }
        
        return (long) prediction;
    }
    
    private double[] extractFeatures(BytesRef term) {
        // Features: term hash, prefix hash, length, etc.
        return new double[] {
            hashCode(term) / (double) Integer.MAX_VALUE,
            prefixHash(term, 2) / (double) Integer.MAX_VALUE,
            term.length / 100.0
        };
    }
}
```

### 3. Training

**Build-time training**:
```java
public class LearnedFSTBuilder {
    
    public LearnedFST build(List<BytesRef> sortedTerms) {
        // 1. Sample terms for training
        List<TermOffsetPair> samples = sampleTerms(sortedTerms, 10000);
        
        // 2. Train layer-0 model (root)
        RMIModel rootModel = trainModel(samples, 0, samples.size());
        
        // 3. Partition into 100 regions
        List<List<TermOffsetPair>> regions = partitionByRootPrediction(samples, rootModel, 100);
        
        // 4. Train layer-1 models (one per region)
        RMIModel[] layer1Models = new RMIModel[100];
        for (int i = 0; i < 100; i++) {
            layer1Models[i] = trainModel(regions.get(i), 0, regions.get(i).size());
        }
        
        return new LearnedFST(new RMIModel[] {rootModel}, layer1Models);
    }
}\n```\n\n---\n\n## Drawbacks\n\n1. **Build-time overhead**: Training adds 10-20% to indexing time\n2. **Model size**: 100 models × 10KB = 1MB overhead per segment\n3. **Accuracy**: Predictions may be wrong (need verification)\n4. **Lucene core changes**: Major refactoring required\n5. **Maintenance**: ML models add complexity\n\n---\n\n## Success Metrics\n\n1. **Speedup**: 10-50× term lookup acceleration\n2. **Accuracy**: >95% predictions within ±100 offset\n3. **Overhead**: <10% indexing time increase\n4. **Memory**: <5% additional segment size\n\n---\n\n## References\n\n- [Kraska et al., 2018: The Case for Learned Index Structures](https://arxiv.org/abs/1712.01208)\n- [Elasticsearch Blog Post 05: Inverted Index](../blog-posts/05-inside-elasticsearch-inverted-index.md)\n- [Lucene FST Implementation](https://github.com/apache/lucene)\n\n---\n\n**Status**: Research project, 18-24 month timeline, requires Lucene collaboration