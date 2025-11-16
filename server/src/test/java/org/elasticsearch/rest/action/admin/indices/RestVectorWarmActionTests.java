/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.admin.indices;

import org.elasticsearch.action.admin.indices.vectorwarm.VectorWarmRequest;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.test.ESTestCase;
import org.elasticsearch.test.rest.FakeRestRequest;
import org.elasticsearch.xcontent.XContentParser;
import org.elasticsearch.xcontent.json.JsonXContent;

import java.io.IOException;
import java.util.HashMap;

import static org.hamcrest.Matchers.arrayContaining;
import static org.hamcrest.Matchers.equalTo;

public class RestVectorWarmActionTests extends ESTestCase {

    public void testFieldsParameterSet() throws Exception {
        final HashMap<String, String> params = new HashMap<>();
        params.put("fields", "embedding,title_vector");
        final RestRequest restRequest = new FakeRestRequest.Builder(xContentRegistry()).withParams(params).build();
        VectorWarmRequest warmRequest = new VectorWarmRequest();
        warmRequest.fields(restRequest.param("fields").split(","));

        assertThat(warmRequest.fields().length, equalTo(2));
        assertThat(warmRequest.fields()[0], equalTo("embedding"));
        assertThat(warmRequest.fields()[1], equalTo("title_vector"));
    }

    public void testParseRequestBody() throws IOException {
        String json = "{\"fields\": [\"embedding\", \"image_vector\"]}";
        try (XContentParser parser = createParser(JsonXContent.jsonXContent, json)) {
            VectorWarmRequest request = new VectorWarmRequest();
            RestVectorWarmAction.fromRequest(parser, request);

            assertThat(request.fields().length, equalTo(2));
            assertThat(request.fields(), arrayContaining("embedding", "image_vector"));
        }
    }

    public void testEmptyFields() throws IOException {
        String json = "{}";
        try (XContentParser parser = createParser(JsonXContent.jsonXContent, json)) {
            VectorWarmRequest request = new VectorWarmRequest();
            RestVectorWarmAction.fromRequest(parser, request);

            assertThat(request.fields().length, equalTo(0));
        }
    }
}
