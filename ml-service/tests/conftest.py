import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), 'evals'))
os.environ.setdefault('ML_SERVICE_TOKEN', 'test-token')
os.environ.setdefault('TELEMETRY_LOG', '0')

import pytest  # noqa: E402

import telemetry  # noqa: E402


@pytest.fixture(autouse=True)
def fresh_metrics():
    telemetry.metrics.reset()
    yield
    telemetry.metrics.reset()
