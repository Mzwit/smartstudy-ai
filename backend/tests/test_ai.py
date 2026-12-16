import json

from .conftest import auth, register

PAGES = [
    {"id": "p1", "number": 1, "text": "Networking\nDHCP is a protocol that automatically assigns IP addresses to devices.\nIt is everywhere."},
    {"id": "p2", "number": 2, "text": "Polymorphism refers to objects of different classes responding to the same message."},
]

PAPER = [{"id": "x1", "number": 1, "text": "Final Examination November 2024\nQUESTION 1\n(a) Define DHCP. [2 marks]\n"
          "(b) Write a Python function that returns the square of a number. [5 marks]\nQUESTION 2\n"
          "Which of the following is a transport protocol? [1 mark]\nA. HTTP\nB. TCP\nC. HTML\nD. DNS"}]


def test_rules_extract_without_ai(client):
    t = register(client)
    r = client.post("/ai/extract", json={"document_name": "Lecture 1", "pages": PAGES}, headers=auth(t)).json()
    assert r["provider"] == "rules"
    terms = {c["question"]: c for c in r["cards"]}
    assert terms["What is DHCP?"]["page_id"] == "p1" and terms["What is DHCP?"]["origin"] == "LECTURE_MATERIAL"
    assert "What is Polymorphism?" in terms
    assert all(q["origin"] == "PRACTICE_FROM_NOTES" for q in r["questions"])


def test_rules_parse_paper(client):
    t = register(client)
    r = client.post("/ai/parse-paper", json={"pages": PAPER}, headers=auth(t)).json()
    keys = [(q["number"], q["sub_label"], q["type"], q["marks"]) for q in r["questions"]]
    assert keys == [("1", "a", "DEFINITION", 2), ("1", "b", "PROGRAMMING", 5), ("2", "", "MULTIPLE_CHOICE", 1)]
    assert r["year"] == 2024
    assert r["questions"][2]["options"] == ["HTTP", "TCP", "HTML", "DNS"]


def test_ai_extract_labels_honestly_and_drops_fake_citations(client, fake_ai):
    fake_ai.replies["extract"] = json.dumps({
        "cards": [
            {"kind": "DEFINITION", "question": "What is DHCP?", "answer": "DHCP is a protocol that automatically assigns IP addresses to devices.", "page_id": "p1"},
            {"kind": "CONCEPT", "question": "Why use DHCP?", "answer": "It saves admins from typing addresses by hand.", "page_id": "p1"},
            {"kind": "CONCEPT", "question": "Made up", "answer": "Something", "page_id": "p99"},
        ],
        "questions": [{"type": "MULTIPLE_CHOICE", "text": "Q?", "marks": 1, "expected_answer": "A", "options": ["A", "B"], "correct_option": 7}],
        "topics": [{"name": "Networking", "page_id": "p1"}],
    })
    t = register(client)
    r = client.post("/ai/extract", json={"document_name": "L1", "pages": PAGES}, headers=auth(t)).json()
    cards = {c["question"]: c for c in r["cards"]}
    assert cards["What is DHCP?"]["origin"] == "LECTURE_MATERIAL"     # verbatim from the page
    assert cards["Why use DHCP?"]["origin"] == "AI_GENERATED"         # AI wording is labelled
    assert cards["Made up"]["page_id"] is None                        # citation to unknown page removed
    q = r["questions"][0]
    assert q["origin"] == "AI_GENERATED" and q["type"] == "SHORT_ANSWER" and q["options"] == []  # bad MCQ repaired


def test_ai_results_are_cached(client, fake_ai):
    fake_ai.replies["extract"] = json.dumps({"cards": [], "questions": [], "topics": []})
    t = register(client)
    body = {"document_name": "L1", "pages": PAGES}
    client.post("/ai/extract", json=body, headers=auth(t))
    client.post("/ai/extract", json=body, headers=auth(t))
    assert fake_ai.calls == 1


def test_bad_ai_output_falls_back_to_rules_with_notice(client, fake_ai):
    fake_ai.replies["extract"] = "this is not json"
    t = register(client)
    r = client.post("/ai/extract", json={"document_name": "L1", "pages": PAGES}, headers=auth(t)).json()
    assert r["provider"] == "rules" and "simple rules" in r["notice"]


def test_budget_exhausted_uses_rules(client, fake_ai, monkeypatch):
    from app.config import get_settings
    monkeypatch.setattr(get_settings(), "daily_token_budget", 10)
    t = register(client)
    r = client.post("/ai/extract", json={"document_name": "L1", "pages": PAGES}, headers=auth(t)).json()
    assert fake_ai.calls == 0 and "Daily AI limit" in r["notice"]


