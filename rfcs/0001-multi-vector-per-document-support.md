# RFC-0001: Multi-Vector Per Document Support

**Status**: Draft  
**Priority**: P0 (Critical)  
**Category**: Vector Search Enhancement  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Add native support for multiple dense vectors per document in Elasticsearch, enabling efficient semantic search across document chunks, multi-modal embeddings, and hierarchical representations without the overhead and complexity of nested documents.

## Motivation

### Current Limitations

Elasticsearch currently supports only **one vector per field per document**. This is a significant limitation compared to specialized vector databases (Pinecone, Weaviate, Qdrant) which natively support multiple vectors per document.

**Current workaround** (nested documents):
```json
{
  "title": "Long Article",
  "paragraphs": [
    {"text": "First paragraph...", "embedding": [0.1, 0.2, ...]},
    {"text": "Second paragraph...", "embedding": [0.3, 0.4, ...]},
    {"text": "Third paragraph...", "embedding": [0.5, 0.6, ...]}
  ]
}
```

**Problems with current approach**:
1. **Complex queries**: Requires nested queries which are verbose and error-prone
2. **Score aggregation**: Difficult to combine scores from multiple vectors
3. **Performance overhead**: Nested documents increase indexing and query overhead
4. **Storage inefficiency**: Document metadata duplicated across nested docs
5. **Feature gaps**: Many vector search features don't work well with nested docs

### Use Cases

1. **Document chunking**: Large documents split into paragraphs/sections
   - Legal documents, research papers, technical documentation
   - Each chunk has its own embedding
   - Find most relevant chunk, return parent document

2. **Multi-modal search**: Different representations of same content
   - Text + image embeddings for products
   - Title + abstract + full-text embeddings for articles
   - Multiple language embeddings for i18n content

3. **Hierarchical representations**: Coarse-to-fine embeddings
   - Document-level summary embedding (768-dim)
   - Section embeddings (512-dim)
   - Sentence embeddings (384-dim)

4. **Late interaction models**: ColBERT-style architectures
   - One embedding per token (up to 512 vectors)
   - MaxSim aggregation across all vectors

### Competitive Landscape

**Pinecone**:
```python
index.upsert([
    ("doc1", [
        [0.1, 0.2, ...],  # chunk 1
        [0.3, 0.4, ...],  # chunk 2
        [0.5, 0.6, ...]   # chunk 3
    ])
])
```

**Weaviate**:
```graphql
{
  Get {
    Article(nearVector: {vector: [0.1, 0.2, ...], targetVectors: ["all"]}) {
      title
      _additional {
        distance
      }
    }
  }
}
```

**Qdrant**:
```python
client.upsert(
    collection_name="articles",
    points=[
        PointStruct(
            id=1,
            vector={
                "text": [0.1, 0.2, ...],
                "image": [0.3, 0.4, ...],
            }
        )
    ]
)
```

Elasticsearch needs to match this capability to remain competitive.

---

## Detailed Design

### 1. New Field Type: `dense_vector_array`

```json
{
  "mappings": {
    "properties": {
      "title": {"type": "text"},
      "chunks": {
        "type": "dense_vector_array",
        "element_type": "float",
        "dims": 768,
        "max_vectors": 100,
        "index": true,
        "similarity": "cosine",
        "index_options": {
          "type": "int8_hnsw",
          "m": 16,
          "ef_construction": 100
        },
        "aggregation": "max"
      }
    }
  }
}
```

**Parameters**:
- `element_type`: BYTE, FLOAT, BFLOAT16, BIT (same as dense_vector)
- `dims`: Dimensionality of each vector
- `max_vectors`: Maximum vectors per document (required)
- `aggregation`: Score aggregation strategy (max, avg, sum, top_k_avg)
- Other params: Same as `dense_vector` (similarity, index_options, etc.)

### 2. Indexing API

**Simple case** (auto-generate chunk IDs):
```json
PUT /articles/_doc/1
{
  "title": "Elasticsearch Deep Dive",
  "chunks": [
    [0.1, 0.2, 0.3, ...],  // chunk 0
    [0.4, 0.5, 0.6, ...],  // chunk 1
    [0.7, 0.8, 0.9, ...]   // chunk 2
  ]
}
```

**With metadata** (chunk-level metadata):
```json
PUT /articles/_doc/1
{
  "title": "Elasticsearch Deep Dive",
  "chunks": [
    {
      "vector": [0.1, 0.2, 0.3, ...],
      "metadata": {
        "page": 1,
        "start_offset": 0,
        "end_offset": 512
      }
    },
    {
      "vector": [0.4, 0.5, 0.6, ...],
      "metadata": {
        "page": 2,
        "start_offset": 512,
        "end_offset": 1024
      }
    }
  ]
}
```

