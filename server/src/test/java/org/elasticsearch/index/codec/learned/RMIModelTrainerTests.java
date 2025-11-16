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
import org.elasticsearch.index.codec.learned.RMIModelTrainer.TermOffsetPair;
import org.elasticsearch.test.ESTestCase;

import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * Tests for {@link RMIModelTrainer}.
 */
public class RMIModelTrainerTests extends ESTestCase {

    public void testTrainSimpleModel() {
        List<TermOffsetPair> samples = new ArrayList<>();
        samples.add(new TermOffsetPair(new BytesRef("a"), 0));
        samples.add(new TermOffsetPair(new BytesRef("b"), 100));
        samples.add(new TermOffsetPair(new BytesRef("c"), 200));
        samples.add(new TermOffsetPair(new BytesRef("d"), 300));
        samples.add(new TermOffsetPair(new BytesRef("e"), 400));

        RMIModel model = RMIModelTrainer.train(samples);

        assertNotNull(model);
        assertThat(model.getMinOffset(), equalTo(0L));
        assertThat(model.getMaxOffset(), equalTo(400L));
        assertThat(model.getInputDims(), equalTo(3));
    }

    public void testTrainedModelMakesPredictions() {
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            BytesRef term = new BytesRef("term" + String.format("%03d", i));
            samples.add(new TermOffsetPair(term, i * 100));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        // Predictions should be within reasonable bounds
        for (TermOffsetPair sample : samples) {
            long prediction = model.predict(sample.term);
            assertThat(prediction, greaterThanOrEqualTo(0L));
            assertThat(prediction, lessThanOrEqualTo(5000L));
        }
    }

    public void testInvalidTrainingInputs() {
        // Null samples
        expectThrows(IllegalArgumentException.class, () -> RMIModelTrainer.train(null));

        // Empty samples
        expectThrows(IllegalArgumentException.class, () -> RMIModelTrainer.train(new ArrayList<>()));
    }

    public void testEvaluateAccuracy() {
        List<TermOffsetPair> trainingSamples = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            trainingSamples.add(new TermOffsetPair(new BytesRef("term" + i), i * 10));
        }

        RMIModel model = RMIModelTrainer.train(trainingSamples);

        // Evaluate on training data with a large window
        double accuracy = RMIModelTrainer.evaluateAccuracy(model, trainingSamples, 1000);

