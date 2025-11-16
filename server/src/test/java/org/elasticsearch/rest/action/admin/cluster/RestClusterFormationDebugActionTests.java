/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.admin.cluster;

import org.elasticsearch.client.internal.node.NodeClient;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.test.ESTestCase;
import org.elasticsearch.test.rest.FakeRestRequest;

import static org.hamcrest.Matchers.equalTo;
import static org.mockito.Mockito.mock;

public class RestClusterFormationDebugActionTests extends ESTestCase {

    public void testRoutes() {
        RestClusterFormationDebugAction action = new RestClusterFormationDebugAction();
        assertEquals(1, action.routes().size());
        assertEquals("/_debug/cluster_formation", action.routes().get(0).getPath());
        assertEquals(RestRequest.Method.GET, action.routes().get(0).getMethod());
    }

    public void testName() {
        RestClusterFormationDebugAction action = new RestClusterFormationDebugAction();
        assertThat(action.getName(), equalTo("cluster_formation_debug_action"));
    }

    public void testCannotTripCircuitBreaker() {
        RestClusterFormationDebugAction action = new RestClusterFormationDebugAction();
        assertFalse(action.canTripCircuitBreaker());
    }

    public void testPrepareRequest() throws Exception {
        RestClusterFormationDebugAction action = new RestClusterFormationDebugAction();
        FakeRestRequest request = new FakeRestRequest.Builder(xContentRegistry())
            .withMethod(RestRequest.Method.GET)
            .withPath("/_debug/cluster_formation")
            .build();

        // Ensure prepareRequest doesn't throw an exception
        assertNotNull(action.prepareRequest(request, mock(NodeClient.class)));
    }
}
