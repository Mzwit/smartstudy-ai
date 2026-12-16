"""AI tasks with the safety rails: per-user cache, daily budget, strict output validation,
honest origin labels, citation checks, and a rule-based fallback that never leaves the
student with nothing."""
import hashlib
import json
import logging
import re
from datetime import date
from typing import Callable, TypeVar

from pydantic import BaseModel, ValidationError
from sqlalchemy.orm import Session

from ..config import Settings
from ..db import AiCache, TokenUsage, User
from . import rules
from .providers import AIProvider, ProviderError
from .schemas import (ExtractRequest, ExtractResult, GenerateRequest, GenerateResult, MarkRequest, MarkResult,
                      PaperRequest, PaperResult, TutorRequest, TutorResult)

log = logging.getLogger("smartstudy.ai")
T = TypeVar("T", bound=BaseModel)

BASE_RULES = (
    "You help a university student study from THEIR OWN course material. "
    "Use simple English. Never invent facts and present them as coming from the lecture. "
    "Reply with one JSON object only, matching the schema given."
)


def _norm(s: str) -> str:
    return re.sub(r"\s+", " ", s).strip().lower()


def _strip_fences(text: str) -> str:
    text = text.strip()
    m = re.match(r"^```(?:json)?\s*(.*?)\s*```$", text, re.S)
    return m.group(1) if m else text