### 3. Query API

**Basic query** (use configured aggregation):
```json
{
  "knn": {
    "field": "chunks",
    "k": 10,
    "num_candidates": 100,
    "query_vector": [0.5, 0.6, 0.7, ...]
  }
}
```

**Custom aggregation**:
```json
{
  "knn": {
    "field": "chunks",
    "k": 10,
    "num_candidates": 100,
    "query_vector": [0.5, 0.6, 0.7, ...],
    "vector_aggregation": {
      "type": "top_k_avg",
      "k": 3
    }
  }
}
```

**Return chunk details**:
```json
{
  "knn": {
    "field": "chunks",
    "k": 10,
    "query_vector": [0.5, 0.6, 0.7, ...],
    "inner_hits": {
      "size": 3,
      "name": "matched_chunks",
      "_source": ["chunks.metadata"]
    }
  }
}
```

### 4. Score Aggregation Strategies

#### MAX (default)
```
score = max(similarity(query, chunk_i) for all chunks)
```
**Use case**: Find document with best matching chunk

#### AVG
```
score = avg(similarity(query, chunk_i) for all chunks)
```
**Use case**: Overall document relevance

#### TOP_K_AVG
```
score = avg(top_k(similarity(query, chunk_i) for all chunks))
```
**Use case**: Balance between MAX and AVG

#### SUM
```
score = sum(similarity(query, chunk_i) for all chunks)
```
**Use case**: Longer documents get higher scores (intentional)

#### MAXSIM (ColBERT-style)
```
score = sum(max(similarity(query_token_i, doc_chunk_j) for all doc_chunks) for all query_tokens)
```
**Use case**: Late interaction models

### 5. Storage Format

**Option A: Separate sub-documents (like nested)**
- Store each vector as separate Lucene document
- Parent-child relationship via `ParentFieldMapper`
- Reuse existing nested infrastructure

**Pros**: Minimal code changes  
**Cons**: Storage overhead, complex deletion

**Option B: Array within document**
- Store vectors as repeated field in single document
- Build multiple HNSW graph entries pointing to same doc ID
- Custom vector iterator for multi-vector docs

**Pros**: Better storage efficiency  
**Cons**: Requires HNSW modifications

**Recommended**: **Option B** for better performance and storage efficiency

### 6. HNSW Graph Integration

**Challenge**: HNSW expects one vector per document.

**Solution**: Virtual document IDs
```
Document ID: 42
Vectors: [v1, v2, v3]

HNSW graph:
  Node 42.0 → v1
  Node 42.1 → v2
  Node 42.2 → v3
```

**Search algorithm**:
1. Search HNSW graph for top `k × max_vectors` candidates
2. Group by document ID (extract from virtual ID)
3. Apply aggregation strategy per document
4. Return top `k` documents

**Complexity**: 
- Search: O(log N + ef × M × d) (same as single-vector)
- Aggregation: O(k × max_vectors × similarity_cost)

### 7. Implementation in `DenseVectorFieldMapper`

```java
public class DenseVectorArrayFieldMapper extends FieldMapper {
    public static final String CONTENT_TYPE = "dense_vector_array";
    
    private final int dims;
    private final int maxVectors;
    private final ElementType elementType;
    private final VectorAggregation aggregation;
    private final DenseVectorIndexOptions indexOptions;
    
    public enum VectorAggregation {
        MAX,
        AVG,
        SUM,
        TOP_K_AVG,
        MAXSIM;
    }
    
    @Override
    protected void parseCreateField(DocumentParserContext context) {
        // Parse array of vectors
        List<float[]> vectors = parseVectorArray(context);
        
        if (vectors.size() > maxVectors) {
            throw new IllegalArgumentException(
                "Document has " + vectors.size() + " vectors, max allowed: " + maxVectors
            );
        }
        
        // Create virtual document entries for HNSW
        for (int i = 0; i < vectors.size(); i++) {
            VirtualDocId virtualId = new VirtualDocId(context.doc().getId(), i);
            addVectorField(context, virtualId, vectors.get(i));
        }
    }
}
```

### 8. Query Execution

