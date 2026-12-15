"""Deterministic extraction and marking used when no AI provider is configured, the daily AI
budget is spent, or the AI returns something unusable. Mirrors the app's on-device rules."""
import re

from .schemas import (Card, ExtractResult, GeneratedQuestion, MarkRequest, MarkResult, Page, PaperQuestion,
                      PaperResult, RubricPoint, Topic, TutorRequest, TutorResult)

STOP = set("""the a an and or of to in on for is are was were be it its this that with as by at from what which how why
when who do does can me my i you your explain tell about please give between used use also other each more than
such their they them only some many very into been being has have""".split())
PRONOUNS = {"it", "this", "that", "they", "there", "he", "she", "we", "you", "these", "those", "which", "what", "i"}

IS_A = re.compile(r"^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(?:is|are)\s+((?:an?|the|one|any|used|when|how|where)\b.{8,300})$")
REFERS = re.compile(r"^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(?:refers to|means|is defined as|can be defined as|is known as)\s+(.{8,300})$", re.I)
COLON = re.compile(r"^(?:[-•*]\s*)?([A-Z][\w\-/() ]{1,40}?)\s*(?::|\s[–—-]\s)\s*(.{15,300})$")
BULLET = re.compile(r"^\s*(?:[-•*▪●]|\d+[.)])\s+(.+)$")


def words(text: str) -> list[str]:
    return [w for w in re.sub(r"[^a-z0-9+#\s]", " ", text.lower()).split() if len(w) > 2 and w not in STOP]


def stem(w: str) -> str:
    if len(w) > 5 and w.endswith("ing"):
        return w[:-3]
    if len(w) > 4 and re.search(r"(s|x|z|ch|sh)es$", w):
        return w[:-2]
    if len(w) > 3 and w.endswith("s") and not w.endswith("ss"):
        return w[:-1]
    if len(w) > 4 and w.endswith("ed"):
        return w[:-2]
    return w


def key_terms(definition: str, term: str) -> list[str]:
    tw = set(term.lower().split())
    cands = sorted({w for w in words(definition) if len(w) >= 5 and w not in tw}, key=len, reverse=True)
    return cands[:3]


def definition_in(sentence: str) -> tuple[str, str] | None:
    s = sentence.strip()
    m = REFERS.match(s) or IS_A.match(s)
    if m:
        term = m.group(1).strip()
        if _good_term(term):
            return term, s if s[-1] in ".!?" else s + "."
        return None
    c = COLON.match(s)
    if c and _good_term(c.group(1).strip()) and len(c.group(2).split()) >= 4:
        return c.group(1).strip(), f"{c.group(1).strip()}: {c.group(2).strip()}"
    return None


def _good_term(term: str) -> bool:
    ws = term.split()
    return 1 <= len(ws) <= 6 and ws[0].lower() not in PRONOUNS and sum(ch.isdigit() for ch in term) <= 2


def _sentences(text: str) -> list[str]:
    out = []
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        b = BULLET.match(line)
        body = b.group(1) if b else line
        out += [p.strip() for p in re.split(r"(?<=[.!?])\s+(?=[A-Z])", body) if len(p.strip()) >= 8]
    return out


def extract(pages: list[Page]) -> ExtractResult:
    seen: set[str] = set()
    cards, questions, topics = [], [], []
    for p in pages:
        first = next((l.strip() for l in p.text.splitlines() if l.strip()), "")
        if 3 <= len(first) <= 60 and not first.endswith(".") and len(first.split()) <= 8:
            topics.append(Topic(name=first.rstrip(":"), page_id=p.id))
        for s in _sentences(p.text):
            d = definition_in(s)
            if not d or d[0].lower() in seen:
                continue
            term, definition = d
            seen.add(term.lower())
            kt = key_terms(definition, term)
            cards.append(Card(kind="DEFINITION", question=f"What is {term}?", answer=definition, key_terms=kt,
                              page_id=p.id, origin="LECTURE_MATERIAL", topic=topics[-1].name if topics else None))
            questions.append(GeneratedQuestion(type="DEFINITION", text=f"Define {term}.", marks=2, expected_answer=definition,
                                               key_terms=kt, page_id=p.id, origin="PRACTICE_FROM_NOTES"))
    return ExtractResult(cards=cards, questions=questions, topics=topics, provider="rules")


