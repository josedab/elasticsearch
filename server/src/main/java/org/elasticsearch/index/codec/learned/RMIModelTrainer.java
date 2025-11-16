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

import java.util.ArrayList;
import java.util.List;

/**
 * Trainer for RMI (Recursive Model Index) models.
 *
 * This class implements simple linear regression training for predicting
 * term offsets based on term features.
 *
 * The training uses ordinary least squares (OLS) regression to find
 * the optimal weights that minimize prediction error.
 */
public class RMIModelTrainer {

    private static final int DEFAULT_INPUT_DIMS = 3;
    private static final int PREFIX_HASH_LENGTH = 2;
    private static final double MAX_TERM_LENGTH_NORMALIZATION = 100.0;

    /**
     * Represents a training sample: a term and its corresponding offset.
     */
    public static class TermOffsetPair {
        public final BytesRef term;
        public final long offset;

        public TermOffsetPair(BytesRef term, long offset) {
            this.term = BytesRef.deepCopyOf(term);
            this.offset = offset;
        }
    }

    /**
     * Trains an RMI model on the given training samples.
     *
     * Uses ordinary least squares (OLS) linear regression to find optimal weights.
     *
     * @param samples the training data (term-offset pairs)
     * @return a trained RMIModel
     */
    public static RMIModel train(List<TermOffsetPair> samples) {
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("Training samples cannot be null or empty");
        }

        // Find min and max offsets
        long minOffset = Long.MAX_VALUE;
        long maxOffset = Long.MIN_VALUE;
        for (TermOffsetPair sample : samples) {
            minOffset = Math.min(minOffset, sample.offset);
            maxOffset = Math.max(maxOffset, sample.offset);
        }

        // Extract features and targets
        int n = samples.size();
        double[][] X = new double[n][DEFAULT_INPUT_DIMS + 1]; // +1 for bias term
        double[] y = new double[n];

        for (int i = 0; i < n; i++) {
            TermOffsetPair sample = samples.get(i);
            double[] features = extractFeatures(sample.term);

            X[i][0] = 1.0; // Bias term
            System.arraycopy(features, 0, X[i], 1, features.length);
            y[i] = sample.offset;
        }

        // Perform linear regression: weights = (X^T X)^-1 X^T y
        double[] weights = computeWeightsOLS(X, y);

