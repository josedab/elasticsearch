/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.vectorwarm;

import org.elasticsearch.action.admin.indices.vectorwarm.VectorWarmRequest;
import org.elasticsearch.action.admin.indices.vectorwarm.VectorWarmResponse;
import org.elasticsearch.test.ESIntegTestCase;
import org.elasticsearch.xcontent.XContentBuilder;
import org.elasticsearch.xcontent.XContentFactory;

import static org.elasticsearch.test.hamcrest.ElasticsearchAssertions.assertAcked;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;

@ESIntegTestCase.ClusterScope(scope = ESIntegTestCase.Scope.TEST)
public class VectorWarmIT extends ESIntegTestCase {

    public void testWarmVectorGraphs() throws Exception {
        // Create an index with a vector field
        XContentBuilder mapping = XContentFactory.jsonBuilder()
            .startObject()
            .startObject("properties")
            .startObject("embedding")
            .field("type", "dense_vector")
            .field("dims", 128)
            .field("index", true)
            .field("similarity", "cosine")
            .endObject()
            .endObject()
            .endObject();

        assertAcked(indicesAdmin().prepareCreate("test-vectors").setMapping(mapping).get());
        ensureGreen("test-vectors");

        // Index some documents with vectors
        for (int i = 0; i < 10; i++) {
            float[] vector = new float[128];
            for (int j = 0; j < 128; j++) {
                vector[j] = randomFloat();
            }
            prepareIndex("test-vectors").setSource("embedding", vector).get();
        }

        // Refresh to make documents searchable
        indicesAdmin().prepareRefresh("test-vectors").get();

        // Warm the vector graphs
        VectorWarmRequest request = new VectorWarmRequest("test-vectors");
        VectorWarmResponse response = client().execute(TransportVectorWarmAction.TYPE, request).get();

        // Verify the response
        assertThat(response.getSuccessfulShards(), greaterThanOrEqualTo(1));
        assertThat(response.getFailedShards(), equalTo(0));
    }

    public void testWarmSpecificFields() throws Exception {
        // Create an index with multiple vector fields
        XContentBuilder mapping = XContentFactory.jsonBuilder()
            .startObject()
            .startObject("properties")
            .startObject("embedding1")
            .field("type", "dense_vector")
            .field("dims", 64)
            .field("index", true)
            .field("similarity", "cosine")
            .endObject()
            .startObject("embedding2")
            .field("type", "dense_vector")
            .field("dims", 64)
            .field("index", true)
            .field("similarity", "l2_norm")
            .endObject()
            .endObject()
            .endObject();

        assertAcked(indicesAdmin().prepareCreate("test-multi-vectors").setMapping(mapping).get());
        ensureGreen("test-multi-vectors");

        // Index some documents
        for (int i = 0; i < 5; i++) {
            float[] vector1 = new float[64];
            float[] vector2 = new float[64];
            for (int j = 0; j < 64; j++) {
                vector1[j] = randomFloat();
                vector2[j] = randomFloat();
            }
            prepareIndex("test-multi-vectors").setSource("embedding1", vector1, "embedding2", vector2).get();
        }

        indicesAdmin().prepareRefresh("test-multi-vectors").get();

        // Warm only embedding1
        VectorWarmRequest request = new VectorWarmRequest("test-multi-vectors");
        request.fields("embedding1");
        VectorWarmResponse response = client().execute(TransportVectorWarmAction.TYPE, request).get();

        assertThat(response.getSuccessfulShards(), greaterThanOrEqualTo(1));
        assertThat(response.getFailedShards(), equalTo(0));
    }

    public void testWarmNonExistentIndex() {
        VectorWarmRequest request = new VectorWarmRequest("non-existent-index");
        VectorWarmResponse response = client().execute(TransportVectorWarmAction.TYPE, request).get();

        // Should complete without errors, but no shards warmed
        assertThat(response.getTotalShards(), equalTo(0));
    }

    public void testWarmIndexWithoutVectorFields() throws Exception {
        // Create an index without vector fields
        assertAcked(indicesAdmin().prepareCreate("test-no-vectors").get());
        ensureGreen("test-no-vectors");

        // Index some regular documents
        prepareIndex("test-no-vectors").setSource("field", "value").get();
        indicesAdmin().prepareRefresh("test-no-vectors").get();

        // Warm should succeed but warm 0 graphs
        VectorWarmRequest request = new VectorWarmRequest("test-no-vectors");
        VectorWarmResponse response = client().execute(TransportVectorWarmAction.TYPE, request).get();

        assertThat(response.getSuccessfulShards(), greaterThanOrEqualTo(1));
        assertThat(response.getTotalGraphsWarmed(), equalTo(0));
    }
}
