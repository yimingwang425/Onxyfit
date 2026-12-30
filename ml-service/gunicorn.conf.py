"""Read by `gunicorn app:app` on its own. Requests here mostly wait for the model, up to a minute, so they need threads, not processes."""
import os

bind = f"0.0.0.0:{os.environ.get('PORT', '5000')}"
workers = 1  # one process keeps /internal/metrics whole
threads = 16
timeout = 150
