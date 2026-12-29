import pytest
from app.main import NextAction, _file_search_query, _file_search_next_action, _file_search_result_action


@pytest.mark.parametrize("lang,label,goal", [
    ("mr-IN", "शोधा", "आधार शोधा"),
    ("kn-IN", "ಹುಡುಕಿ", "ಆಧಾರ್ ಹುಡುಕಿ"),
    ("ml-IN", "തിരയുക", "ആധാർ തിരയുക"),
])
def test_localized_file_search(lang, label, goal):
    query = _file_search_query(goal)
    assert query == "Aadhaar"
    for editable in (False, True):
        node = {"id": "1", "contentDescription": label, "editable": editable, "clickable": True}
        step = _file_search_next_action(goal, query, [node], lang, "natural")
        assert step.action == (NextAction.TYPE if editable else NextAction.TAP)
        assert step.submit_search == editable


def test_file_search_never_guesses_duplicate():
    docs = [{"id": str(i), "text": f"Aadhaar{i}.pdf", "clickable": True} for i in range(2)]
    assert _file_search_result_action("Aadhaar", docs, "en-IN", "natural", []) is None


def test_filename_is_bound_to_the_visible_child_not_its_unlabelled_parent():
    nodes = [dict(id="row", clickable=True),
             dict(id="title", text="Aadhaar.pdf", contentDescription="PDF document", parent_id="row")]
    result = _file_search_result_action("Aadhaar", nodes, "en-IN", "natural", [])
    assert (result.target_node_id, result.target_text) == ("title", "Aadhaar.pdf")
    field = _file_search_next_action("Find Aadhaar", "Aadhaar", [dict(id="e", resource_id="search_box", editable=True)], "en-IN", "natural")
    assert field.target_text == "search_box"
