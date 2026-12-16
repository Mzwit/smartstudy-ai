"""Request and response shapes for the AI endpoints. Sizes are capped to control cost and abuse."""
from typing import Literal

from pydantic import BaseModel, Field

QuestionTypeName = Literal[
    "DEFINITION", "SHORT_ANSWER", "EXPLAIN", "COMPARE", "MULTIPLE_CHOICE", "TRUE_FALSE", "PROGRAMMING", "CODE_DEBUGGING",
    "CODE_COMPLETION", "ALGORITHM_DESIGN", "SQL_QUERY", "NETWORK_CONFIGURATION", "SCENARIO", "MATHEMATICAL"]
CardKindName = Literal["DEFINITION", "CONCEPT", "FORMULA", "ALGORITHM", "CODE_EXAMPLE", "COMPARISON", "PROCEDURE", "ADVANTAGES"]
OriginName = Literal["LECTURE_MATERIAL", "AI_GENERATED", "PRACTICE_FROM_NOTES", "PAST_PAPER"]


class Page(BaseModel):
    id: str = Field(max_length=120)
    number: int = Field(ge=1, le=5000)
    text: str = Field(max_length=20_000)


class ExtractRequest(BaseModel):
    document_name: str = Field(max_length=255)
    pages: list[Page] = Field(min_length=1, max_length=300)


class Card(BaseModel):
    kind: CardKindName
    question: str
    answer: str
    key_terms: list[str] = []
    example: str | None = None
    page_id: str | None = None
    topic: str | None = None
    # LECTURE_MATERIAL only when the answer appears word for word in the cited page (checked on the server).
    origin: OriginName = "AI_GENERATED"


class GeneratedQuestion(BaseModel):
    type: QuestionTypeName
    text: str
    marks: int = Field(ge=1, le=50)
    expected_answer: str
    key_terms: list[str] = []
    options: list[str] = []
    correct_option: int | None = None
    language: str | None = None
    page_id: str | None = None
    origin: OriginName = "AI_GENERATED"


class Topic(BaseModel):
    name: str
    page_id: str | None = None


class Relationship(BaseModel):
    source: str
    target: str
    relation: str


class ExtractResult(BaseModel):
    cards: list[Card] = []
    questions: list[GeneratedQuestion] = []
    topics: list[Topic] = []
    relationships: list[Relationship] = []
    summary: str | None = None
    provider: str = ""
    notice: str | None = None


class PaperRequest(BaseModel):
    pages: list[Page] = Field(min_length=1, max_length=80)
    guide_pages: list[Page] | None = Field(default=None, max_length=80)


class PaperQuestion(BaseModel):
    number: str
    sub_label: str = ""
    text: str
    marks: int | None = None
    type: QuestionTypeName
    difficulty: int = Field(default=3, ge=1, le=5)
    language: str | None = None
    options: list[str] = []
    correct_option: int | None = None
    page_number: int | None = None
    topic: str | None = None
    guide_answer: str | None = None


class PaperResult(BaseModel):
    questions: list[PaperQuestion]
    year: int | None = None
    session: str | None = None
    provider: str = ""
    notice: str | None = None


class MarkRequest(BaseModel):
    question: str = Field(max_length=6_000)
    type: QuestionTypeName
    marks: int = Field(ge=1, le=50)
    answer: str = Field(default="", max_length=20_000)
    expected_answer: str | None = Field(default=None, max_length=20_000)
    rubric: list[str] | None = None
    language: str | None = None
    selected_option: int | None = None
    correct_option: int | None = None
    run_output: str | None = Field(default=None, max_length=10_000)


class RubricPoint(BaseModel):
    point: str
    awarded: float
    max: float


class MarkResult(BaseModel):
    marks_awarded: float
    marks_available: int
    is_correct: bool
    feedback: str
    rubric_points: list[RubricPoint] = []
    misconceptions: list[str] = []
    improved_answer: str | None = None
    similar_question: str | None = None
    evaluator: str = ""
    provisional: bool = False


class Passage(BaseModel):
    page_id: str
    document_name: str
    page_number: int
    text: str = Field(max_length=4_000)


class Turn(BaseModel):
    role: Literal["student", "tutor"]
    text: str = Field(max_length=4_000)


class TutorRequest(BaseModel):
    message: str = Field(min_length=1, max_length=2_000)
    passages: list[Passage] = Field(default=[], max_length=8)
    mode: Literal["normal", "simpler", "test_me", "five_minutes", "example", "why_wrong", "lesson", "voice"] = "normal"
    history: list[Turn] = Field(default=[], max_length=10)


class TutorResult(BaseModel):
    reply: str
    citations: list[str] = []
    # True when the reply adds explanation that is not in the student's notes.
    supplementary: bool = False
    follow_ups: list[str] = []
    provider: str = ""
    notice: str | None = None


class GenerateRequest(BaseModel):
    pages: list[Page] = Field(min_length=1, max_length=40)
    types: list[QuestionTypeName] = Field(min_length=1)
    count: int = Field(ge=1, le=20)
    language: str | None = None


class GenerateResult(BaseModel):
    questions: list[GeneratedQuestion]
    provider: str = ""
    notice: str | None = None
