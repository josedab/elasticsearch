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
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.RestResponse;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;

import java.io.IOException;
import java.util.List;

import static org.elasticsearch.rest.RestRequest.Method.GET;

/**
 * REST handler for the cluster formation debugger web UI.
 * Serves an HTML interface for visualizing cluster formation status.
 */
@ServerlessScope(Scope.INTERNAL)
public class RestClusterFormationDebugUIAction extends BaseRestHandler {

    @Override
    public List<Route> routes() {
        return List.of(new Route(GET, "/_plugins/formation_debugger"));
    }

    @Override
    public String getName() {
        return "cluster_formation_debug_ui_action";
    }

    @Override
    public RestChannelConsumer prepareRequest(final RestRequest request, final NodeClient client) throws IOException {
        return channel -> {
            String html = generateHTML();
            RestResponse response = new RestResponse(RestStatus.OK, "text/html", html);
            channel.sendResponse(response);
        };
    }

    @Override
    public boolean canTripCircuitBreaker() {
        return false;
    }

    private String generateHTML() {
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Cluster Formation Debugger</title>
                <style>
                    * {
                        margin: 0;
                        padding: 0;
                        box-sizing: border-box;
                    }

                    body {
                        font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif;
                        background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
                        min-height: 100vh;
                        padding: 20px;
                    }

                    .container {
                        max-width: 1400px;
                        margin: 0 auto;
                        background: white;
                        border-radius: 12px;
                        box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
                        overflow: hidden;
                    }

                    header {
                        background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
                        color: white;
                        padding: 30px;
                        text-align: center;
                    }

                    h1 {
                        font-size: 2.5em;
                        margin-bottom: 10px;
                    }

                    .subtitle {
                        font-size: 1.1em;
                        opacity: 0.9;
                    }

                    .content {
                        padding: 30px;
                    }

                    .status-badge {
                        display: inline-block;
                        padding: 8px 20px;
                        border-radius: 20px;
                        font-weight: bold;
                        font-size: 1.1em;
                        margin: 20px 0;
                    }

                    .status-formed { background: #10b981; color: white; }
                    .status-forming { background: #f59e0b; color: white; }
                    .status-failed { background: #ef4444; color: white; }

                    .section {
                        margin: 30px 0;
                        padding: 20px;
                        background: #f9fafb;
                        border-radius: 8px;
                        border-left: 4px solid #667eea;
                    }

                    .section h2 {
                        color: #1f2937;
                        margin-bottom: 15px;
                        font-size: 1.5em;
                    }

                    .node-card {
                        background: white;
                        padding: 15px;
                        margin: 10px 0;
                        border-radius: 8px;
                        border: 2px solid #e5e7eb;
                        transition: all 0.3s;
                    }

                    .node-card:hover {
                        border-color: #667eea;
                        transform: translateY(-2px);
                        box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
                    }

                    .node-card.healthy { border-left: 4px solid #10b981; }
                    .node-card.unhealthy { border-left: 4px solid #ef4444; }

                    .node-header {
                        display: flex;
                        justify-content: space-between;
                        align-items: center;
                        margin-bottom: 10px;
                    }

                    .node-name {
                        font-weight: bold;
                        font-size: 1.2em;
                        color: #1f2937;
                    }

                    .node-status {
                        padding: 4px 12px;
                        border-radius: 12px;
                        font-size: 0.85em;
                        font-weight: 600;
                    }

                    .health-healthy { background: #d1fae5; color: #065f46; }
                    .health-unhealthy { background: #fee2e2; color: #991b1b; }

                    .node-details {
                        display: grid;
                        grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
                        gap: 10px;
                        margin-top: 10px;
                        font-size: 0.9em;
                    }

                    .detail-item {
                        color: #6b7280;
                    }

                    .detail-item strong {
                        color: #374151;
                    }

                    .voting-info {
                        background: white;
                        padding: 20px;
                        border-radius: 8px;
                        border: 2px solid #e5e7eb;
                    }

                    .voting-metric {
                        display: inline-block;
                        margin: 10px 20px 10px 0;
                        font-size: 1.1em;
                    }

                    .voting-metric strong {
                        color: #667eea;
                        font-size: 1.3em;
                    }

                    .progress-bar {
                        background: #e5e7eb;
                        height: 30px;
                        border-radius: 15px;
                        overflow: hidden;
                        margin: 15px 0;
                    }

                    .progress-fill {
                        height: 100%;
                        background: linear-gradient(90deg, #667eea 0%, #764ba2 100%);
                        display: flex;
                        align-items: center;
                        justify-content: center;
                        color: white;
                        font-weight: bold;
                        transition: width 0.5s;
                    }

                    .problem-card {
                        background: #fef2f2;
                        border: 2px solid #fecaca;
                        border-left: 4px solid #ef4444;
                        padding: 20px;
                        margin: 15px 0;
                        border-radius: 8px;
                    }

                    .problem-header {
                        font-weight: bold;
                        color: #991b1b;
                        font-size: 1.1em;
                        margin-bottom: 10px;
                    }

                    .problem-description {
                        color: #7f1d1d;
                        margin: 10px 0;
                    }

                    .remediation {
                        background: white;
                        padding: 15px;
                        border-radius: 6px;
                        margin-top: 15px;
                    }

                    .remediation h4 {
                        color: #059669;
                        margin-bottom: 10px;
                    }

                    .remediation ol {
                        margin-left: 20px;
                        color: #374151;
                    }

                    .remediation li {
                        margin: 8px 0;
                        line-height: 1.6;
                    }

                    .refresh-button {
                        background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
                        color: white;
                        border: none;
                        padding: 12px 30px;
                        border-radius: 6px;
                        font-size: 1em;
                        font-weight: bold;
                        cursor: pointer;
                        transition: all 0.3s;
                    }

                    .refresh-button:hover {
                        transform: translateY(-2px);
                        box-shadow: 0 4px 12px rgba(102, 126, 234, 0.4);
                    }

                    .loading {
                        text-align: center;
                        padding: 40px;
                        color: #6b7280;
                        font-size: 1.1em;
                    }

                    .error {
                        background: #fee2e2;
                        border: 2px solid #fecaca;
                        padding: 20px;
                        border-radius: 8px;
                        color: #991b1b;
                        margin: 20px 0;
                    }

                    code {
                        background: #1f2937;
                        color: #10b981;
                        padding: 2px 6px;
                        border-radius: 3px;
                        font-family: 'Courier New', monospace;
                    }

                    .no-problems {
                        text-align: center;
                        padding: 30px;
                        color: #059669;
                        font-size: 1.2em;
                        background: #d1fae5;
                        border-radius: 8px;
                    }
                </style>
            </head>
            <body>
                <div class="container">
                    <header>
                        <h1>🔍 Cluster Formation Debugger</h1>
                        <p class="subtitle">Real-time visualization of Elasticsearch cluster formation</p>
                    </header>

                    <div class="content">
                        <div style="text-align: center; margin-bottom: 20px;">
                            <button class="refresh-button" onclick="loadData()">🔄 Refresh</button>
                        </div>

                        <div id="data-container">
                            <div class="loading">Loading cluster formation data...</div>
                        </div>
                    </div>
                </div>

                <script>
                    async function loadData() {
                        const container = document.getElementById('data-container');
                        container.innerHTML = '<div class="loading">Loading cluster formation data...</div>';

                        try {
                            const response = await fetch('/_debug/cluster_formation');
                            if (!response.ok) {
                                throw new Error(`HTTP error! status: ${response.status}`);
                            }
                            const data = await response.json();
                            renderData(data);
                        } catch (error) {
                            container.innerHTML = `
                                <div class="error">
                                    <strong>Error loading data:</strong> ${error.message}
                                    <br><br>
                                    Make sure Elasticsearch is running and the cluster formation debug endpoint is available.
                                </div>
                            `;
                        }
                    }

                    function renderData(data) {
                        const statusClass = `status-${data.status}`;
                        const statusText = data.status.charAt(0).toUpperCase() + data.status.slice(1);

                        let html = `
                            <div style="text-align: center;">
                                <span class="status-badge ${statusClass}">Status: ${statusText}</span>
                            </div>

                            <div class="section">
                                <h2>📡 Discovered Nodes</h2>
                        `;

                        if (data.discovered_nodes && data.discovered_nodes.length > 0) {
                            data.discovered_nodes.forEach(node => {
                                const healthClass = node.health === 'healthy' ? 'healthy' : 'unhealthy';
                                const healthBadge = node.health === 'healthy' ? 'health-healthy' : 'health-unhealthy';
                                html += `
                                    <div class="node-card ${healthClass}">
                                        <div class="node-header">
                                            <span class="node-name">${node.name}</span>
                                            <span class="node-status ${healthBadge}">${node.health}</span>
                                        </div>
                                        <div class="node-details">
                                            <div class="detail-item"><strong>ID:</strong> ${node.id}</div>
                                            <div class="detail-item"><strong>Address:</strong> ${node.transport_address}</div>
                                            <div class="detail-item"><strong>Roles:</strong> ${node.roles.join(', ')}</div>
                                            <div class="detail-item"><strong>Term:</strong> ${node.term}</div>
                                            <div class="detail-item"><strong>Mode:</strong> ${node.mode}</div>
                                        </div>
                                    </div>
                                `;
                            });
                        } else {
                            html += '<p>No nodes discovered</p>';
                        }

                        html += '</div>';

                        // Voting Configuration
                        if (data.voting_config) {
                            const vc = data.voting_config;
                            const percentage = vc.quorum_size > 0
                                ? Math.round((vc.votes_received.length / vc.quorum_size) * 100)
                                : 0;

                            html += `
                                <div class="section">
                                    <h2>🗳️ Voting Configuration</h2>
                                    <div class="voting-info">
                                        <div class="voting-metric">
                                            <strong>${vc.votes_received.length}</strong> / <strong>${vc.quorum_size}</strong> votes
                                        </div>
                                        <div class="voting-metric">
                                            <strong>${vc.votes_needed}</strong> more needed
                                        </div>

                                        <div class="progress-bar">
                                            <div class="progress-fill" style="width: ${percentage}%">
                                                ${percentage}%
                                            </div>
                                        </div>

                                        <div style="margin-top: 15px;">
                                            <strong>Nodes in config:</strong> ${vc.nodes.join(', ')}
                                        </div>
                                        <div style="margin-top: 10px;">
                                            <strong>Votes received from:</strong> ${vc.votes_received.join(', ') || 'none'}
                                        </div>
                                    </div>
                                </div>
                            `;
                        }

                        // Problems
                        html += '<div class="section"><h2>⚠️ Problems & Remediation</h2>';

                        if (data.problems && data.problems.length > 0) {
                            data.problems.forEach(problem => {
                                html += `
                                    <div class="problem-card">
                                        <div class="problem-header">
                                            ${problem.type.replace(/_/g, ' ').toUpperCase()}
                                            ${problem.node ? ` - Node: ${problem.node}` : ''}
                                        </div>
                                        <div class="problem-description">
                                            ${problem.description}
                                        </div>
                                        <div class="remediation">
                                            <h4>✅ Recommended Actions:</h4>
                                            <ol>
                                `;

                                problem.remediation.forEach(step => {
                                    html += `<li>${step}</li>`;
                                });

                                html += `
                                            </ol>
                                        </div>
                                    </div>
                                `;
                            });
                        } else {
                            html += '<div class="no-problems">✅ No problems detected! Cluster is healthy.</div>';
                        }

                        html += '</div>';

                        document.getElementById('data-container').innerHTML = html;
                    }

                    // Auto-refresh every 5 seconds
                    setInterval(loadData, 5000);

                    // Initial load
                    loadData();
                </script>
            </body>
            </html>
            """;
    }
}
