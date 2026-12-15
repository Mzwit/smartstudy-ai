from fastapi import APIRouter, Depends, Request
from sqlalchemy.orm import Session

from ..ai.schemas import (ExtractRequest, ExtractResult, GenerateRequest, GenerateResult, MarkRequest, MarkResult,
                          PaperRequest, PaperResult, TutorRequest, TutorResult)
from ..ai.service import AIService
from ..config import get_settings
from ..db import User, get_db
from ..ratelimit import limit_ai

router = APIRouter(prefix="/ai", tags=["ai"])


def service(request: Request, user: User = Depends(limit_ai), db: Session = Depends(get_db)) -> AIService:
    return AIService(request.app.state.ai_provider, get_settings(), db, user)


@router.post("/extract", response_model=ExtractResult, summary="Cards, questions and topics from lecture pages")
async def extract(body: ExtractRequest, svc: AIService = Depends(service)):
    return await svc.extract(body)


@router.post("/parse-paper", response_model=PaperResult, summary="Questions from a past paper, with marking guide answers")
async def parse_paper(body: PaperRequest, svc: AIService = Depends(service)):
    return await svc.parse_paper(body)


@router.post("/mark", response_model=MarkResult, summary="Mark an answer against the marking guide")
async def mark(body: MarkRequest, svc: AIService = Depends(service)):
    return await svc.mark(body)


@router.post("/tutor", response_model=TutorResult, summary="Tutor reply grounded in passages from the student's notes")
async def tutor(body: TutorRequest, svc: AIService = Depends(service)):
    return await svc.tutor(body)


@router.post("/generate-questions", response_model=GenerateResult, summary="Labelled AI practice questions")
async def generate(body: GenerateRequest, svc: AIService = Depends(service)):
    return await svc.generate(body)


@router.get("/status", summary="Which provider is active (so the app can show cost notices)")
async def status(request: Request):
    p = request.app.state.ai_provider
    return {"provider": p.name if p else "rules", "ai_enabled": p is not None}
