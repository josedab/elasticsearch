# RFC-0014: Visual Cluster Formation Debugger

**Status**: Draft  
**Priority**: P2 (Medium)  
**Category**: Developer Experience  
**Authors**: Jose David Baena  
**Created**: 2024-11-16  
**Updated**: 2024-11-16  

---

## Summary

Provide a real-time visual debugging interface for cluster formation issues, replacing cryptic log messages with interactive diagrams showing node discovery, voting configuration, and specific remediation steps.

## Motivation

### Current Debugging Experience

**Cryptic log messages**:
```
[2024-11-16T08:00:00,000][WARN][o.e.c.c.ClusterFormationFailureHelper] 
master not discovered yet: have discovered []; 
discovery will continue using [] from hosts providers and [] from last-known cluster state
```

**User questions**:
- Which nodes are trying to form cluster?
- Why can't they achieve quorum?
- What's the voting configuration?
- How to fix it?

**Current debugging**: Read logs, understand voting math, manually diagnose.

### Proposed Visual Debugger

**Real-time web UI showing**:
```
Cluster Formation Status

Discovered Nodes:
  ● node-1 (master-eligible) - Term: 5, Healthy
  ● node-2 (master-eligible) - Term: 5, Healthy
  ○ node-3 (master-eligible) - Term: 3, Cannot reach others

Voting Configuration: [node-1, node-2, node-3]
Current Votes: [node-1, node-2] (2/3 = 66%)

❌ Cannot form cluster: Need 3/3 votes for quorum

Problem Detected:
  - node-3 cannot reach node-1 and node-2
  - Likely network partition or firewall issue

Recommended Actions:
  1. Check network connectivity: ping node-3 from node-1
  2. Check firewall rules on port 9300
  3. If node-3 is permanently gone: POST /_cluster/voting_config_exclusions?node_names=node-3
```

---

## Detailed Design

### 1. REST API

```bash
GET /_debug/cluster_formation

{
  "status": "forming",
  "discovered_nodes": [
    {
      "id": "node-1",
      "name": "master-1",
      "transport_address": "10.0.1.5:9300",
      "roles": ["master"],
      "term": 5,
      "mode": "CANDIDATE",
      "health": "healthy"
    }
  ],
  "voting_config": {
    "nodes": ["node-1", "node-2", "node-3"],
    "quorum_size": 2,
    "votes_received": ["node-1", "node-2"],
    "votes_needed": 1
  },
  "problems": [
    {
      "type": "unreachable_node",
      "node": "node-3",
      "description": "Node node-3 in voting config but not discovered",
      "remediation": [
        "Check if node-3 is running: systemctl status elasticsearch",
        "Check network: ping 10.0.1.7 from 10.0.1.5",
        "Exclude if permanently gone: POST /_cluster/voting_config_exclusions?node_names=node-3"
      ]
    }
  ]
}
```

### 2. Interactive Web UI

**Plugin at**: `/_plugins/formation_debugger`

**Features**:
- Real-time node discovery graph
- Voting configuration visualization  
- Problem detection with fixes
- One-click remediation
- Historical timeline

---

## Implementation Guidance

**Timeline**: 8 weeks
- Week 1-2: Backend API  
- Week 3-4: WebSocket streaming  
- Week 5-6: Web UI  
- Week 7-8: Testing

---

## Success Metrics

1. **Time to diagnose**: Reduce from hours to minutes
2. **User satisfaction**: 80% find helpful
3. **Adoption**: Used in 40% during setup

---

## References

- [Elasticsearch Blog Post 01: Cluster Coordination](../blog-posts/01-elasticsearch-cluster-coordination-beyond-basics.md)
- [Failure Modes Analysis](../failure-modes-recovery-scenarios.md)

---

**Status**: Developer experience improvement, high value for troubleshooting