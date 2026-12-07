"""路由汇总。"""

from fastapi import APIRouter

from app.api.routes import agent, chat, documents, health, rag, triage

api_router = APIRouter()
api_router.include_router(health.router)
api_router.include_router(documents.router)
api_router.include_router(rag.router)
api_router.include_router(chat.router)
api_router.include_router(triage.router)
api_router.include_router(agent.router)
