FROM python:3.12-slim
ARG PIP_INDEX=https://pypi.org/simple
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -i "$PIP_INDEX" -r requirements.txt
COPY *.py ./
COPY data ./data
USER nobody
CMD ["gunicorn", "app:app"]