        return new RMIModel(weights, minOffset, maxOffset);
    }

    /**
     * Computes the optimal weights using Ordinary Least Squares.
     *
     * Solves: weights = (X^T X)^-1 X^T y
     *
     * This is a simplified implementation. For production use, consider
     * using a more robust numerical library.
     *
     * @param X the feature matrix (n x d)
     * @param y the target vector (n x 1)
     * @return the optimal weight vector (d x 1)
     */
    private static double[] computeWeightsOLS(double[][] X, double[] y) {
        int n = X.length; // Number of samples
        int d = X[0].length; // Number of features (including bias)

        // Compute X^T X
        double[][] XTX = new double[d][d];
        for (int i = 0; i < d; i++) {
            for (int j = 0; j < d; j++) {
                double sum = 0.0;
                for (int k = 0; k < n; k++) {
                    sum += X[k][i] * X[k][j];
                }
                XTX[i][j] = sum;
            }
        }

        // Compute X^T y
        double[] XTy = new double[d];
        for (int i = 0; i < d; i++) {
            double sum = 0.0;
            for (int k = 0; k < n; k++) {
                sum += X[k][i] * y[k];
            }
            XTy[i] = sum;
        }

        // Solve XTX * weights = XTy using Gaussian elimination
        return solveLinearSystem(XTX, XTy);
    }

    /**
     * Solves a linear system Ax = b using Gaussian elimination with partial pivoting.
     *
     * @param A the coefficient matrix (d x d)
     * @param b the right-hand side vector (d x 1)
     * @return the solution vector x (d x 1)
     */
    private static double[] solveLinearSystem(double[][] A, double[] b) {
        int n = A.length;

        // Create augmented matrix [A|b]
        double[][] augmented = new double[n][n + 1];
        for (int i = 0; i < n; i++) {
            System.arraycopy(A[i], 0, augmented[i], 0, n);
            augmented[i][n] = b[i];
        }

        // Forward elimination with partial pivoting
        for (int col = 0; col < n; col++) {
            // Find pivot
            int pivotRow = col;
            double maxPivot = Math.abs(augmented[col][col]);
            for (int row = col + 1; row < n; row++) {
                double absVal = Math.abs(augmented[row][col]);
                if (absVal > maxPivot) {
                    maxPivot = absVal;
                    pivotRow = row;
                }
            }

            // Swap rows
            if (pivotRow != col) {
                double[] temp = augmented[col];
                augmented[col] = augmented[pivotRow];
                augmented[pivotRow] = temp;
            }

            // Eliminate column
            for (int row = col + 1; row < n; row++) {
                double factor = augmented[row][col] / augmented[col][col];
                for (int j = col; j <= n; j++) {
                    augmented[row][j] -= factor * augmented[col][j];
                }
            }
        }

        // Back substitution
        double[] solution = new double[n];
        for (int i = n - 1; i >= 0; i--) {
            double sum = augmented[i][n];
            for (int j = i + 1; j < n; j++) {
                sum -= augmented[i][j] * solution[j];
            }
            solution[i] = sum / augmented[i][i];
        }

        return solution;
    }

    /**
     * Extracts features from a term (same as RMIModel.extractFeatures).
     *
     * Features extracted:
     * 1. Normalized hash code of the entire term
     * 2. Normalized hash code of the term prefix (first 2 bytes)
     * 3. Normalized term length
     */
    private static double[] extractFeatures(BytesRef term) {
        double[] features = new double[DEFAULT_INPUT_DIMS];

        // Feature 1: Full term hash (normalized to [0, 1])
        features[0] = normalizeHash(hashCode(term));

        // Feature 2: Prefix hash (first 2 bytes, normalized to [0, 1])
        features[1] = normalizeHash(prefixHash(term, PREFIX_HASH_LENGTH));

        // Feature 3: Term length (normalized)
        features[2] = term.length / MAX_TERM_LENGTH_NORMALIZATION;

        return features;
    }

    /**
     * Computes a hash code for the given BytesRef.
     */
    private static int hashCode(BytesRef term) {
        int hash = 0;
        final int end = term.offset + term.length;
        for (int i = term.offset; i < end; i++) {
            hash = 31 * hash + (term.bytes[i] & 0xFF);
        }
        return hash;
    }

    /**
     * Computes a hash code for the prefix of the given BytesRef.
     */
    private static int prefixHash(BytesRef term, int prefixLength) {
        int hash = 0;
        final int end = Math.min(term.offset + prefixLength, term.offset + term.length);
        for (int i = term.offset; i < end; i++) {
            hash = 31 * hash + (term.bytes[i] & 0xFF);
        }
        return hash;
    }

    /**
     * Normalizes a hash code to the range [0, 1].
     */
    private static double normalizeHash(int hash) {
        return (hash & 0xFFFFFFFFL) / (double) 0x100000000L;
    }

    /**
     * Evaluates model accuracy on test samples.
     *
     * @param model the model to evaluate
     * @param samples the test samples
     * @param windowSize the acceptable error window (e.g., ±100)
     * @return the percentage of predictions within the window
     */
    public static double evaluateAccuracy(RMIModel model, List<TermOffsetPair> samples, long windowSize) {
        if (samples.isEmpty()) {
            return 0.0;
        }

        int correctPredictions = 0;
        for (TermOffsetPair sample : samples) {
            long prediction = model.predict(sample.term);
            long error = Math.abs(prediction - sample.offset);
            if (error <= windowSize) {
                correctPredictions++;
            }
        }

        return (100.0 * correctPredictions) / samples.size();
    }

    /**
     * Computes the mean absolute error of predictions.
     *
     * @param model the model to evaluate
     * @param samples the test samples
     * @return the mean absolute error
     */
    public static double computeMeanAbsoluteError(RMIModel model, List<TermOffsetPair> samples) {
        if (samples.isEmpty()) {
            return 0.0;
        }

        double totalError = 0.0;
        for (TermOffsetPair sample : samples) {
            long prediction = model.predict(sample.term);
            totalError += Math.abs(prediction - sample.offset);
        }

        return totalError / samples.size();
    }
}
