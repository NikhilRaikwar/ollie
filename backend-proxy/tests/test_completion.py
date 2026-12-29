from app.main import NextAction, PlannedAction, PlanRequest, finalize_plan


def result(history):
    plan = PlannedAction(action=NextAction.DONE, spoken_reply="Done", reasoning_short="model", answer_only=True)
    return finalize_plan(plan, PlanRequest(goal="find my document", step_history=history))


def test_model_and_partial_steps_cannot_declare_success():
    for history in [[], [{"action": "open_app", "verified": True}], [{"goal_met": True}], [None]]:
        assert result(history).action == NextAction.NEEDS_USER
    assert result([{"verified": True, "goal_met": True}]).action == NextAction.DONE
