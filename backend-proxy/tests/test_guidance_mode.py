from app.main import _safe_plan, NextAction, PlanRequest
from app.goal_planner import GoalRequest


def test_explicit_guide_mode_even_without_teaching_phrase():
    data = dict(goal="Open YouTube", guide_mode=True)
    assert GoalRequest(**data).guide_mode
    request = PlanRequest(**data)
    response = '{"action":"open_app","target_text":"YouTube","spoken_reply":"Open","reasoning_short":"app"}'
    nodes = [dict(id="n3", text="YouTube", clickable=True)]
    step = _safe_plan(response, request.goal, "launcher", ui_nodes=nodes, guide_mode=request.guide_mode)
    assert step.action == NextAction.TAP and step.target_node_id == "n3"
    missing = _safe_plan(response, request.goal, "launcher", ui_nodes=[], guide_mode=True)
    assert missing.action == NextAction.NEEDS_USER