def test_marking_is_clamped_and_choice_is_exact(client, fake_ai):
    fake_ai.replies["examiner"] = json.dumps({"marks_awarded": 99, "marks_available": 5, "is_correct": True, "feedback": "Great",
                                              "improved_answer": "x", "similar_question": "y"})
    t = register(client)
    r = client.post("/ai/mark", json={"question": "Define DHCP", "type": "DEFINITION", "marks": 2, "answer": "assigns IPs"}, headers=auth(t)).json()
    assert r["marks_awarded"] == 2 and r["marks_available"] == 2 and r["evaluator"] == "ai:fake"
    mc = client.post("/ai/mark", json={"question": "Q", "type": "MULTIPLE_CHOICE", "marks": 1, "selected_option": 1, "correct_option": 1}, headers=auth(t)).json()
    assert mc["is_correct"] and mc["provisional"] is False


def test_rules_marking_gives_partial_credit(client):
    t = register(client)
    r = client.post("/ai/mark", json={"question": "Define DHCP", "type": "DEFINITION", "marks": 4, "answer": "It gives devices an IP address",
                                      "expected_answer": "DHCP automatically assigns IP addresses to devices",
                                      "rubric": ["automatically", "IP address", "devices", "assigns"]}, headers=auth(t)).json()
    assert 0 < r["marks_awarded"] < 4 and r["provisional"] is True


def test_tutor_keeps_only_real_citations_and_flags_extra_content(client, fake_ai):
    fake_ai.replies["tutor"] = json.dumps({"reply": "Polymorphism means one call, many behaviours [p:p2] [p:p77]. Beyond your notes: think of a TV remote.",
                                           "citations": ["p2", "p77"], "supplementary": False, "follow_ups": ["Test me"]})
    t = register(client)
    passages = [{"page_id": "p2", "document_name": "Lecture 4", "page_number": 2, "text": PAGES[1]["text"]}]
    r = client.post("/ai/tutor", json={"message": "Explain polymorphism", "passages": passages, "mode": "simpler"}, headers=auth(t)).json()
    assert r["citations"] == ["p2"] and "[p:p77]" not in r["reply"] and r["supplementary"] is True


def test_tutor_without_ai_quotes_notes(client):
    t = register(client)
    passages = [{"page_id": "p2", "document_name": "Lecture 4", "page_number": 2, "text": PAGES[1]["text"]}]
    r = client.post("/ai/tutor", json={"message": "polymorphism?", "passages": passages}, headers=auth(t)).json()
    assert r["citations"] == ["p2"] and "page 2" in r["reply"] and r["supplementary"] is False


def test_paper_parse_rejects_invented_questions(client, fake_ai):
    fake_ai.replies["past examination"] = json.dumps({"questions": [{"number": "9", "text": "Invent a question that is not there", "type": "EXPLAIN"}]})
    t = register(client)
    r = client.post("/ai/parse-paper", json={"pages": PAPER}, headers=auth(t)).json()
    assert r["provider"] == "rules" and len(r["questions"]) == 3


def test_generate_labels_ai_questions(client, fake_ai):
    fake_ai.replies["practice questions"] = json.dumps({"questions": [
        {"type": "EXPLAIN", "text": "Explain DHCP.", "marks": 4, "expected_answer": "...", "page_id": "p1"},
        {"type": "EXPLAIN", "text": "Extra", "marks": 4, "expected_answer": "...", "page_id": "p1"}]})
    t = register(client)
    r = client.post("/ai/generate-questions", json={"pages": PAGES, "types": ["EXPLAIN"], "count": 1}, headers=auth(t)).json()
    assert len(r["questions"]) == 1 and r["questions"][0]["origin"] == "AI_GENERATED"


def test_oversized_input_is_refused(client):
    t = register(client)
    big = [{"id": "p", "number": 1, "text": "x" * 20_001}]
    assert client.post("/ai/extract", json={"document_name": "L", "pages": big}, headers=auth(t)).status_code == 422



def test_spoken_lesson_has_no_markers(client, fake_ai):
    fake_ai.replies["ALOUD"] = json.dumps({"reply": "**Sockets** are like phone lines [p:p2]. # Quick check: what is a port?",
                                           "citations": ["p2", "nope"], "supplementary": False, "follow_ups": []})
    t = register(client)
    passages = [{"page_id": "p2", "document_name": "Lecture 4", "page_number": 2, "text": PAGES[1]["text"]}]
    r = client.post("/ai/tutor", json={"message": "Teach part 1", "passages": passages, "mode": "lesson"}, headers=auth(t)).json()
    assert "[p:" not in r["reply"] and "*" not in r["reply"] and "#" not in r["reply"]
    assert r["citations"] == ["p2"] and r["reply"].startswith("Sockets are like phone lines")
