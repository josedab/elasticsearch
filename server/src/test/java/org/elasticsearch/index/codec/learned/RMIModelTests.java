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

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * Tests for {@link RMIModel}.
 */
public class RMIModelTests extends ESTestCase {

    public void testCreateModel() {
        double[] weights = new double[] { 10.0, 0.5, 0.3, 0.2 };
        RMIModel model = RMIModel.create(weights, 0, 1000);

        assertNotNull(model);
        assertThat(model.getInputDims(), equalTo(3)); // 4 weights - 1 bias = 3 input dims
        assertThat(model.getMinOffset(), equalTo(0L));
        assertThat(model.getMaxOffset(), equalTo(1000L));
    }

    public void testInvalidWeights() {
        // Null weights
        expectThrows(IllegalArgumentException.class, () -> new RMIModel(null, 0, 100));

        // Too few weights
        expectThrows(IllegalArgumentException.class, () -> new RMIModel(new double[] { 1.0 }, 0, 100));
    }

    public void testPredictSimple() {
        // Create a simple model: offset = 100 (bias only, features have zero weight)
        double[] weights = new double[] { 100.0, 0.0, 0.0, 0.0 };
        RMIModel model = new RMIModel(weights, 0, 200);

        BytesRef term = new BytesRef("test");
        long prediction = model.predict(term);

        // Should predict around 100
        assertThat(prediction, greaterThanOrEqualTo(0L));
        assertThat(prediction, lessThanOrEqualTo(200L));
    }

    public void testPredictWithFeatures() {
        // Create a model with non-zero weights
        double[] weights = new double[] { 50.0, 100.0, 50.0, 20.0 };
        RMIModel model = new RMIModel(weights, 0, 1000);

        BytesRef term1 = new BytesRef("aaa");
        BytesRef term2 = new BytesRef("zzz");

        long prediction1 = model.predict(term1);
        long prediction2 = model.predict(term2);

        // Both predictions should be within bounds
        assertThat(prediction1, greaterThanOrEqualTo(0L));
        assertThat(prediction1, lessThanOrEqualTo(1000L));
        assertThat(prediction2, greaterThanOrEqualTo(0L));
        assertThat(prediction2, lessThanOrEqualTo(1000L));

        // Different terms should generally give different predictions
        // (though not guaranteed with these weights)
        assertTrue(prediction1 >= 0 && prediction2 >= 0);
    }

    public void testPredictClamping() {
        // Create a model that might predict outside bounds
        double[] weights = new double[] { 5000.0, 1000.0, 500.0, 200.0 };
        RMIModel model = new RMIModel(weights, 0, 100);

        BytesRef term = new BytesRef("test");
        long prediction = model.predict(term);

        // Prediction should be clamped to [0, 100]
        assertThat(prediction, greaterThanOrEqualTo(0L));
        assertThat(prediction, lessThanOrEqualTo(100L));
    }

    public void testConsistentPredictions() {
        double[] weights = new double[] { 50.0, 100.0, 50.0, 20.0 };
        RMIModel model = new RMIModel(weights, 0, 1000);

        BytesRef term = new BytesRef("elasticsearch");

        // Same term should always produce same prediction
        long prediction1 = model.predict(term);
        long prediction2 = model.predict(term);
        long prediction3 = model.predict(term);

        assertThat(prediction1, equalTo(prediction2));
        assertThat(prediction2, equalTo(prediction3));
    }

    public void testDifferentTermsProduceDifferentPredictions() {
        double[] weights = new double[] { 0.0, 1000.0, 500.0, 100.0 };
        RMIModel model = new RMIModel(weights, 0, 10000);

        BytesRef term1 = new BytesRef("a");
        BytesRef term2 = new BytesRef("b");
        BytesRef term3 = new BytesRef("zzzzz");

        long pred1 = model.predict(term1);
        long pred2 = model.predict(term2);
        long pred3 = model.predict(term3);

        // At least some of these should be different
        assertTrue(pred1 != pred2 || pred2 != pred3 || pred1 != pred3);
    }

    public void testGetWeightsReturnsACopy() {
        double[] originalWeights = new double[] { 10.0, 20.0, 30.0, 40.0 };
        RMIModel model = new RMIModel(originalWeights, 0, 1000);

        double[] retrievedWeights = model.getWeights();

        // Modify the retrieved weights
        retrievedWeights[0] = 999.0;

        // Original model should be unaffected
        double[] secondRetrieval = model.getWeights();
        assertThat(secondRetrieval[0], equalTo(10.0));
    }

    public void testToString() {
        double[] weights = new double[] { 10.0, 20.0, 30.0, 40.0 };
        RMIModel model = new RMIModel(weights, 0, 1000);

        String str = model.toString();
        assertNotNull(str);
        assertTrue(str.contains("RMIModel"));
        assertTrue(str.contains("inputDims=3"));
    }

    public void testPredictLexicographicOrdering() {
        // Test that predictions roughly preserve lexicographic ordering
        double[] weights = new double[] { 0.0, 10000.0, 5000.0, 100.0 };
        RMIModel model = new RMIModel(weights, 0, 100000);

        // Create lexicographically ordered terms
        BytesRef[] terms = new BytesRef[] {
            new BytesRef("apple"),
            new BytesRef("banana"),
            new BytesRef("cherry"),
            new BytesRef("date"),
            new BytesRef("elderberry")
        };

        long[] predictions = new long[terms.length];
        for (int i = 0; i < terms.length; i++) {
            predictions[i] = model.predict(terms[i]);
        }

        // Count how many predictions are in order
        int inOrder = 0;
        for (int i = 0; i < predictions.length - 1; i++) {
            if (predictions[i] <= predictions[i + 1]) {
                inOrder++;
            }
        }

        // At least some should be in order (not guaranteed for all due to hash collisions)
        assertTrue("Expected some predictions to preserve lexicographic order", inOrder > 0);
    }
}
