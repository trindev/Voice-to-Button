FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    HF_HOME=/models

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY tests ./tests
# Anchors pytest rootdir so `import app` resolves inside the container.
COPY conftest.py ./conftest.py
# Baked-in default registry; docker-compose bind-mounts the live file over it
# so edits on the host hot-reload without a rebuild.
COPY intents.yaml ./intents.yaml

EXPOSE 8000

# slim image has no curl -> probe with the Python stdlib. Healthy only when warm=true.
HEALTHCHECK --interval=10s --timeout=5s --start-period=120s --retries=3 \
  CMD python -c "import json,sys,urllib.request; d=json.load(urllib.request.urlopen('http://127.0.0.1:8000/v1/healthz', timeout=4)); sys.exit(0 if d.get('warm') is True else 1)"

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
