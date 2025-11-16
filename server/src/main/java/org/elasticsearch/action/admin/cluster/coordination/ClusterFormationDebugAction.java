/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.cluster.coordination;

import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.ActionRequest;
import org.elasticsearch.action.ActionRequestValidationException;
import org.elasticsearch.action.ActionResponse;
import org.elasticsearch.action.ActionType;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.HandledTransportAction;
import org.elasticsearch.cluster.ClusterState;
import org.elasticsearch.cluster.coordination.ClusterFormationFailureHelper;
import org.elasticsearch.cluster.coordination.CoordinationDiagnosticsService;
import org.elasticsearch.cluster.coordination.CoordinationMetadata.VotingConfiguration;
import org.elasticsearch.cluster.coordination.Coordinator;
import org.elasticsearch.cluster.node.DiscoveryNode;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.injection.guice.Inject;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.threadpool.ThreadPool;
import org.elasticsearch.transport.TransportService;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Action to fetch cluster formation debugging information.
 * Provides detailed information about discovered nodes, voting configuration, and problems.
 */
public class ClusterFormationDebugAction extends ActionType<ClusterFormationDebugAction.Response> {

    public static final ClusterFormationDebugAction INSTANCE = new ClusterFormationDebugAction();
    public static final String NAME = "cluster:monitor/formation/debug";

    private ClusterFormationDebugAction() {
        super(NAME);
    }

    public static class Request extends ActionRequest {

        public Request() {}

        public Request(StreamInput in) throws IOException {
            super(in);
        }

        @Override
        public ActionRequestValidationException validate() {
            return null;
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            super.writeTo(out);
        }
    }

    public static class Response extends ActionResponse implements ToXContentObject {

        private final String status;
        private final List<NodeInfo> discoveredNodes;
        private final VotingConfigInfo votingConfig;
        private final List<Problem> problems;

        public Response(
            String status,
            List<NodeInfo> discoveredNodes,
            VotingConfigInfo votingConfig,
            List<Problem> problems
        ) {
            this.status = status;
            this.discoveredNodes = discoveredNodes;
            this.votingConfig = votingConfig;
            this.problems = problems;
        }

        public Response(StreamInput in) throws IOException {
            this.status = in.readString();
            this.discoveredNodes = in.readCollectionAsList(NodeInfo::new);
            this.votingConfig = new VotingConfigInfo(in);
            this.problems = in.readCollectionAsList(Problem::new);
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeString(status);
            out.writeCollection(discoveredNodes);
            votingConfig.writeTo(out);
            out.writeCollection(problems);
        }

        @Override
        public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
            builder.startObject();
            builder.field("status", status);

            builder.startArray("discovered_nodes");
            for (NodeInfo node : discoveredNodes) {
                node.toXContent(builder, params);
            }
            builder.endArray();

            builder.field("voting_config");
            votingConfig.toXContent(builder, params);

            builder.startArray("problems");
            for (Problem problem : problems) {
                problem.toXContent(builder, params);
            }
            builder.endArray();

            builder.endObject();
            return builder;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Response response = (Response) o;
            return Objects.equals(status, response.status) &&
                   Objects.equals(discoveredNodes, response.discoveredNodes) &&
                   Objects.equals(votingConfig, response.votingConfig) &&
                   Objects.equals(problems, response.problems);
        }

        @Override
        public int hashCode() {
            return Objects.hash(status, discoveredNodes, votingConfig, problems);
        }

        public static class NodeInfo implements ToXContentObject {
            private final String id;
            private final String name;
            private final String transportAddress;
            private final List<String> roles;
            private final long term;
            private final String mode;
            private final String health;

            public NodeInfo(
                String id,
                String name,
                String transportAddress,
                List<String> roles,
                long term,
                String mode,
                String health
            ) {
                this.id = id;
                this.name = name;
                this.transportAddress = transportAddress;
                this.roles = roles;
                this.term = term;
                this.mode = mode;
                this.health = health;
            }

            public NodeInfo(StreamInput in) throws IOException {
                this.id = in.readString();
                this.name = in.readString();
                this.transportAddress = in.readString();
                this.roles = in.readStringCollectionAsList();
                this.term = in.readLong();
                this.mode = in.readString();
                this.health = in.readString();
            }

            public void writeTo(StreamOutput out) throws IOException {
                out.writeString(id);
                out.writeString(name);
                out.writeString(transportAddress);
                out.writeStringCollection(roles);
                out.writeLong(term);
                out.writeString(mode);
                out.writeString(health);
            }

            @Override
            public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
                builder.startObject();
                builder.field("id", id);
                builder.field("name", name);
                builder.field("transport_address", transportAddress);
                builder.field("roles", roles);
                builder.field("term", term);
                builder.field("mode", mode);
                builder.field("health", health);
                builder.endObject();
                return builder;
            }

