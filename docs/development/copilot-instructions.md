# Custom Agent Workspace Instructions

## 1. Domain Architecture & Context
- The system interacts with a backend **BPMN 2.0 Model Engine**.
- The workflows are stored as standard XML files (`.bpmn`).
- Always pay close attention to element types like `bpmn:startEvent`, `bpmn:userTask`, `bpmn:serviceTask`, and `bpmn:sequenceFlow`.

## 2. Available MCP Server Capabilities
We have a dedicated MCP server connected to this workspace. You should rely heavily on it. Here is what it can do:
- **Model Retrieval:** It can read, parse, and return the structural JSON/XML tree of any active BPMN file.
- **Validation:** It can validate the model against BPMN 2.0 specs (e.g., checking for dangling sequences or missing start/end events).
- **Modifications:** It exposes tools to programmatically add, update, or delete tasks, gateways, and flows without manual XML editing.
- **[Add any other explicit capabilities here, e.g., "Simulate token execution" or "Deploy to engine"]**

## 3. Tool Execution Strategy
- **Read Before Writing:** Before proposing any changes to a business process, always use the MCP server tools to inspect the current state and node IDs. Do not guess XML node IDs.
- **Chain of Command:** When asked to "fix" or "optimize" a process, first run the validation tools via MCP, interpret the errors, and then apply the structural tools to fix them.
- **Be Concise:** Trust the data returned by the MCP tools over your generic training data regarding our specific project architecture.
