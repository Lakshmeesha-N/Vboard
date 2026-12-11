FROM python:3.14-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PORT=10000

WORKDIR /app

COPY Vboard_backend/pyproject.toml ./
COPY Vboard_backend/alembic.ini ./
COPY Vboard_backend/alembic ./alembic
COPY Vboard_backend/app ./app
COPY Vboard_backend/app/prompts/*.md ./app/prompts/
COPY Vboard_backend/scripts ./scripts

RUN pip install --no-cache-dir --upgrade pip \
    && pip install --no-cache-dir .

EXPOSE 10000

CMD alembic upgrade head && uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-10000}
