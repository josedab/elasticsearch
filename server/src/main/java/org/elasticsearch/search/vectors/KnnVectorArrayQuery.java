/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.search.vectors;

import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.search.BulkScorer;
import org.apache.lucene.search.DocIdSetIterator;
import org.apache.lucene.search.Explanation;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.LeafCollector;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.QueryVisitor;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.ScoreMode;
import org.apache.lucene.search.Scorer;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.TotalHits;
import org.apache.lucene.search.Weight;
import org.apache.lucene.search.knn.KnnSearchStrategy;
import org.apache.lucene.util.Bits;
import org.elasticsearch.index.mapper.vectors.DenseVectorArrayFieldMapper;
import org.elasticsearch.search.profile.query.QueryProfiler;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * Query for searching across multiple dense vectors per document.
 * This query executes KNN searches on all vector sub-fields and aggregates
 * results by document ID according to the specified aggregation strategy.
 */
public class KnnVectorArrayQuery extends Query implements QueryProfilerProvider {
    private final String baseFieldName;
    private final float[] queryVector;
    private final int k;
    private final int numCandidates;
    private final int maxVectors;
    private final DenseVectorArrayFieldMapper.VectorAggregation aggregation;
    private final Query filter;
    private final KnnSearchStrategy strategy;
    private long vectorOpsCount;

    public KnnVectorArrayQuery(
        String baseFieldName,
        float[] queryVector,
        int k,
        int numCandidates,
        int maxVectors,
        DenseVectorArrayFieldMapper.VectorAggregation aggregation,
        Query filter,
        KnnSearchStrategy strategy
    ) {
        this.baseFieldName = Objects.requireNonNull(baseFieldName, "baseFieldName must not be null");
        this.queryVector = Objects.requireNonNull(queryVector, "queryVector must not be null");
        this.k = k;
        this.numCandidates = numCandidates;
        this.maxVectors = maxVectors;
        this.aggregation = aggregation != null ? aggregation : DenseVectorArrayFieldMapper.VectorAggregation.MAX;
        this.filter = filter;
        this.strategy = strategy != null ? strategy : new KnnSearchStrategy.Hnsw(0);
    }

    @Override
    public Weight createWeight(IndexSearcher searcher, ScoreMode scoreMode, float boost) throws IOException {
        return new VectorArrayWeight(this, searcher, boost);
    }

    @Override
    public void visit(QueryVisitor visitor) {
        visitor.visitLeaf(this);
    }

    @Override
    public String toString(String field) {
        return "KnnVectorArrayQuery(field=" + baseFieldName + ", k=" + k + ", aggregation=" + aggregation + ")";
    }