        // With a large window, accuracy should be high
        assertThat("Accuracy should be reasonably high", accuracy, greaterThan(50.0));
        assertThat("Accuracy should be at most 100%", accuracy, lessThanOrEqualTo(100.0));
    }

    public void testEvaluateAccuracyWithDifferentWindowSizes() {
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            samples.add(new TermOffsetPair(new BytesRef("term" + i), i * 100));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        // Larger window should give higher accuracy
        double accuracySmall = RMIModelTrainer.evaluateAccuracy(model, samples, 10);
        double accuracyMedium = RMIModelTrainer.evaluateAccuracy(model, samples, 100);
        double accuracyLarge = RMIModelTrainer.evaluateAccuracy(model, samples, 1000);

        assertThat(accuracyMedium, greaterThanOrEqualTo(accuracySmall));
        assertThat(accuracyLarge, greaterThanOrEqualTo(accuracyMedium));
    }

    public void testComputeMeanAbsoluteError() {
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            samples.add(new TermOffsetPair(new BytesRef("term" + i), i * 50));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        double mae = RMIModelTrainer.computeMeanAbsoluteError(model, samples);

        // MAE should be non-negative
        assertThat(mae, greaterThanOrEqualTo(0.0));

        // MAE should be reasonable (not wildly off)
        assertThat("MAE should be less than the range", mae, lessThan(1000.0));
    }

    public void testTrainOnSequentialData() {
        // Train on perfectly sequential data
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            BytesRef term = new BytesRef(String.format("%05d", i));
            samples.add(new TermOffsetPair(term, i));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        // Model should learn the sequential pattern reasonably well
        double mae = RMIModelTrainer.computeMeanAbsoluteError(model, samples);
        assertThat("MAE should be reasonable for sequential data", mae, lessThan(50.0));
    }

    public void testTrainOnSparseData() {
        // Train on sparse data with large gaps
        List<TermOffsetPair> samples = new ArrayList<>();
        samples.add(new TermOffsetPair(new BytesRef("a"), 0));
        samples.add(new TermOffsetPair(new BytesRef("z"), 10000));

        RMIModel model = RMIModelTrainer.train(samples);

        assertNotNull(model);
        assertThat(model.getMinOffset(), equalTo(0L));
        assertThat(model.getMaxOffset(), equalTo(10000L));
    }

    public void testTrainOnSingleSample() {
        List<TermOffsetPair> samples = new ArrayList<>();
        samples.add(new TermOffsetPair(new BytesRef("single"), 42));

        RMIModel model = RMIModelTrainer.train(samples);

        assertNotNull(model);
        long prediction = model.predict(new BytesRef("single"));

        // Should predict something reasonable
        assertThat(prediction, greaterThanOrEqualTo(0L));
    }

    public void testTrainOnIdenticalOffsets() {
        // All samples have the same offset
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            samples.add(new TermOffsetPair(new BytesRef("term" + i), 100));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        assertNotNull(model);
        assertThat(model.getMinOffset(), equalTo(100L));
        assertThat(model.getMaxOffset(), equalTo(100L));
    }

    public void testTermOffsetPairCreation() {
        BytesRef term = new BytesRef("test");
        TermOffsetPair pair = new TermOffsetPair(term, 42);

        assertNotNull(pair);
        assertNotNull(pair.term);
        assertThat(pair.offset, equalTo(42L));

        // Verify it's a deep copy
        term.bytes[0] = (byte) 'X';
        assertThat("Should be a deep copy", pair.term.bytes[0], equalTo((byte) 't'));
    }

    public void testModelPredictionConsistency() {
        List<TermOffsetPair> samples = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            samples.add(new TermOffsetPair(new BytesRef("word" + i), i * 200));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        // Same input should always give same output
        BytesRef testTerm = new BytesRef("word15");
        long pred1 = model.predict(testTerm);
        long pred2 = model.predict(testTerm);
        long pred3 = model.predict(testTerm);

        assertThat(pred1, equalTo(pred2));
        assertThat(pred2, equalTo(pred3));
    }

    public void testEvaluateAccuracyEmptySamples() {
        List<TermOffsetPair> samples = new ArrayList<>();
        samples.add(new TermOffsetPair(new BytesRef("a"), 0));

        RMIModel model = RMIModelTrainer.train(samples);

        // Evaluate on empty list
        double accuracy = RMIModelTrainer.evaluateAccuracy(model, new ArrayList<>(), 100);
        assertThat(accuracy, equalTo(0.0));
    }

    public void testComputeMeanAbsoluteErrorEmptySamples() {
        List<TermOffsetPair> trainingSamples = new ArrayList<>();
        trainingSamples.add(new TermOffsetPair(new BytesRef("a"), 0));

        RMIModel model = RMIModelTrainer.train(trainingSamples);

        // Compute MAE on empty list
        double mae = RMIModelTrainer.computeMeanAbsoluteError(model, new ArrayList<>());
        assertThat(mae, equalTo(0.0));
    }

    public void testTrainingConvergence() {
        // Create a dataset where the model should learn a clear pattern
        List<TermOffsetPair> samples = new ArrayList<>();

        // Create terms that are lexicographically sorted with corresponding sequential offsets
        String[] terms = {"apple", "banana", "cherry", "date", "elderberry",
                         "fig", "grape", "honeydew", "kiwi", "lemon"};

        for (int i = 0; i < terms.length; i++) {
            samples.add(new TermOffsetPair(new BytesRef(terms[i]), i * 1000));
        }

        RMIModel model = RMIModelTrainer.train(samples);

        // Check that predictions maintain approximate ordering
        long prevPrediction = -1;
        int correctOrder = 0;

        for (int i = 0; i < samples.size(); i++) {
            long prediction = model.predict(samples.get(i).term);
            if (prediction >= prevPrediction) {
                correctOrder++;
            }
            prevPrediction = prediction;
        }

        // Most predictions should maintain ordering
        assertThat("At least 50% of predictions should maintain order",
                   correctOrder, greaterThanOrEqualTo(samples.size() / 2));
    }
}