```java
public class ESKnnFloatVectorArrayQuery extends AbstractKnnVectorQuery {
    private final VectorAggregation aggregation;
    private final int maxVectors;
    
    @Override
    protected TopDocs exactSearch(LeafReaderContext context, Bits acceptDocs) {
        // Search for k × maxVectors candidates
        TopDocs results = super.exactSearch(context, acceptDocs, k * maxVectors);
        
        // Group by document ID and aggregate
        Map<Integer, List<ScoreDoc>> perDocResults = groupByDocument(results);
        
        PriorityQueue<ScoreDoc> aggregated = new PriorityQueue<>();
        for (Map.Entry<Integer, List<ScoreDoc>> entry : perDocResults.entrySet()) {
            float aggregatedScore = aggregation.compute(entry.getValue());
            aggregated.add(new ScoreDoc(entry.getKey(), aggregatedScore));
        }
        
        // Return top k documents
        return new TopDocs(new TotalHits(aggregated.size(), TotalHits.Relation.EQUAL_TO), 
                           topK(aggregated, k));
    }
}
```

---

## Drawbacks

1. **Increased complexity**: More complex than single-vector implementation
2. **Memory overhead**: Storing max_vectors × dims per document
3. **Query latency**: Aggregation adds overhead (mitigated by efficient grouping)
4. **HNSW graph size**: Grows by factor of avg_vectors_per_doc
5. **Backward compatibility**: New field type requires reindexing

---

## Alternatives

### Alternative 1: Keep nested documents

**Pros**: No core changes needed  
**Cons**: All current limitations remain

**Verdict**: Not acceptable for competitive parity

### Alternative 2: Client-side aggregation

Users fetch all chunks separately and aggregate in application.

**Pros**: Zero changes to Elasticsearch  
**Cons**: 
- Network overhead (fetch all chunks)
- Accuracy issues (can't do global k-NN across chunks)
- Poor user experience

**Verdict**: Not a real solution

### Alternative 3: Separate index per chunk

Create one document per chunk with parent_id field.

**Pros**: Works with current architecture  
**Cons**:
- Document explosion (10× more docs for 10 chunks/doc)
- Join queries required (slow)
- Index management complexity

**Verdict**: Worse than nested documents

---

## Unresolved Questions

1. **Chunk metadata**: How to store/retrieve chunk-level metadata efficiently?
   - Proposed: Optional metadata array alongside vectors
   
2. **Filtering**: How to filter by chunk-level criteria?
   - Proposed: Support chunk-level filters in query DSL
   
3. **Updates**: How to update specific vectors in array?
   - Proposed: Full replacement initially, partial update in future

4. **Quantization**: Apply to all vectors or per-vector?
   - Proposed: Same quantization for all vectors in array

5. **Cross-shard aggregation**: Does aggregation happen before or after shard merge?
   - Proposed: Aggregate per-shard, then merge (same as current)

---

## Implementation Guidance

### Phase 1: Minimal Viable Product (8 weeks)

1. **Week 1-2**: `DenseVectorArrayFieldMapper` implementation
   - Parse vector arrays
   - Basic validation (max_vectors)
   - Storage format

2. **Week 3-4**: HNSW integration
   - Virtual document IDs
   - Multiple graph entries per doc
   - Grouping logic

3. **Week 5-6**: Query support
   - `ESKnnFloatVectorArrayQuery`
   - MAX aggregation (simplest)
   - Basic tests

4. **Week 7-8**: Documentation and testing
   - API docs
   - Performance benchmarks
   - Integration tests

### Phase 2: Advanced Features (4 weeks)

1. **Week 9-10**: Additional aggregation strategies
   - AVG, TOP_K_AVG, SUM
   - Configurable per-query
   
2. **Week 11-12**: Inner hits support
   - Return matched chunks
   - Chunk metadata retrieval

### Phase 3: Optimization (4 weeks)

1. **Week 13-14**: Performance tuning
   - Efficient grouping algorithms
   - Memory optimizations
   
2. **Week 15-16**: Advanced features
   - MAXSIM for ColBERT
   - Chunk-level filtering

---

## Success Metrics

1. **Functionality**: Support 100 vectors per document at 768 dims
2. **Performance**: <2× latency vs single-vector search
3. **Memory**: <10% overhead vs storing as separate documents
4. **Accuracy**: >95% recall with MAX aggregation
5. **Adoption**: Used in 20%+ of new vector search deployments within 6 months

---

## References

- [Pinecone Multi-Vector Documentation](https://docs.pinecone.io/)
- [Weaviate Multi-Vector Support](https://weaviate.io/developers/weaviate/config-refs/schema#multi-vector)
- [Qdrant Named Vectors](https://qdrant.tech/documentation/concepts/vectors/#named-vectors)
- [ColBERT Paper](https://arxiv.org/abs/2004.12832)
- Elasticsearch Blog Post 03: Vector Search Limitations

---

**Status**: Ready for community feedback and implementation planning