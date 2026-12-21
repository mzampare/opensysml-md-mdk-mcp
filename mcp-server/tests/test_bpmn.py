import unittest
from unittest.mock import AsyncMock, patch

from cameo_mcp import client, server


class BpmnClientTests(unittest.IsolatedAsyncioTestCase):
    async def test_capabilities_uses_version_checked_transport(self):
        with patch.object(client, "_request", AsyncMock(return_value={"available": False})) as request:
            self.assertEqual({"available": False}, await client.bpmn("capabilities"))
            request.assert_awaited_once_with("GET", "/bpmn/capabilities")

    async def test_mutations_default_to_preview(self):
        for operation in ("elements", "flows", "diagrams", "update"):
            with self.subTest(operation=operation):
                arguments = {"projectId": "project"}
                with patch.object(client, "_request", AsyncMock(return_value={})) as request:
                    await client.bpmn(operation, arguments)
                    request.assert_awaited_once_with(
                        "POST", "/bpmn/" + operation,
                        json_body={"projectId": "project", "dryRun": True, "allowWrite": False},
                        timeout=35,
                    )
                self.assertEqual({"projectId": "project"}, arguments)

    async def test_writes_require_both_explicit_flags_and_are_not_retried(self):
        for flags in ({"dryRun": False}, {"dryRun": False, "allowWrite": False},
                      {"dryRun": "false", "allowWrite": True},
                      {"dryRun": False, "allowWrite": "true"}):
            with patch.object(client, "_request", AsyncMock()) as request:
                with self.assertRaises(ValueError):
                    await client.bpmn("elements", flags)
                request.assert_not_awaited()
        with patch.object(client, "_request", AsyncMock(side_effect=TimeoutError)) as request:
            with self.assertRaises(TimeoutError):
                await client.bpmn("flows", {"dryRun": False, "allowWrite": True})
            self.assertEqual(1, request.await_count)

    async def test_read_shapes_and_route_allowlist(self):
        with patch.object(client, "_request", AsyncMock(return_value={})) as request:
            await client.bpmn("inspect", {"elementId": "task"})
            request.assert_awaited_once_with(
                "POST", "/bpmn/inspect", json_body={"elementId": "task"}, timeout=35)
        with self.assertRaises(ValueError):
            await client.bpmn("../macros/execute", {})


class BpmnToolTests(unittest.IsolatedAsyncioTestCase):
    async def test_all_tools_are_registered(self):
        for name in ("get_bpmn_capabilities", "query_bpmn_elements", "get_bpmn_element",
                     "create_bpmn_element", "update_bpmn_element", "create_bpmn_flow",
                     "create_bpmn_diagram"):
            self.assertIsNotNone(server.mcp._tool_manager.get_tool("cameo_" + name))

    async def test_element_creation_preserves_semantics_and_defaults(self):
        with patch.object(client, "bpmn", AsyncMock(return_value={"dryRun": True})) as call:
            result = await server.cameo_create_bpmn_element(
                "project", "CallActivity", "Invoke", "process",
                behavior_id="called", partition_ids=["lane"])
            self.assertEqual({"dryRun": True}, result)
            call.assert_awaited_once_with("elements", {
                "projectId": "project", "type": "CallActivity", "name": "Invoke",
                "ownerId": "process", "behaviorId": "called", "partitionIds": ["lane"],
                "dryRun": True, "allowWrite": False,
            })

    async def test_gateway_pool_and_boundary_parameters(self):
        for kwargs, field, value in (
            ({"gateway_direction": "Converging"}, "gatewayDirection", "Converging"),
            ({"process_id": "process"}, "processId", "process"),
            ({"attached_to_id": "task"}, "attachedToId", "task"),
            ({"event_type": "TimerBoundaryEvent"}, "eventType", "TimerBoundaryEvent"),
        ):
            with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
                await server.cameo_create_bpmn_element("p", "Task", "name", "owner", **kwargs)
                self.assertEqual(value, call.await_args.args[1][field])

    async def test_update_can_explicitly_clear_lane_membership(self):
        with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
            await server.cameo_update_bpmn_element(
                "project", "task", partition_ids=[], dry_run=False, allow_write=True)
            call.assert_awaited_once_with("update", {
                "projectId": "project", "elementId": "task", "partitionIds": [],
                "dryRun": False, "allowWrite": True,
            })

    async def test_query_and_inspection(self):
        with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
            await server.cameo_query_bpmn_elements("package", "Task", limit=20, offset=40)
            call.assert_awaited_once_with("query", {
                "rootId": "package", "type": "Task", "limit": 20, "offset": 40,
            })
        with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
            await server.cameo_get_bpmn_element("task")
            call.assert_awaited_once_with("inspect", {"elementId": "task"})

    async def test_flows_and_diagrams(self):
        with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
            await server.cameo_create_bpmn_flow("p", "SequenceFlow", "next", "proc", "a", "b")
            call.assert_awaited_once_with("flows", {
                "projectId": "p", "type": "SequenceFlow", "name": "next",
                "ownerId": "proc", "sourceId": "a", "targetId": "b",
                "dryRun": True, "allowWrite": False,
            })
        with patch.object(client, "bpmn", AsyncMock(return_value={})) as call:
            await server.cameo_create_bpmn_diagram("p", "BPMN Process Diagram", "View", "proc")
            call.assert_awaited_once_with("diagrams", {
                "projectId": "p", "type": "BPMN Process Diagram", "name": "View",
                "ownerId": "proc", "dryRun": True, "allowWrite": False,
            })

    async def test_schema_defaults_and_element_id_alias(self):
        tool = server.mcp._tool_manager.get_tool("cameo_create_bpmn_element")
        args = tool.fn_metadata.arg_model.model_validate({
            "project_id": "p", "type": "Task", "name": "Task", "owner_id": "proc"})
        self.assertTrue(args.dry_run)
        self.assertFalse(args.allow_write)
        tool = server.mcp._tool_manager.get_tool("cameo_get_bpmn_element")
        self.assertEqual("task", tool.fn_metadata.arg_model.model_validate({"elementId": "task"}).element_id)