QUESTION_HEAD = re.compile(r"^(?:QUESTION|Question)\s+(\d{1,2})\b[.:)]?\s*(.*)$")
NUMBERED = re.compile(r"^(\d{1,2})[.)]\s+([A-Z].{10,})$")
SUB = re.compile(r"^(?:\(([a-h])\)|([a-h])[.)]\s)\s*(.*)$")
MARKS = re.compile(r"[\[(]\s*(\d{1,3})\s*(?:marks?|mks?|pts?)?\s*[\])]|\b(\d{1,3})\s*marks?\b", re.I)
OPTION = re.compile(r"^\(?([A-Da-d])[.)]\s+(.{1,200})$")


def classify(text: str, options: list[str]) -> str:
    t = text.lower()

    def has(*w: str) -> bool:
        return any(x in t for x in w)

    if has("true or false", "true/false"):
        return "TRUE_FALSE"
    if len(options) >= 3 or has("which of the following"):
        return "MULTIPLE_CHOICE"
    if has("debug", "find the error", "identify the error", "identify the bug", "correct the following code"):
        return "CODE_DEBUGGING"
    if has("complete the following code", "complete the code", "fill in the missing"):
        return "CODE_COMPLETION"
    if has("sql", "query to", "write a query"):
        return "SQL_QUERY"
    if re.search(r"\bwrite (?:an? )?(?:[\w+#]+ ){0,2}(?:program|function|method|class|code|script)\b", t) or has("program that", "implement a"):
        return "PROGRAMMING"
    if has("algorithm", "pseudocode", "flowchart"):
        return "ALGORITHM_DESIGN"
    if has("subnet", "configure", "ip address", "vlan", "router"):
        return "NETWORK_CONFIGURATION"
    if has("calculate", "compute", "solve", "how many"):
        return "MATHEMATICAL"
    if has("compare", "differentiate", "distinguish", "difference between", "contrast"):
        return "COMPARE"
    if has("scenario", "case study", "you are a") or (has("company", "organisation", "business", "client") and has("wants", "needs", "plans to")):
        return "SCENARIO"
    if has("define", "what is meant by", "what is a ", "what is an "):
        return "DEFINITION"
    if has("explain", "describe", "discuss", "why ", "how does"):
        return "EXPLAIN"
    return "SHORT_ANSWER"


LANGS = {"C++": ["c++", "cout", "#include"], "Java": ["java", "system.out"], "Python": ["python", "def ", "print("],
         "JavaScript": ["javascript", "console.log"], "SQL": ["sql", "select "], "Kotlin": ["kotlin", "fun "]}


def language_of(text: str) -> str | None:
    t = text.lower()
    best = max(LANGS.items(), key=lambda kv: sum(s in t for s in kv[1]))
    return best[0] if any(s in t for s in best[1]) else None


def _difficulty(marks: int | None) -> int:
    if marks is None:
        return 3
    return 1 if marks <= 2 else 2 if marks <= 5 else 3 if marks <= 10 else 4 if marks <= 15 else 5


