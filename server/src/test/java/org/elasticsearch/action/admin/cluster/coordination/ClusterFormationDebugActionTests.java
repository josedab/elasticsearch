/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.cluster.coordination;

import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.test.AbstractWireSerializingTestCase;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ClusterFormationDebugActionTests extends AbstractWireSerializingTestCase<ClusterFormationDebugAction.Response> {

    @Override
    protected Writeable.Reader<ClusterFormationDebugAction.Response> instanceReader() {
        return ClusterFormationDebugAction.Response::new;
    }

    @Override
    protected ClusterFormationDebugAction.Response createTestInstance() {
        String status = randomFrom("formed", "forming", "failed");

        List<ClusterFormationDebugAction.Response.NodeInfo> nodes = new ArrayList<>();
        int numNodes = randomIntBetween(1, 5);
        for (int i = 0; i < numNodes; i++) {
            nodes.add(new ClusterFormationDebugAction.Response.NodeInfo(
                randomAlphaOfLength(10),
                randomAlphaOfLength(10),
                randomAlphaOfLength(20),
                List.of("master", "data"),
                randomLong(),
                randomFrom("CANDIDATE", "FOLLOWER"),
                randomFrom("healthy", "unhealthy")
            ));
        }

        List<String> votingNodes = new ArrayList<>();
        for (int i = 0; i < randomIntBetween(1, 3); i++) {
            votingNodes.add(randomAlphaOfLength(10));
        }

        ClusterFormationDebugAction.Response.VotingConfigInfo votingConfig =
            new ClusterFormationDebugAction.Response.VotingConfigInfo(
                votingNodes,
                randomIntBetween(1, 3),
                votingNodes.subList(0, Math.min(votingNodes.size(), randomIntBetween(0, votingNodes.size()))),
                randomIntBetween(0, 2)
            );

        List<ClusterFormationDebugAction.Response.Problem> problems = new ArrayList<>();
        int numProblems = randomIntBetween(0, 3);
        for (int i = 0; i < numProblems; i++) {
            problems.add(new ClusterFormationDebugAction.Response.Problem(
                randomFrom("unreachable_node", "no_quorum"),
                randomBoolean() ? randomAlphaOfLength(10) : null,
                randomAlphaOfLength(50),
                List.of(randomAlphaOfLength(30), randomAlphaOfLength(30))
            ));
        }

        return new ClusterFormationDebugAction.Response(status, nodes, votingConfig, problems);
    }

    @Override
    protected ClusterFormationDebugAction.Response mutateInstance(ClusterFormationDebugAction.Response instance) throws IOException {
        // Change the status to create a different instance
        String newStatus = switch (instance.toXContent(null, null).toString()) {
            case "formed" -> "forming";
            case "forming" -> "failed";
            default -> "formed";
        };

        return new ClusterFormationDebugAction.Response(
            newStatus,
            new ArrayList<>(),
            new ClusterFormationDebugAction.Response.VotingConfigInfo(List.of(), 0, List.of(), 0),
            List.of()
        );
    }

    public void testRequestSerialization() throws IOException {
        ClusterFormationDebugAction.Request request = new ClusterFormationDebugAction.Request();
        assertNull(request.validate());
    }

    public void testNodeInfoEquality() {
        ClusterFormationDebugAction.Response.NodeInfo node1 = new ClusterFormationDebugAction.Response.NodeInfo(
            "id1", "name1", "addr1", List.of("master"), 1L, "CANDIDATE", "healthy"
        );
        ClusterFormationDebugAction.Response.NodeInfo node2 = new ClusterFormationDebugAction.Response.NodeInfo(
            "id1", "name1", "addr1", List.of("master"), 1L, "CANDIDATE", "healthy"
        );
        assertEquals(node1, node2);
        assertEquals(node1.hashCode(), node2.hashCode());
    }

    public void testVotingConfigInfoEquality() {
        ClusterFormationDebugAction.Response.VotingConfigInfo vc1 =
            new ClusterFormationDebugAction.Response.VotingConfigInfo(
                List.of("node1"), 1, List.of("node1"), 0
            );
        ClusterFormationDebugAction.Response.VotingConfigInfo vc2 =
            new ClusterFormationDebugAction.Response.VotingConfigInfo(
                List.of("node1"), 1, List.of("node1"), 0
            );
        assertEquals(vc1, vc2);
        assertEquals(vc1.hashCode(), vc2.hashCode());
    }

    public void testProblemEquality() {
        ClusterFormationDebugAction.Response.Problem p1 = new ClusterFormationDebugAction.Response.Problem(
            "unreachable_node", "node1", "desc", List.of("fix1")
        );
        ClusterFormationDebugAction.Response.Problem p2 = new ClusterFormationDebugAction.Response.Problem(
            "unreachable_node", "node1", "desc", List.of("fix1")
        );
        assertEquals(p1, p2);
        assertEquals(p1.hashCode(), p2.hashCode());
    }
}
