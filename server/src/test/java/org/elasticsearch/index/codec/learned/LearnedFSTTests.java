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

/**
 * Tests for {@link LearnedFST}.
 */
public class LearnedFSTTests extends ESTestCase {

    /**
     * Creates a simple LearnedFST for testing.
     */
    private LearnedFST createSimpleLearnedFST() {
        // Create sorted terms
        BytesRef[] terms = new BytesRef[] {
            new BytesRef("apple"),
            new BytesRef("banana"),
            new BytesRef("cherry"),
            new BytesRef("date"),
            new BytesRef("elderberry"),
            new BytesRef("fig"),
            new BytesRef("grape"),
            new BytesRef("honeydew"),
            new BytesRef("kiwi"),
            new BytesRef("lemon")
        };

        // Create corresponding offsets
        long[] offsets = new long[terms.length];
        for (int i = 0; i < terms.length; i++) {
            offsets[i] = i * 100; // 0, 100, 200, ..., 900
        }

        // Create simple models
        RMIModel rootModel = new RMIModel(new double[] { 0.0, 500.0, 0.0, 0.0 }, 0, 1);
        RMIModel[] layer1Models = new RMIModel[2];
        layer1Models[0] = new RMIModel(new double[] { 0.0, 500.0, 0.0, 0.0 }, 0, 500);
        layer1Models[1] = new RMIModel(new double[] { 500.0, 500.0, 0.0, 0.0 }, 500, 1000);

        return new LearnedFST(rootModel, layer1Models, terms, offsets, 100);
    }

    public void testCreateLearnedFST() {
        LearnedFST fst = createSimpleLearnedFST();

        assertNotNull(fst);
        assertThat(fst.size(), equalTo(10));
        assertThat(fst.getWindowSize(), equalTo(100));
        assertFalse(fst.hasFallback());
    }

    public void testLookupExactMatch() {
        LearnedFST fst = createSimpleLearnedFST();

        // Look up a term that exists
        long offset = fst.lookup(new BytesRef("apple"));
        assertThat(offset, equalTo(0L));

        offset = fst.lookup(new BytesRef("banana"));
        assertThat(offset, equalTo(100L));

        offset = fst.lookup(new BytesRef("lemon"));
        assertThat(offset, equalTo(900L));
    }

    public void testLookupNotFound() {
        LearnedFST fst = createSimpleLearnedFST();

        // Look up a term that doesn't exist
        long offset = fst.lookup(new BytesRef("orange"));
        assertThat(offset, equalTo(LearnedFST.NOT_FOUND));

        offset = fst.lookup(new BytesRef("watermelon"));
        assertThat(offset, equalTo(LearnedFST.NOT_FOUND));
    }

    public void testLookupAllTerms() {
        LearnedFST fst = createSimpleLearnedFST();

        String[] termStrings = { "apple", "banana", "cherry", "date", "elderberry",
                                 "fig", "grape", "honeydew", "kiwi", "lemon" };

        for (int i = 0; i < termStrings.length; i++) {
            long offset = fst.lookup(new BytesRef(termStrings[i]));
            assertThat("Term " + termStrings[i] + " should be found", offset, equalTo(i * 100L));
        }
    }

    public void testInvalidConstruction() {
        BytesRef[] terms = new BytesRef[] { new BytesRef("test") };
        long[] offsets = new long[] { 0 };
        RMIModel rootModel = new RMIModel(new double[] { 0.0, 1.0, 0.0, 0.0 }, 0, 10);
        RMIModel[] layer1Models = new RMIModel[] { rootModel };

        // Null root model
        expectThrows(IllegalArgumentException.class, () ->
            new LearnedFST(null, layer1Models, terms, offsets, 100)
        );

        // Null layer1 models
        expectThrows(IllegalArgumentException.class, () ->
            new LearnedFST(rootModel, null, terms, offsets, 100)
        );

        // Empty layer1 models
        expectThrows(IllegalArgumentException.class, () ->
            new LearnedFST(rootModel, new RMIModel[0], terms, offsets, 100)
        );

        // Mismatched terms and offsets
        expectThrows(IllegalArgumentException.class, () ->
            new LearnedFST(rootModel, layer1Models, terms, new long[] { 0, 1 }, 100)
        );

        // Invalid window size
        expectThrows(IllegalArgumentException.class, () ->
            new LearnedFST(rootModel, layer1Models, terms, offsets, 0)
        );
    }