def parse_questions(pages: list[Page]) -> list[PaperQuestion]:
    blocks: list[dict] = []
    number = None
    for p in pages:
        for raw in p.text.splitlines():
            line = raw.strip()
            if not line:
                continue
            head = QUESTION_HEAD.match(line) or NUMBERED.match(line)
            sub = SUB.match(line)
            if head:
                number = head.group(1)
                blocks.append({"n": number, "s": "", "t": [head.group(2)], "p": p.number})
            elif number and sub and not ("which of the following" in " ".join(blocks[-1]["t"]).lower()):
                blocks.append({"n": number, "s": (sub.group(1) or sub.group(2)).lower(), "t": [sub.group(3)], "p": p.number})
            elif blocks:
                blocks[-1]["t"].append(line)
    out = []
    for b in blocks:
        full = "\n".join(b["t"]).strip()
        siblings = [x for x in blocks if x["n"] == b["n"]]
        if b["s"] == "" and len(siblings) > 1 and not MARKS.search(full):
            continue
        found = list(MARKS.finditer(full))
        marks = int(found[-1].group(1) or found[-1].group(2)) if found else None
        options = [m.group(2) for m in (OPTION.match(l.strip()) for l in full.splitlines()) if m]
        text = "\n".join(l for l in MARKS.sub("", full).splitlines() if not OPTION.match(l.strip())).strip() or MARKS.sub("", full).strip()
        out.append(PaperQuestion(number=b["n"], sub_label=b["s"], text=text, marks=marks, type=classify(full, options),
                                 difficulty=_difficulty(marks), language=language_of(full),
                                 options=options if len(options) >= 2 else [], page_number=b["p"]))
    return out


def parse_paper(pages: list[Page], guide_pages: list[Page] | None) -> PaperResult:
    qs = parse_questions(pages)
    if guide_pages:
        guide = {f"{g.number}{g.sub_label}": g.text for g in parse_questions(guide_pages)}
        whole = {}
        for g in parse_questions(guide_pages):
            whole.setdefault(g.number, []).append(g.text)
        for q in qs:
            q.guide_answer = guide.get(f"{q.number}{q.sub_label}") or (
                "\n".join(whole[q.number]) if not q.sub_label and q.number in whole else None)
    head = "\n".join(p.text for p in pages)[:1500]
    year = re.search(r"\b(19[89]\d|20[0-4]\d)\b", head)
    return PaperResult(questions=qs, year=int(year.group(1)) if year else None, provider="rules")


def mark(req: MarkRequest) -> MarkResult:
    if req.correct_option is not None:
        right = req.selected_option == req.correct_option
        return MarkResult(marks_awarded=req.marks if right else 0, marks_available=req.marks, is_correct=right,
                          feedback="Correct." if right else "Not quite.", evaluator="rules", provisional=False)
    terms = req.rubric or key_terms(req.expected_answer or "", "") or words(req.expected_answer or "")[:6]
    aw = {stem(w) for w in words(req.answer)}
    hit = [t for t in terms if (t.lower() in req.answer.lower()) if " " in t] + \
          [t for t in terms if " " not in t and stem(t.lower()) in aw]
    hit = list(dict.fromkeys(hit))
    cov = len(hit) / len(terms) if terms else 0.0
    awarded = round(cov * req.marks * 2) / 2
    per = req.marks / len(terms) if terms else 0
    return MarkResult(
        marks_awarded=awarded, marks_available=req.marks, is_correct=cov >= 0.6,
        feedback="Covers the key points." if cov >= 0.8 else "Partly there." if cov >= 0.4 else "Misses the main points.",
        rubric_points=[RubricPoint(point=t, awarded=round(per, 2) if t in hit else 0, max=round(per, 2)) for t in terms],
        misconceptions=[], improved_answer=req.expected_answer, evaluator="rules", provisional=True)


def tutor(req: TutorRequest) -> TutorResult:
    if not req.passages:
        return TutorResult(reply="I could not find this in your notes. Upload the lecture that covers it, or rephrase the question.",
                           citations=[], supplementary=False, provider="rules")
    top = req.passages[:3]
    body = "\n\n".join(f"From {p.document_name}, page {p.page_number} [p:{p.page_id}]:\n{p.text.strip()[:600]}" for p in top)
    return TutorResult(reply="Here is what your notes say (AI is offline, so this is the closest passage, not an explanation):\n\n" + body,
                       citations=[p.page_id for p in top], supplementary=False, provider="rules")