    @Override
    public boolean equals(Object obj) {
        if (sameClassAs(obj) == false) {
            return false;
        }
        KnnVectorArrayQuery other = (KnnVectorArrayQuery) obj;
        return Objects.equals(baseFieldName, other.baseFieldName)
            && Arrays.equals(queryVector, other.queryVector)
            && k == other.k
            && numCandidates == other.numCandidates
            && maxVectors == other.maxVectors
            && aggregation == other.aggregation
            && Objects.equals(filter, other.filter);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            classHash(),
            baseFieldName,
            Arrays.hashCode(queryVector),
            k,
            numCandidates,
            maxVectors,
            aggregation,
            filter
        );
    }

    @Override
    public void profile(QueryProfiler queryProfiler) {
        queryProfiler.addVectorOpsCount(vectorOpsCount);
    }

    /**
     * Weight implementation that executes multiple KNN searches and aggregates results
     */
    private class VectorArrayWeight extends Weight {
        private final IndexSearcher searcher;
        private final float boost;
        private TopDocs aggregatedResults;

        protected VectorArrayWeight(Query query, IndexSearcher searcher, float boost) throws IOException {
            super(query);
            this.searcher = searcher;
            this.boost = boost;
            this.aggregatedResults = executeAndAggregate();
        }

        private TopDocs executeAndAggregate() throws IOException {
            // Execute KNN search on each vector sub-field
            Map<Integer, List<Float>> docScores = new HashMap<>();

            int totalOps = 0;
            for (int i = 0; i < maxVectors; i++) {
                String vectorFieldName = baseFieldName + "." + i;

                // Check if this field exists in the index
                boolean fieldExists = false;
                for (LeafReaderContext ctx : searcher.getIndexReader().leaves()) {
                    if (ctx.reader().getFieldInfos().fieldInfo(vectorFieldName) != null) {
                        fieldExists = true;
                        break;
                    }
                }

                if (!fieldExists) {
                    continue;
                }

                try {
                    // Create KNN query for this vector sub-field
                    ESKnnFloatVectorQuery vectorQuery = new ESKnnFloatVectorQuery(
                        vectorFieldName,
                        queryVector,
                        numCandidates,
                        numCandidates,
                        filter,
                        strategy
                    );

                    // Execute the search
                    TopDocs results = searcher.search(vectorQuery, numCandidates);
                    totalOps += results.totalHits.value();

                    // Group results by document ID
                    for (ScoreDoc scoreDoc : results.scoreDocs) {
                        docScores.computeIfAbsent(scoreDoc.doc, d -> new ArrayList<>()).add(scoreDoc.score);
                    }
                } catch (IllegalArgumentException e) {
                    // Field might not exist in some segments, skip
                    continue;
                }
            }

            vectorOpsCount = totalOps;

            // Aggregate scores per document
            PriorityQueue<ScoreDoc> topDocs = new PriorityQueue<>(
                Comparator.comparingDouble(sd -> sd.score)
            );

            for (Map.Entry<Integer, List<Float>> entry : docScores.entrySet()) {
                float aggregatedScore = aggregateScores(entry.getValue()) * boost;
                topDocs.add(new ScoreDoc(entry.getKey(), aggregatedScore));

                // Keep only top k documents
                if (topDocs.size() > k) {
                    topDocs.poll();
                }
            }

            // Convert to array in descending score order
            ScoreDoc[] scoreDocs = new ScoreDoc[topDocs.size()];
            for (int i = topDocs.size() - 1; i >= 0; i--) {
                scoreDocs[i] = topDocs.poll();
            }

            return new TopDocs(
                new TotalHits(docScores.size(), TotalHits.Relation.EQUAL_TO),
                scoreDocs
            );
        }

        private float aggregateScores(List<Float> scores) {
            if (scores.isEmpty()) {
                return 0.0f;
            }

            return switch (aggregation) {
                case MAX -> scores.stream().max(Float::compareTo).orElse(0.0f);
                case AVG -> (float) scores.stream().mapToDouble(Float::doubleValue).average().orElse(0.0);
                case SUM -> (float) scores.stream().mapToDouble(Float::doubleValue).sum();
                case TOP_K_AVG -> {
                    // Average of top 3 scores (or fewer if less than 3 vectors)
                    int topK = Math.min(3, scores.size());
                    yield (float) scores.stream()
                        .sorted(Comparator.reverseOrder())
                        .limit(topK)
                        .mapToDouble(Float::doubleValue)
                        .average()
                        .orElse(0.0);
                }
            };
        }

        @Override
        public Explanation explain(LeafReaderContext context, int doc) throws IOException {
            // Check if this document is in our results
            for (ScoreDoc scoreDoc : aggregatedResults.scoreDocs) {
                if (scoreDoc.doc == doc + context.docBase) {
                    return Explanation.match(
                        scoreDoc.score,
                        "aggregated score from vector array (strategy=" + aggregation + ")"
                    );
                }
            }
            return Explanation.noMatch("Document not in top results");
        }

        @Override
        public Scorer scorer(LeafReaderContext context) throws IOException {
            // Filter score docs to this leaf context
            List<ScoreDoc> leafDocs = new ArrayList<>();
            int docBase = context.docBase;
            int maxDoc = docBase + context.reader().maxDoc();

            for (ScoreDoc scoreDoc : aggregatedResults.scoreDocs) {
                if (scoreDoc.doc >= docBase && scoreDoc.doc < maxDoc) {
                    // Adjust doc ID to be relative to this leaf
                    leafDocs.add(new ScoreDoc(scoreDoc.doc - docBase, scoreDoc.score));
                }
            }

            if (leafDocs.isEmpty()) {
                return null;
            }

            return new VectorArrayScorer(this, leafDocs);
        }

        @Override
        public boolean isCacheable(LeafReaderContext ctx) {
            // Vector queries are generally not cacheable
            return false;
        }

        @Override
        public BulkScorer bulkScorer(LeafReaderContext context) throws IOException {
            Scorer scorer = scorer(context);
            if (scorer == null) {
                return null;
            }
            return new Weight.DefaultBulkScorer(scorer);
        }
    }

    /**
     * Scorer that returns pre-computed scores for matched documents
     */
    private static class VectorArrayScorer extends Scorer {
        private final List<ScoreDoc> scoreDocs;
        private int currentIndex = -1;

        protected VectorArrayScorer(Weight weight, List<ScoreDoc> scoreDocs) {
            super(weight);
            this.scoreDocs = scoreDocs;
            // Sort by doc ID for iteration
            this.scoreDocs.sort(Comparator.comparingInt(sd -> sd.doc));
        }

        @Override
        public DocIdSetIterator iterator() {
            return new DocIdSetIterator() {
                @Override
                public int docID() {
                    if (currentIndex < 0 || currentIndex >= scoreDocs.size()) {
                        return currentIndex < 0 ? -1 : NO_MORE_DOCS;
                    }
                    return scoreDocs.get(currentIndex).doc;
                }

                @Override
                public int nextDoc() {
                    currentIndex++;
                    return docID();
                }

                @Override
                public int advance(int target) {
                    while (currentIndex < scoreDocs.size() && docID() < target) {
                        currentIndex++;
                    }
                    return docID();
                }

                @Override
                public long cost() {
                    return scoreDocs.size();
                }
            };
        }

        @Override
        public float score() {
            if (currentIndex < 0 || currentIndex >= scoreDocs.size()) {
                return 0.0f;
            }
            return scoreDocs.get(currentIndex).score;
        }

        @Override
        public int docID() {
            return iterator().docID();
        }
    }
}
