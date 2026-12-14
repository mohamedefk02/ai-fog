# AI-Based Intelligent Task Offloading in Fog Computing

## Project specification

**Working title:** AI-Fog — Intelligent Task Offloading Using Decision Models  
**Course:** Fog Computing, Interconnection, Networks and Security  
**Team:** 2 students  
**Time budget:** 1 week  
**Simulation platform:** iFogSim2

---

## 1. Project overview

Fog Computing brings computation closer to the devices and applications that generate data. Instead of sending every task to a distant cloud, tasks can be executed on nearby fog nodes. The challenge is deciding **where each task should run** while considering resource availability, network conditions, deadlines and security constraints.

This project proposes an AI-assisted task-offloading system using **iFogSim2**. A decision model (for example, Jev or Google's Gemini Decision 1, if suitable access and an API are available) receives a structured description of the current simulation state and selects an execution destination from a limited set of valid choices.

The project compares this approach with conventional strategies to determine whether AI-assisted decisions provide measurable benefits.

## 2. Problem statement

In a distributed Fog Computing environment, fog nodes have different CPU and memory capacities and are connected through networks with different latency and bandwidth. Workloads also vary over time.

A poor task-placement decision can cause:
- High execution or communication latency.
- Network congestion and unnecessary data transfers.
- Overloaded fog nodes and underused resources.
- Missed application deadlines.
- Placement on nodes that do not satisfy defined security or trust requirements.

**Problematic question**

> How can an AI decision model select an appropriate execution destination for incoming tasks in a Fog–Cloud environment while respecting resource, network, deadline and security constraints?

## 3. Proposed solution

Develop a simulation in iFogSim2 containing several fog nodes and a cloud datacenter. For each task (or task batch), the system collects the relevant state of the environment and passes it to a decision engine.

The decision engine chooses one of a small number of valid actions:

1. Execute on Fog Node A.
2. Execute on Fog Node B.
3. Offload to the Cloud.
4. Reject or defer the task, if the scenario permits it.

The simulator then applies the selected placement and records the results.

The AI decision model is an **orchestration component**, not a model running on every fog node. Its decision time must be measured separately because an external API call can add real-world delay.

## 4. Architecture

```text
             Incoming application tasks
                        |
                        v
             +----------------------+
             |     iFogSim2         |
             |  Fog–Cloud scenario  |
             +----------+-----------+
                        |
                        v
             +----------------------+
             | State / Metrics      |
             | CPU, RAM, bandwidth  |
             | latency, task size   |
             | deadline, trust      |
             +----------+-----------+
                        |
                        v
             +----------------------+
             | Constraint Filter    |
             | Remove unavailable   |
             | or untrusted nodes    |
             +----------+-----------+
                        |
                        v
             +----------------------+
             | AI Decision Engine   |
             | Jev / Gemini Decision|
             | (if API access works)|
             +----------+-----------+
                        |
                selected destination
                        |
                        v
             +----------------------+
             | Placement / Offload  |
             | Fog A / Fog B / Cloud|
             +----------+-----------+
                        |
                        v
             +----------------------+
             | Simulation Results   |
             | latency, network use  |
             | deadlines, resources  |
             +----------------------+
```

### Main components

**A. Fog–Cloud simulation (iFogSim2)**
- Defines the cloud datacenter, fog nodes, network links and application workload.
- Models node processing capacity and network characteristics.
- Executes tasks according to the placement decisions.

**B. State collector**
- Reads the current resource and network state from the simulation.
- Prepares a compact, structured representation for the decision engine.
- Includes only information relevant to the current placement decision.

**C. Constraint filter**
- Removes nodes that cannot execute the task because of insufficient resources.
- Excludes unavailable nodes.
- Excludes nodes that fail the scenario's trust or security requirements.
- Ensures the decision model can only choose from valid destinations.

**D. AI decision engine**
- Receives the state and valid destination options.
- Returns one permitted action in a strict machine-readable format.
- Does not directly modify the simulator or execute arbitrary commands.
- Uses a deterministic fallback policy if the model is unavailable or returns an invalid answer.

**E. Evaluation module**
- Records simulation metrics and compares the different placement strategies.
- Separately records the decision model's response time and API overhead.

## 5. Role of AI

The AI component must influence the placement decision; it should not merely generate explanations or summarize metrics.

For each decision, the model receives structured information such as:

```json
{
  "task": {
    "id": "task-17",
    "cpu_requirement": 500,
    "ram_requirement": 256,
    "data_size_mb": 5,
    "deadline_ms": 150
  },
  "candidates": [
    {
      "id": "fog-a",
      "available_cpu": 1200,
      "available_ram": 1024,
      "estimated_network_latency_ms": 12,
      "bandwidth_mbps": 100,
      "trusted": true
    },
    {
      "id": "fog-b",
      "available_cpu": 800,
      "available_ram": 512,
      "estimated_network_latency_ms": 25,
      "bandwidth_mbps": 50,
      "trusted": true
    },
    {
      "id": "cloud",
      "available_cpu": 8000,
      "available_ram": 8192,
      "estimated_network_latency_ms": 90,
      "bandwidth_mbps": 1000,
      "trusted": true
    }
  ],
  "valid_actions": ["fog-a", "fog-b", "cloud"]
}
```

The model should return only a valid destination, for example:

```json
{
  "selected_node": "fog-a",
  "reason": "Lowest estimated network latency among valid candidates"
}
```

The exact prompt, response schema and API integration depend on the selected decision model and its current documentation.

### Important implementation note

Jev and Google's Gemini Decision 1 should be treated as **candidate decision engines**, not assumed to be interchangeable or automatically available. Before committing to either one, verify:
- That the exact model/product is publicly accessible to your team.
- That it provides an API suitable for programmatic decisions.
- Its pricing, rate limits and usage restrictions.
- Whether its response can be constrained to a fixed set of actions.

If neither is accessible within the project deadline, use a simple local decision policy as a fallback and clearly document that the external decision-model integration could not be completed. Do not claim to have used a model that was not actually tested.

## 6. Networking and security dimensions

The project is a simulation, so networking and security should be represented explicitly in the scenario.

### Networking
- Create a topology with multiple fog nodes and a cloud datacenter.
- Configure different link latencies and bandwidth capacities.
- Model communication costs when tasks or data are offloaded.
- Simulate congested links and changing network conditions.
- Compare local fog execution with remote cloud execution.

### Security
- Assign trust levels or security eligibility to fog nodes.
- Enforce placement constraints so sensitive tasks can only run on approved nodes.
- Simulate an unavailable or untrusted node and verify that it is excluded.
- Explain how secure communication would be used between orchestration components in a real deployment.

**Scope clarification:** iFogSim2 models Fog/Cloud infrastructure and network characteristics; it is not a packet-level network emulator. The simulation alone does not demonstrate real TLS handshakes, firewall configuration or packet inspection. Those would require a complementary practical demonstration with networking tools, if time permits.

## 7. Experimental comparison

Implement and compare three strategies:

| Strategy | Description |
|---|---|
| Cloud-only | Sends every task to the cloud. |
| Heuristic baseline | Selects a feasible fog node using a simple rule, such as lowest estimated latency or least load. |
| AI decision model | Selects a feasible destination using the structured state and valid action list. |

Use the same workload, topology and simulation conditions for all strategies. Repeat experiments where appropriate.

### Evaluation metrics

| Metric | What it measures |
|---|---|
| Average task completion time | Time taken to complete tasks in the simulation |
| Network usage | Data transferred across network links |
| Deadline satisfaction | Percentage of tasks completed before their deadlines |
| Resource utilization | CPU and memory usage across nodes |
| Load distribution | Whether work is concentrated on a small number of nodes |
| Constraint violations | Number of placements that violate resource or trust rules |
| Decision response time | Real time required by the AI decision engine |

Report simulation execution metrics separately from external AI inference/API time. If the decision model is called online, include its overhead in a separate end-to-end measurement as well.

## 8. One-week implementation plan

The priority is a working experiment, not a large platform.

| Day | Tasks | Deliverable |
|---|---|---|
| 1 | Set up iFogSim2, run an existing example, understand the placement flow | Working baseline simulation |
| 2 | Define a small topology with two fog nodes and one cloud; create a workload | Reproducible Fog–Cloud scenario |
| 3 | Implement Cloud-only and heuristic placement strategies | Baseline comparison |
| 4 | Implement the decision-engine interface and test one candidate model; add fallback | AI decision integrated or documented fallback |
| 5 | Add network variation and trust-based placement constraints | Networking/security scenarios |
| 6 | Run experiments, collect metrics and generate charts | Results and comparison |
| 7 | Finalize report, architecture diagram and demonstration | Presentation-ready project |

If API integration takes too long, preserve the simulation and baseline experiments. Do not let an unavailable external model prevent completion of the project.

## 9. Division of work

| Student 1 — Simulation and networking | Student 2 — AI and evaluation |
|---|---|
| Set up iFogSim2 | Investigate candidate decision-model APIs |
| Build fog/cloud topology | Design structured state and decision prompt |
| Configure link latency and bandwidth | Implement decision-engine adapter |
| Implement placement integration | Implement fallback policy |
| Model trust constraints | Collect and analyze AI decision results |
| Run simulation scenarios | Generate comparison charts |

Both students should integrate and validate the final system together.

## 10. Expected deliverables

1. An iFogSim2 simulation with multiple fog nodes and a cloud datacenter.
2. A Cloud-only baseline placement strategy.
3. A heuristic placement strategy.
4. An AI-assisted placement strategy, if a suitable decision API is available.
5. A trust/resource constraint mechanism.
6. Experimental results comparing latency, network usage, deadline satisfaction and resource utilization.
7. A technical report explaining the architecture, methodology, limitations and results.

## 11. Expected contribution and added value

The project's contribution is not the creation of a new Fog Computing simulator or a claim that an AI model is universally optimal.

It is the implementation and experimental evaluation of an AI-assisted task-offloading approach under realistic simulated resource, network and security constraints.

The experiments should answer:

- Does the decision model choose different destinations from the heuristic?
- Do its choices improve the measured performance?
- Under which network and workload conditions does it help or perform worse?
- Does the decision/API overhead outweigh the benefit?
- How do trust constraints affect available placement choices?

A negative result is still valuable if the experiments are fair and reproducible.

## 12. Scope boundaries

For the one-week version, do **not** attempt:
- Training a new large AI model.
- Full reinforcement learning.
- Federated learning.
- Kubernetes deployment.
- Real IoT hardware.
- A production-grade orchestration platform.
- Complex live network attack simulation.

Focus on a small, reproducible simulation and a fair comparison of placement strategies.

---

## Short project pitch

**AI-Fog: Intelligent Task Offloading in Fog Computing**

This project aims to design and evaluate an AI-assisted task-offloading strategy in a simulated Fog–Cloud environment using iFogSim2. A decision model analyzes task requirements, node resources, network conditions and security constraints to select an appropriate execution destination. Its performance is compared with conventional placement strategies using latency, network usage, deadline satisfaction and resource utilization.

**Central idea:** Use AI to make better decisions about where computation should happen in a distributed Fog Computing environment.
