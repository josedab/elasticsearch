/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.codec.learned;

import org.apache.lucene.util.BytesRef;
import org.elasticsearch.test.ESTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Integration tests for {@link LearnedFSTBuilder}.
 */
public class LearnedFSTBuilderTests extends ESTestCase {

    /**
     * Creates a list of sorted terms for testing.
     */
    private List<BytesRef> createSortedTerms(int count) {
        List<BytesRef> terms = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            terms.add(new BytesRef("term" + String.format("%05d", i)));
        }
        return terms;
    }

    /**
     * Creates offsets for terms (sequential).
     */
    private long[] createOffsets(int count) {
        long[] offsets = new long[count];
        for (int i = 0; i < count; i++) {
            offsets[i] = i * 100L;
        }
        return offsets;
    }

    public void testBuildSimpleLearnedFST() {
        List<BytesRef> terms = createSortedTerms(100);
        long[] offsets = createOffsets(100);

        LearnedFSTBuilder builder = new LearnedFSTBuilder();
        LearnedFST fst = builder.build(terms, offsets);

        assertNotNull(fst);
        assertThat(fst.size(), equalTo(100));
        assertThat(fst.getLayer1Models().length, equalTo(LearnedFSTBuilder.DEFAULT_NUM_LAYER1_MODELS));
    }

    public void testBuildAndLookup() {
        List<BytesRef> terms = createSortedTerms(100);
        long[] offsets = createOffsets(100);

        LearnedFSTBuilder builder = new LearnedFSTBuilder();
        LearnedFST fst = builder.build(terms, offsets);

        // All terms should be findable
        for (int i = 0; i < terms.size(); i++) {
            long offset = fst.lookup(terms.get(i));
            assertThat("Term at index " + i + " should be found", offset, equalTo(i * 100L));
        }
    }

    public void testBuildWithCustomParameters() {
        List<BytesRef> terms = createSortedTerms(50);
        long[] offsets = createOffsets(50);

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumTrainingSamples(25)
            .setNumLayer1Models(10)
            .setWindowSize(50);

        LearnedFST fst = builder.build(terms, offsets);

        assertNotNull(fst);
        assertThat(fst.getWindowSize(), equalTo(50));
        assertThat(fst.getLayer1Models().length, equalTo(10));
    }

    public void testBuildWithLargeDataset() {
        // Test with 1000 terms
        List<BytesRef> terms = createSortedTerms(1000);
        long[] offsets = createOffsets(1000);

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumTrainingSamples(500)
            .setNumLayer1Models(50);

        LearnedFST fst = builder.build(terms, offsets);

        assertNotNull(fst);

        // Verify we can lookup all terms
        int foundCount = 0;
        for (int i = 0; i < terms.size(); i++) {
            long offset = fst.lookup(terms.get(i));
            if (offset == i * 100L) {
                foundCount++;
            }
        }

        // Should find all terms
        assertThat("Should find all terms", foundCount, equalTo(1000));
    }

    public void testBuildWithAlphabeticalTerms() {
        // Test with actual dictionary words
        List<BytesRef> terms = new ArrayList<>();
        terms.add(new BytesRef("apple"));
        terms.add(new BytesRef("banana"));
        terms.add(new BytesRef("cherry"));
        terms.add(new BytesRef("date"));
        terms.add(new BytesRef("elderberry"));
        terms.add(new BytesRef("fig"));
        terms.add(new BytesRef("grape"));
        terms.add(new BytesRef("honeydew"));

        long[] offsets = createOffsets(terms.size());

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumLayer1Models(4)
            .setWindowSize(100);

        LearnedFST fst = builder.build(terms, offsets);

        // Verify all terms are findable
        for (int i = 0; i < terms.size(); i++) {
            long offset = fst.lookup(terms.get(i));
            assertThat("Should find " + terms.get(i).utf8ToString(), offset, equalTo(i * 100L));
        }
    }

    public void testBuildWithMinimalTerms() {
        // Test with just 1 term
        List<BytesRef> terms = new ArrayList<>();
        terms.add(new BytesRef("single"));
        long[] offsets = new long[] { 0 };

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumLayer1Models(1);

        LearnedFST fst = builder.build(terms, offsets);

        assertNotNull(fst);
        assertThat(fst.lookup(new BytesRef("single")), equalTo(0L));
    }

    public void testInvalidBuilderParameters() {
        LearnedFSTBuilder builder = new LearnedFSTBuilder();

        // Invalid number of training samples
        expectThrows(IllegalArgumentException.class, () -> builder.setNumTrainingSamples(0));
        expectThrows(IllegalArgumentException.class, () -> builder.setNumTrainingSamples(-1));

        // Invalid number of layer-1 models
        expectThrows(IllegalArgumentException.class, () -> builder.setNumLayer1Models(0));
        expectThrows(IllegalArgumentException.class, () -> builder.setNumLayer1Models(-1));

        // Invalid window size
        expectThrows(IllegalArgumentException.class, () -> builder.setWindowSize(0));
        expectThrows(IllegalArgumentException.class, () -> builder.setWindowSize(-1));
    }

    public void testBuildWithNullInputs() {
        LearnedFSTBuilder builder = new LearnedFSTBuilder();

        List<BytesRef> terms = createSortedTerms(10);
        long[] offsets = createOffsets(10);

        // Null terms
        expectThrows(IllegalArgumentException.class, () -> builder.build(null, offsets));

        // Null offsets
        expectThrows(IllegalArgumentException.class, () -> builder.build(terms, null));

        // Mismatched sizes
        expectThrows(IllegalArgumentException.class, () -> builder.build(terms, new long[5]));

        // Empty list
        expectThrows(IllegalArgumentException.class, () -> builder.build(new ArrayList<>(), new long[0]));
    }

    public void testPredictionAccuracy() {
        // Build a LearnedFST and measure prediction accuracy
        List<BytesRef> terms = createSortedTerms(500);
        long[] offsets = createOffsets(500);

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumTrainingSamples(250)
            .setNumLayer1Models(50)
            .setWindowSize(200);

        LearnedFST fst = builder.build(terms, offsets);

        // Count how many terms are found
        int found = 0;
        for (int i = 0; i < terms.size(); i++) {
            long offset = fst.lookup(terms.get(i));
            if (offset == offsets[i]) {
                found++;
            }
        }

        double accuracy = (100.0 * found) / terms.size();
        // Should find all terms with a reasonable window size
        assertThat("Accuracy should be 100%", accuracy, equalTo(100.0));
    }

    public void testDeterministicBuilds() {
        // Same inputs and same random seed should produce same results
        List<BytesRef> terms = createSortedTerms(100);
        long[] offsets = createOffsets(100);

        Random random1 = new Random(42);
        Random random2 = new Random(42);

        LearnedFSTBuilder builder1 = new LearnedFSTBuilder().setRandom(random1);
        LearnedFSTBuilder builder2 = new LearnedFSTBuilder().setRandom(random2);

        LearnedFST fst1 = builder1.build(terms, offsets);
        LearnedFST fst2 = builder2.build(terms, offsets);

        // Both should find the same terms
        for (BytesRef term : terms) {
            long offset1 = fst1.lookup(term);
            long offset2 = fst2.lookup(term);
            assertThat("Both FSTs should find the same offset for " + term.utf8ToString(), offset1, equalTo(offset2));
        }
    }

    public void testModelTraining() {
        // Verify that the trained models actually improve over random guessing
        List<BytesRef> terms = createSortedTerms(200);
        long[] offsets = createOffsets(200);

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumTrainingSamples(100)
            .setNumLayer1Models(20);

        LearnedFST fst = builder.build(terms, offsets);

        // Verify models are trained
        assertThat(fst.getRootModel(), notNullValue());
        assertThat(fst.getLayer1Models().length, greaterThan(0));

        // All models should have valid bounds
        for (RMIModel model : fst.getLayer1Models()) {
            assertThat(model.getMinOffset(), greaterThanOrEqualTo(0L));
            assertThat(model.getMaxOffset(), lessThanOrEqualTo((long) terms.size() * 100));
        }
    }

    public void testSamplingBehavior() {
        // Test that sampling works correctly when we have more terms than training samples
        List<BytesRef> terms = createSortedTerms(1000);
        long[] offsets = createOffsets(1000);

        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumTrainingSamples(100); // Much less than term count

        LearnedFST fst = builder.build(terms, offsets);

        // Even with sampling, should still find all terms (with appropriate window size)
        int found = 0;
        for (int i = 0; i < terms.size(); i++) {
            if (fst.lookup(terms.get(i)) == offsets[i]) {
                found++;
            }
        }

        // Should find most or all terms
        double foundRate = (100.0 * found) / terms.size();
        assertThat("Should find at least 95% of terms", foundRate, greaterThanOrEqualTo(95.0));
    }

    public void testEdgeCaseVeryFewModels() {
        List<BytesRef> terms = createSortedTerms(100);
        long[] offsets = createOffsets(100);

        // Build with just 1 layer-1 model
        LearnedFSTBuilder builder = new LearnedFSTBuilder()
            .setNumLayer1Models(1);

        LearnedFST fst = builder.build(terms, offsets);

        assertNotNull(fst);
        assertThat(fst.getLayer1Models().length, equalTo(1));

        // Should still find all terms
        for (int i = 0; i < terms.size(); i++) {
            long offset = fst.lookup(terms.get(i));
            assertThat(offset, equalTo(i * 100L));
        }
    }
}