            @Override
            public boolean equals(Object o) {
                if (this == o) return true;
                if (o == null || getClass() != o.getClass()) return false;
                NodeInfo nodeInfo = (NodeInfo) o;
                return term == nodeInfo.term &&
                       Objects.equals(id, nodeInfo.id) &&
                       Objects.equals(name, nodeInfo.name) &&
                       Objects.equals(transportAddress, nodeInfo.transportAddress) &&
                       Objects.equals(roles, nodeInfo.roles) &&
                       Objects.equals(mode, nodeInfo.mode) &&
                       Objects.equals(health, nodeInfo.health);
            }

            @Override
            public int hashCode() {
                return Objects.hash(id, name, transportAddress, roles, term, mode, health);
            }
        }

        public static class VotingConfigInfo implements ToXContentObject {
            private final List<String> nodes;
            private final int quorumSize;
            private final List<String> votesReceived;
            private final int votesNeeded;

            public VotingConfigInfo(List<String> nodes, int quorumSize, List<String> votesReceived, int votesNeeded) {
                this.nodes = nodes;
                this.quorumSize = quorumSize;
                this.votesReceived = votesReceived;
                this.votesNeeded = votesNeeded;
            }

            public VotingConfigInfo(StreamInput in) throws IOException {
                this.nodes = in.readStringCollectionAsList();
                this.quorumSize = in.readInt();
                this.votesReceived = in.readStringCollectionAsList();
                this.votesNeeded = in.readInt();
            }

            public void writeTo(StreamOutput out) throws IOException {
                out.writeStringCollection(nodes);
                out.writeInt(quorumSize);
                out.writeStringCollection(votesReceived);
                out.writeInt(votesNeeded);
            }

            @Override
            public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
                builder.startObject();
                builder.field("nodes", nodes);
                builder.field("quorum_size", quorumSize);
                builder.field("votes_received", votesReceived);
                builder.field("votes_needed", votesNeeded);
                builder.endObject();
                return builder;
            }

            @Override
            public boolean equals(Object o) {
                if (this == o) return true;
                if (o == null || getClass() != o.getClass()) return false;
                VotingConfigInfo that = (VotingConfigInfo) o;
                return quorumSize == that.quorumSize &&
                       votesNeeded == that.votesNeeded &&
                       Objects.equals(nodes, that.nodes) &&
                       Objects.equals(votesReceived, that.votesReceived);
            }

            @Override
            public int hashCode() {
                return Objects.hash(nodes, quorumSize, votesReceived, votesNeeded);
            }
        }

        public static class Problem implements ToXContentObject {
            private final String type;
            private final String node;
            private final String description;
            private final List<String> remediation;

            public Problem(String type, String node, String description, List<String> remediation) {
                this.type = type;
                this.node = node;
                this.description = description;
                this.remediation = remediation;
            }

            public Problem(StreamInput in) throws IOException {
                this.type = in.readString();
                this.node = in.readOptionalString();
                this.description = in.readString();
                this.remediation = in.readStringCollectionAsList();
            }

            public void writeTo(StreamOutput out) throws IOException {
                out.writeString(type);
                out.writeOptionalString(node);
                out.writeString(description);
                out.writeStringCollection(remediation);
            }

            @Override
            public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
                builder.startObject();
                builder.field("type", type);
                if (node != null) {
                    builder.field("node", node);
                }
                builder.field("description", description);
                builder.field("remediation", remediation);
                builder.endObject();
                return builder;
            }

            @Override
            public boolean equals(Object o) {
                if (this == o) return true;
                if (o == null || getClass() != o.getClass()) return false;
                Problem problem = (Problem) o;
                return Objects.equals(type, problem.type) &&
                       Objects.equals(node, problem.node) &&
                       Objects.equals(description, problem.description) &&
                       Objects.equals(remediation, problem.remediation);
            }

            @Override
            public int hashCode() {
                return Objects.hash(type, node, description, remediation);
            }
        }
    }

    public static class TransportAction extends HandledTransportAction<Request, Response> {

        private final Coordinator coordinator;
        private final ClusterService clusterService;

        @Inject
        public TransportAction(
            TransportService transportService,
            ActionFilters actionFilters,
            Coordinator coordinator,
            ClusterService clusterService
        ) {
            super(ClusterFormationDebugAction.NAME, transportService, actionFilters, Request::new, ThreadPool.Names.MANAGEMENT);
            this.coordinator = coordinator;
            this.clusterService = clusterService;
        }

        @Override
        protected void doExecute(Task task, Request request, ActionListener<Response> listener) {
            try {
                // Get cluster formation state from coordinator
                ClusterFormationFailureHelper.ClusterFormationState formationState = coordinator.getClusterFormationState();
                ClusterState clusterState = clusterService.state();

                // Determine overall status
                String status = determineStatus(formationState, clusterState);

                // Build discovered nodes list
                List<Response.NodeInfo> discoveredNodes = buildDiscoveredNodes(formationState, clusterState);

                // Build voting configuration info
                Response.VotingConfigInfo votingConfig = buildVotingConfig(formationState, clusterState);

                // Detect problems
                List<Response.Problem> problems = detectProblems(formationState, clusterState);

                listener.onResponse(new Response(status, discoveredNodes, votingConfig, problems));
            } catch (Exception e) {
                listener.onFailure(e);
            }
        }

        private String determineStatus(ClusterFormationFailureHelper.ClusterFormationState formationState, ClusterState clusterState) {
            if (clusterState.nodes().getMasterNode() != null) {
                return "formed";
            } else if (formationState.hasDiscoveredQuorum()) {
                return "forming";
            } else {
                return "failed";
            }
        }

        private List<Response.NodeInfo> buildDiscoveredNodes(
            ClusterFormationFailureHelper.ClusterFormationState formationState,
            ClusterState clusterState
        ) {
            List<Response.NodeInfo> nodes = new ArrayList<>();

            // Add local node
            DiscoveryNode localNode = formationState.localNode();
            nodes.add(new Response.NodeInfo(
                localNode.getId(),
                localNode.getName(),
                localNode.getAddress().toString(),
                localNode.getRoles().stream().map(r -> r.roleName()).toList(),
                formationState.currentTerm(),
                formationState.localNode().isMasterNode() ? "CANDIDATE" : "FOLLOWER",
                formationState.statusInfo().getStatus().displayName()
            ));

            // Add discovered peers
            for (DiscoveryNode peer : formationState.foundPeers()) {
                if (!peer.equals(localNode)) {
                    nodes.add(new Response.NodeInfo(
                        peer.getId(),
                        peer.getName(),
                        peer.getAddress().toString(),
                        peer.getRoles().stream().map(r -> r.roleName()).toList(),
                        formationState.acceptedTerm(),
                        peer.isMasterNode() ? "CANDIDATE" : "FOLLOWER",
                        "healthy"
                    ));
                }
            }

            return nodes;
        }

        private Response.VotingConfigInfo buildVotingConfig(
            ClusterFormationFailureHelper.ClusterFormationState formationState,
            ClusterState clusterState
        ) {
            VotingConfiguration votingConfig = formationState.lastCommittedConfiguration();
            List<String> configNodes = new ArrayList<>(votingConfig.getNodeIds());
            int quorumSize = votingConfig.isEmpty() ? 0 : (configNodes.size() / 2) + 1;

            // Count discovered nodes that are in voting config
            List<String> votesReceived = new ArrayList<>();
            votesReceived.add(formationState.localNode().getId());
            for (DiscoveryNode peer : formationState.foundPeers()) {
                if (configNodes.contains(peer.getId())) {
                    votesReceived.add(peer.getId());
                }
            }

            int votesNeeded = Math.max(0, quorumSize - votesReceived.size());

            return new Response.VotingConfigInfo(configNodes, quorumSize, votesReceived, votesNeeded);
        }

        private List<Response.Problem> detectProblems(
            ClusterFormationFailureHelper.ClusterFormationState formationState,
            ClusterState clusterState
        ) {
            List<Response.Problem> problems = new ArrayList<>();

            VotingConfiguration votingConfig = formationState.lastCommittedConfiguration();
            Set<String> discoveredNodeIds = new HashSet<>();
            discoveredNodeIds.add(formationState.localNode().getId());
            formationState.foundPeers().forEach(peer -> discoveredNodeIds.add(peer.getId()));

            // Check for unreachable nodes in voting config
            for (String nodeId : votingConfig.getNodeIds()) {
                if (!discoveredNodeIds.contains(nodeId)) {
                    String nodeName = formationState.masterEligibleNodes().getOrDefault(nodeId, null) != null
                        ? formationState.masterEligibleNodes().get(nodeId).getName()
                        : nodeId;

                    problems.add(new Response.Problem(
                        "unreachable_node",
                        nodeId,
                        "Node " + nodeName + " is in voting config but not discovered",
                        List.of(
                            "Check if node is running: systemctl status elasticsearch",
                            "Check network connectivity from this node",
                            "Check firewall rules on port 9300",
                            "If node is permanently gone: POST /_cluster/voting_config_exclusions?node_names=" + nodeName
                        )
                    ));
                }
            }

            // Check if cluster has no master
            if (clusterState.nodes().getMasterNode() == null && !formationState.hasDiscoveredQuorum()) {
                problems.add(new Response.Problem(
                    "no_quorum",
                    null,
                    "Cannot form cluster: insufficient nodes discovered for quorum",
                    List.of(
                        "Check that all master-eligible nodes are running",
                        "Verify network connectivity between nodes",
                        "Check cluster.initial_master_nodes setting if bootstrapping",
                        "Review discovery.seed_hosts configuration"
                    )
                ));
            }

            return problems;
        }
    }
}