    public void testGetStats() {
        LearnedFST fst = createSimpleLearnedFST();
        LearnedFST.Stats stats = fst.getStats();

        assertNotNull(stats);
        assertThat(stats.numTerms, equalTo(10));
        assertThat(stats.numLayer1Models, equalTo(2));
        assertThat(stats.windowSize, equalTo(100));
        assertFalse(stats.hasFallback);
    }

    public void testToString() {
        LearnedFST fst = createSimpleLearnedFST();
        String str = fst.toString();

        assertNotNull(str);
        assertTrue(str.contains("LearnedFST"));
        assertTrue(str.contains("numTerms=10"));
        assertTrue(str.contains("windowSize=100"));
    }

    public void testWindowSizeAffectsLookup() {
        BytesRef[] terms = new BytesRef[] {
            new BytesRef("a"),
            new BytesRef("b"),
            new BytesRef("c")
        };
        long[] offsets = new long[] { 0, 1000, 2000 };

        // Create a model that predicts poorly (always returns 1000)
        RMIModel poorModel = new RMIModel(new double[] { 1000.0, 0.0, 0.0, 0.0 }, 0, 2000);
        RMIModel[] layer1Models = new RMIModel[] { poorModel };

        // With large window, should still find terms
        LearnedFST fstLargeWindow = new LearnedFST(poorModel, layer1Models, terms, offsets, 1500);
        assertThat(fstLargeWindow.lookup(new BytesRef("a")), equalTo(0L));
        assertThat(fstLargeWindow.lookup(new BytesRef("b")), equalTo(1000L));
        assertThat(fstLargeWindow.lookup(new BytesRef("c")), equalTo(2000L));

        // With small window, might not find all terms (depending on prediction)
        LearnedFST fstSmallWindow = new LearnedFST(poorModel, layer1Models, terms, offsets, 10);
        // The middle term should be found since prediction is 1000
        assertThat(fstSmallWindow.lookup(new BytesRef("b")), equalTo(1000L));
    }

    public void testEmptyTermsList() {
        BytesRef[] emptyTerms = new BytesRef[0];
        long[] emptyOffsets = new long[0];
        RMIModel model = new RMIModel(new double[] { 0.0, 1.0, 0.0, 0.0 }, 0, 10);
        RMIModel[] layer1Models = new RMIModel[] { model };

        // Should not throw, but lookups should return NOT_FOUND
        LearnedFST fst = new LearnedFST(model, layer1Models, emptyTerms, emptyOffsets, 100);
        assertThat(fst.size(), equalTo(0));
        assertThat(fst.lookup(new BytesRef("anything")), equalTo(LearnedFST.NOT_FOUND));
    }

    public void testLargeWindowSize() {
        LearnedFST fst = createSimpleLearnedFST();

        // Even with a very large window, lookups should still work correctly
        BytesRef[] terms = new BytesRef[] { new BytesRef("test") };
        long[] offsets = new long[] { 500 };
        RMIModel model = new RMIModel(new double[] { 0.0, 1000.0, 0.0, 0.0 }, 0, 1000);
        RMIModel[] layer1Models = new RMIModel[] { model };

        LearnedFST fstLarge = new LearnedFST(model, layer1Models, terms, offsets, 10000);
        assertThat(fstLarge.lookup(new BytesRef("test")), equalTo(500L));
    }

    public void testMultipleLayer1Models() {
        BytesRef[] terms = new BytesRef[100];
        long[] offsets = new long[100];
        for (int i = 0; i < 100; i++) {
            terms[i] = new BytesRef("term" + String.format("%03d", i));
            offsets[i] = i;
        }

        // Create root model and multiple layer-1 models
        RMIModel rootModel = new RMIModel(new double[] { 50.0, 0.0, 0.0, 0.0 }, 0, 99);
        RMIModel[] layer1Models = new RMIModel[10];
        for (int i = 0; i < 10; i++) {
            double bias = 50.0; // Center prediction
            layer1Models[i] = new RMIModel(new double[] { bias, 10.0, 0.0, 0.0 }, i * 10, (i + 1) * 10 - 1);
        }

        LearnedFST fst = new LearnedFST(rootModel, layer1Models, terms, offsets, 200);

        // Should be able to find all terms
        for (int i = 0; i < 100; i++) {
            long offset = fst.lookup(new BytesRef("term" + String.format("%03d", i)));
            assertThat("Should find term at index " + i, offset, greaterThanOrEqualTo(0L));
        }
    }
}