class AIService:
    def __init__(self, provider: AIProvider | None, settings: Settings, db: Session, user: User):
        self.provider, self.s, self.db, self.user = provider, settings, db, user

    # ---- plumbing -------------------------------------------------------------------------

    def _cache_key(self, task: str, payload: BaseModel) -> str:
        raw = f"{task}|{self.provider.name if self.provider else 'rules'}|{payload.model_dump_json()}"
        return hashlib.sha256(raw.encode()).hexdigest()

    def _budget_left(self) -> int:
        row = self.db.get(TokenUsage, (self.user.id, date.today().isoformat()))
        return self.s.daily_token_budget - (row.tokens if row else 0)

    def _spend(self, tokens: int) -> None:
        key = (self.user.id, date.today().isoformat())
        row = self.db.get(TokenUsage, key)
        if row is None:
            row = TokenUsage(user_id=key[0], day=key[1], tokens=0)
            self.db.add(row)
        row.tokens += max(tokens, 0)
        self.db.commit()

    async def _run(self, task: str, payload: BaseModel, system: str, prompt: str, model: type[T],
                   check: Callable[[T], T], fallback: Callable[[], T]) -> T:
        if self.provider is None:
            return fallback()
        key = self._cache_key(task, payload)
        cached = self.db.get(AiCache, key)
        if cached is not None and cached.user_id == self.user.id:
            return model.model_validate_json(cached.result_json)
        estimate = (len(system) + len(prompt)) // 4 + 1500
        if estimate > self._budget_left():
            return self._with_notice(fallback(), "Daily AI limit reached, so these results come from simple rules. It resets tomorrow.")
        try:
            text, used = await self.provider.complete_json(system, prompt)
            self._spend(used or estimate)
            result = check(model.model_validate_json(_strip_fences(text)))
        except (ProviderError, ValidationError, json.JSONDecodeError, ValueError) as e:
            log.warning("AI task %s failed: %s", task, e)
            return self._with_notice(fallback(), "The AI service did not answer properly, so these results come from simple rules.")
        self.db.merge(AiCache(key=key, user_id=self.user.id, result_json=result.model_dump_json()))
        self.db.commit()
        return result

    @staticmethod
    def _with_notice(result: T, notice: str) -> T:
        if hasattr(result, "notice"):
            result.notice = notice
        return result

    # ---- tasks ----------------------------------------------------------------------------

    async def extract(self, req: ExtractRequest) -> ExtractResult:
        pages = {p.id: p for p in req.pages}
        system = BASE_RULES + (
            " From the lecture pages, extract: definitions, key concepts, formulas, algorithms, code examples, "
            "procedures, advantages/disadvantages and comparisons as short single-concept learning cards; likely exam "
            "questions; topics; and relationships between concepts. For every card give page_id of the page it came from. "
            "Prefer the lecturer's exact sentence as the answer. Highlight exam terms in key_terms (max 4). "
            "Types for questions: DEFINITION, SHORT_ANSWER, EXPLAIN, COMPARE, MULTIPLE_CHOICE, TRUE_FALSE, PROGRAMMING, "
            "CODE_DEBUGGING, CODE_COMPLETION, ALGORITHM_DESIGN, SQL_QUERY, NETWORK_CONFIGURATION, SCENARIO, MATHEMATICAL. "
            'Schema: {"cards":[{"kind","question","answer","key_terms":[],"example","page_id","topic"}],'
            '"questions":[{"type","text","marks","expected_answer","key_terms":[],"options":[],"correct_option","language","page_id"}],'
            '"topics":[{"name","page_id"}],"relationships":[{"source","target","relation"}],"summary"}'
        )
        prompt = f"Document: {req.document_name}\n\n" + "\n\n".join(f"[page_id={p.id} page={p.number}]\n{p.text}" for p in req.pages)

        def check(r: ExtractResult) -> ExtractResult:
            for c in r.cards:
                page = pages.get(c.page_id or "")
                if page is None:
                    c.page_id = None  # never keep a citation to a page we did not send
                # Lecture label only if the answer is really in the page; otherwise it is AI wording.
                c.origin = "LECTURE_MATERIAL" if page and _norm(c.answer) in _norm(page.text) else "AI_GENERATED"
            for q in r.questions:
                if q.page_id not in pages:
                    q.page_id = None
                q.origin = "AI_GENERATED"
                if q.options and (q.correct_option is None or not 0 <= q.correct_option < len(q.options)):
                    q.options, q.correct_option, q.type = [], None, "SHORT_ANSWER"
            r.provider = self.provider.name
            return r

        return await self._run("extract", req, system, prompt, ExtractResult, check, lambda: rules.extract(req.pages))

    async def parse_paper(self, req: PaperRequest) -> PaperResult:
        system = BASE_RULES + (
            " Split this past examination paper into questions and sub-questions exactly as printed. Do not rewrite or "
            "invent questions. For each: number, sub_label (a, b, a.i ...), text, marks, type (one of the 14 types), "
            "difficulty 1-5, programming language if any, multiple-choice options and correct_option if a marking guide "
            "gives it, page_number, topic, and guide_answer copied from the marking guide when provided. "
            'Schema: {"questions":[...],"year","session"}'
        )
        prompt = "PAPER:\n" + "\n\n".join(f"[page={p.number}]\n{p.text}" for p in req.pages)
        if req.guide_pages:
            prompt += "\n\nMARKING GUIDE:\n" + "\n\n".join(f"[page={p.number}]\n{p.text}" for p in req.guide_pages)
        paper_text = _norm(" ".join(p.text for p in req.pages))

        def check(r: PaperResult) -> PaperResult:
            # Keep only questions whose opening words really appear in the paper.
            kept = [q for q in r.questions if _norm(q.text)[:40] and _norm(q.text)[:40] in paper_text]
            if not kept:
                raise ValueError("AI questions do not match the paper")
            r.questions, r.provider = kept, self.provider.name
            return r

        return await self._run("paper", req, system, prompt, PaperResult, check,
                               lambda: rules.parse_paper(req.pages, req.guide_pages))

    async def mark(self, req: MarkRequest) -> MarkResult:
        if req.correct_option is not None:
            return rules.mark(req)  # exact; no AI needed
        system = BASE_RULES + (
            " Mark the student's answer like a fair university examiner using the marking guide when given. "
            "Award marks per rubric point, explain errors kindly, list misconceptions, give an improved answer and one "
            "similar practice question. For code: judge syntax and logic, use the run output if given. "
            'Schema: {"marks_awarded","marks_available","is_correct","feedback","rubric_points":[{"point","awarded","max"}],'
            '"misconceptions":[],"improved_answer","similar_question"}'
        )
        prompt = (f"QUESTION ({req.marks} marks, type {req.type}{', ' + req.language if req.language else ''}):\n{req.question}\n\n"
                  f"MARKING GUIDE:\n{req.expected_answer or '(none provided: mark on correctness)'}\n\n"
                  f"RUBRIC POINTS: {req.rubric or []}\n\nSTUDENT ANSWER:\n{req.answer}\n\n"
                  f"RUN OUTPUT:\n{req.run_output or '(not run)'}")

        def check(r: MarkResult) -> MarkResult:
            r.marks_available = req.marks
            r.marks_awarded = max(0.0, min(float(req.marks), r.marks_awarded))
            r.evaluator, r.provisional = f"ai:{self.provider.name}", False
            return r

        return await self._run("mark", req, system, prompt, MarkResult, check, lambda: rules.mark(req))

    async def tutor(self, req: TutorRequest) -> TutorResult:
        ids = {p.page_id for p in req.passages}
        style = {
            "simpler": "The student keeps struggling: explain again with a simpler everyday example, short sentences.",
            "test_me": "Ask the student 3 short questions on this, one at a time, starting with the first.",
            "five_minutes": "Teach the topic in a 5-minute lesson: key idea, example, common mistake, quick check question.",
            "example": "Give one clear worked example.",
            "why_wrong": "Explain why the student's answer was wrong and what the correct reasoning is.",
            "lesson": "You are teaching this part of a chapter ALOUD, as a warm, natural lecturer speaking to one student. "
                      "Use plain spoken English and short sentences. Explain each key term with an everyday example, connect "
                      "it to what was taught earlier in CONVERSATION, and do not repeat earlier parts. 150 to 300 words. "
                      "End with one short question that checks understanding.",
            "voice": "The student asked this question out loud during a spoken lesson. Answer aloud in natural spoken "
                     "English, in 2 to 6 sentences, then ask if they are ready to continue the lesson. If they answered "
                     "your check question, say kindly whether it is right and why.",
        }.get(req.mode, "Explain like to a beginner first, then add one level of detail.")
        spoken = req.mode in ("lesson", "voice")
        speech = (" The reply will be read out by a speech synthesiser: no markdown, no lists or bullet symbols, no "
                  "headings, no code blocks, no [p:...] markers inside the reply; put the page ids only in citations. "
                  "Say symbols in words.") if spoken else ""
        system = BASE_RULES + speech + (
            f" You are a patient tutor. {style} Base the answer on the PASSAGES from the student's notes and cite them "
            "inline as [p:<page_id>] using only the ids given. If you add anything not in the passages, put it in a "
            "final paragraph that starts with 'Beyond your notes:' and set supplementary true. If the passages do not "
            "cover the question, say so. Never claim the lecturer said something that is not in the passages. "
            'Schema: {"reply","citations":[page_id],"supplementary":bool,"follow_ups":[2-3 short questions]}'
        )
        prompt = "PASSAGES:\n" + "\n\n".join(f"[p:{p.page_id}] {p.document_name}, page {p.page_number}:\n{p.text}" for p in req.passages)
        prompt += "\n\nCONVERSATION:\n" + "\n".join(f"{t.role}: {t.text}" for t in req.history) + f"\nstudent: {req.message}"

        def check(r: TutorResult) -> TutorResult:
            r.citations = [c for c in dict.fromkeys(r.citations) if c in ids]
            r.reply = re.sub(r"\[p:([^\]]+)\]", lambda m: "" if spoken or m.group(1) not in ids else m.group(0), r.reply)
            if spoken:
                r.reply = re.sub(r"[*#`_>]+", "", r.reply).replace("Beyond your notes:", "Beyond your notes,").strip()
            r.supplementary = r.supplementary or "beyond your notes" in r.reply.lower()
            r.provider = self.provider.name
            return r

        return await self._run("tutor", req, system, prompt, TutorResult, check, lambda: rules.tutor(req))

    async def generate(self, req: GenerateRequest) -> GenerateResult:
        pages = {p.id for p in req.pages}
        system = BASE_RULES + (
            f" Write {req.count} new exam-style practice questions from these lecture pages, of types {req.types}"
            f"{' in ' + req.language if req.language else ''}. Each needs a model answer (expected_answer), marks, key_terms, "
            "page_id of the source page, and for MULTIPLE_CHOICE four options with correct_option. "
            'Schema: {"questions":[{"type","text","marks","expected_answer","key_terms":[],"options":[],"correct_option","language","page_id"}]}'
        )
        prompt = "\n\n".join(f"[page_id={p.id} page={p.number}]\n{p.text}" for p in req.pages)

        def check(r: GenerateResult) -> GenerateResult:
            for q in r.questions:
                q.origin = "AI_GENERATED"
                if q.page_id not in pages:
                    q.page_id = None
                if q.type in ("MULTIPLE_CHOICE", "TRUE_FALSE") and (q.correct_option is None or not 0 <= q.correct_option < len(q.options)):
                    q.type, q.options, q.correct_option = "SHORT_ANSWER", [], None
            r.questions, r.provider = r.questions[: req.count], self.provider.name
            return r

        def fallback() -> GenerateResult:
            qs = [q for q in rules.extract(req.pages).questions][: req.count]
            return GenerateResult(questions=qs, provider="rules",
                                  notice="AI is unavailable, so these are definition questions made from your notes." if qs else
                                  "AI is unavailable and no definitions were found to build questions from.")

        return await self._run("generate", req, system, prompt, GenerateResult, check, fallback)
