from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from app import config, db
from app.routers.api import router as api_router
from app.services.course_loader import registry


@asynccontextmanager
async def lifespan(_app: FastAPI):
    config.ensure_default_courses()
    db.init_db()
    registry.reload()
    yield


app = FastAPI(title="StudyFlow WebUI Quiz System", version="1.0.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(api_router)

if config.STATIC_DIR.is_dir():
    app.mount("/static", StaticFiles(directory=str(config.STATIC_DIR)), name="static")


@app.get("/")
def serve_index():
    index_path = config.STATIC_DIR / "index.html"
    if index_path.is_file():
        return FileResponse(index_path)
    return JSONResponse({"status": "running", "message": "Frontend index.html not found"})


@app.get("/knowledge.html")
def serve_knowledge_page():
    kp_path = config.STATIC_DIR / "knowledge.html"
    if kp_path.is_file():
        return FileResponse(kp_path)
    return JSONResponse({"status": "running", "message": "knowledge.html not found"}, status_code=404)
