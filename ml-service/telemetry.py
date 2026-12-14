"""
Telemetry for the LLM-facing parts of the meal service.

Two kinds of record are kept:

  gen_ai.call        one per request to the model provider: latency, tokens, cost, outcome.
                     Attribute names follow the OpenTelemetry GenAI semantic conventions, so the
                     log lines can be shipped to any OTel-compatible backend unchanged.
  ai.generation      one per user-facing task (a week of meals, a replacement meal, classifying
                     an assistant message): how many attempts it took, which checks rejected an
                     answer and why, and how it ended. This is where product quality shows up:
                     a model call can succeed while the answer it gives is unusable.

Each record is written to stdout as one JSON line, and rolled up in memory for /internal/metrics.

Deliberately never recorded: prompts, model answers and anything the user typed. Allergies,
food dislikes and assistant messages are personal, so the logs carry counts and reason codes
only. The trace id ties a record to the backend request that caused it.
"""
import contextlib
import contextvars
import json
import os
import re
import statistics
import sys
import threading
import time
import uuid
from collections import Counter, defaultdict, deque

_TRACE_ID_FORMAT = re.compile(r'^[A-Za-z0-9-]{8,64}$')

trace_id_var = contextvars.ContextVar('trace_id', default=None)
_generation_var = contextvars.ContextVar('generation', default=None)

# Prices in US dollars per million tokens. Providers change them, so they are configuration, not
# code; when they are not set, cost is reported as unknown rather than guessed.
def _price(name):
    try:
        value = float(os.environ.get(name, ''))
        return value if value >= 0 else None
    except ValueError:
        return None


PRICE_INPUT_PER_MTOK = _price('LLM_PRICE_INPUT_PER_MTOK')
PRICE_OUTPUT_PER_MTOK = _price('LLM_PRICE_OUTPUT_PER_MTOK')
# Input tokens served from the provider's prompt cache are usually far cheaper. Unset: they are
# priced as ordinary input, which overstates the cost rather than understating it.
PRICE_CACHED_INPUT_PER_MTOK = _price('LLM_PRICE_CACHED_INPUT_PER_MTOK')

# Records kept in memory per task for percentiles; counters cover the whole process lifetime.
WINDOW = 500

# Set TELEMETRY_LOG=0 to keep the JSON lines out of stdout (the in-memory metrics still work).
LOG_ENABLED = os.environ.get('TELEMETRY_LOG', '1') != '0'


def new_trace_id():
    return uuid.uuid4().hex


def clean_trace_id(value):
    """A trace id passed in by the caller, if it is safe to log; otherwise None."""
    return value if isinstance(value, str) and _TRACE_ID_FORMAT.match(value) else None


def current_trace_id():
    return trace_id_var.get()


def cost_usd(input_tokens, output_tokens, cached_input_tokens=0):
    if PRICE_INPUT_PER_MTOK is None or PRICE_OUTPUT_PER_MTOK is None:
        return None
    if input_tokens is None or output_tokens is None:
        return None
    cached = min(cached_input_tokens or 0, input_tokens)
    cached_price = PRICE_INPUT_PER_MTOK if PRICE_CACHED_INPUT_PER_MTOK is None else PRICE_CACHED_INPUT_PER_MTOK
    return ((input_tokens - cached) * PRICE_INPUT_PER_MTOK + cached * cached_price + output_tokens * PRICE_OUTPUT_PER_MTOK) / 1_000_000


def cached_tokens(usage):
    """Input tokens served from the prompt cache: OpenAI's field, or DeepSeek's own."""
    details = usage.get('prompt_tokens_details')
    if isinstance(details, dict) and isinstance(details.get('cached_tokens'), int):
        return details['cached_tokens']
    value = usage.get('prompt_cache_hit_tokens')
    return value if isinstance(value, int) else None


def _emit(record):
    if LOG_ENABLED:
        print(json.dumps(record, ensure_ascii=False, separators=(',', ':')), file=sys.stdout, flush=True)


def _percentile(values, q):
    if not values:
        return None
    ordered = sorted(values)
    index = min(len(ordered) - 1, max(0, round(q * (len(ordered) - 1))))
    return ordered[index]


class _Metrics:
    """Thread-safe roll-up of the records, for /internal/metrics."""

    def __init__(self):
        self._lock = threading.Lock()
        self.reset()

    def reset(self):
        with getattr(self, '_lock', threading.Lock()):
            self.started_at = time.time()
            self.calls = defaultdict(lambda: deque(maxlen=WINDOW))
            self.call_outcomes = defaultdict(Counter)
            self.tokens = defaultdict(lambda: {'input': 0, 'cached_input': 0, 'output': 0, 'cost_usd': 0.0, 'cost_known': True})
            self.generations = defaultdict(lambda: deque(maxlen=WINDOW))
            self.generation_status = defaultdict(Counter)
            self.rejections = defaultdict(Counter)
            self.labels = defaultdict(Counter)

    def add_call(self, task, record):
        with self._lock:
            self.calls[task].append(record)
            self.call_outcomes[task][record['outcome']] += 1
            totals = self.tokens[task]
            totals['input'] += record.get('gen_ai.usage.input_tokens') or 0
            totals['cached_input'] += record.get('gen_ai.usage.cache_read.input_tokens') or 0
            totals['output'] += record.get('gen_ai.usage.output_tokens') or 0
            if record.get('cost_usd') is None:
                totals['cost_known'] = False
            else:
                totals['cost_usd'] += record['cost_usd']

    def add_generation(self, task, record):
        with self._lock:
            self.generations[task].append(record)
            self.generation_status[task][record['status']] += 1
            self.rejections[task].update(record['rejections'])
            if record.get('label'):
                self.labels[task][record['label']] += 1

    def snapshot(self):
        with self._lock:
            tasks = sorted(set(self.calls) | set(self.generations))
            out = {'since': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime(self.started_at)), 'window': WINDOW, 'tasks': {}}
            for task in tasks:
                calls = list(self.calls.get(task, []))
                gens = list(self.generations.get(task, []))
                latencies = [c['latency_ms'] for c in calls]
                totals = self.tokens.get(task)
                entry = {
                    'llm_calls': {
                        'total': sum(self.call_outcomes[task].values()),
                        'outcomes': dict(self.call_outcomes[task]),
                        'latency_ms_p50': _percentile(latencies, 0.5),
                        'latency_ms_p95': _percentile(latencies, 0.95),
                        'input_tokens': totals['input'] if totals else 0,
                        'cache_hit_rate': round(totals['cached_input'] / totals['input'], 4) if totals and totals['input'] else None,
                        'output_tokens': totals['output'] if totals else 0,
                        'cost_usd': round(totals['cost_usd'], 6) if totals and totals['cost_known'] else None,
                    },
                }
                if gens:
                    gen_latencies = [g['latency_ms'] for g in gens]
                    total = sum(self.generation_status[task].values())
                    ok = self.generation_status[task].get('ok', 0)
                    entry['generations'] = {
                        'total': total,
                        'status': dict(self.generation_status[task]),
                        'success_rate': round(ok / total, 4) if total else None,
                        # of the recent window: answered usefully by the model's first try
                        'first_attempt_success_rate': round(sum(1 for g in gens if g['status'] == 'ok' and g['attempts'] == 1) / len(gens), 4),
                        'mean_llm_calls': round(statistics.mean(g['llm_calls'] for g in gens), 2),
                        'latency_ms_p50': _percentile(gen_latencies, 0.5),
                        'latency_ms_p95': _percentile(gen_latencies, 0.95),
                        'rejections': dict(self.rejections[task]),
                    }
                    if self.labels.get(task):
                        entry['generations']['labels'] = dict(self.labels[task])
                out['tasks'][task] = entry
            return out


metrics = _Metrics()


def record_call(*, model, base_url, latency_s, outcome, http_status=None, usage=None, finish_reason=None):
    """
    One request to the provider. outcome is one of: ok, no_answer (answered, but with no usable
    text), rate_limited, http_error, timeout, unreachable, bad_response.
    """
    generation = _generation_var.get()
    task = generation.task if generation else 'untracked'
    usage = usage if isinstance(usage, dict) else {}
    input_tokens = usage.get('prompt_tokens')
    output_tokens = usage.get('completion_tokens')
    cached = cached_tokens(usage)
    details = usage.get('completion_tokens_details') if isinstance(usage.get('completion_tokens_details'), dict) else {}
    record = {
        'event': 'gen_ai.call',
        'trace_id': trace_id_var.get(),
        'task': task,
        'gen_ai.operation.name': 'chat',
        'gen_ai.provider.name': _provider(base_url),
        'gen_ai.request.model': model,
        'gen_ai.usage.input_tokens': input_tokens,
        'gen_ai.usage.cache_read.input_tokens': cached,
        'gen_ai.usage.output_tokens': output_tokens,
        'gen_ai.usage.reasoning_tokens': details.get('reasoning_tokens'),
        'gen_ai.response.finish_reasons': [finish_reason] if finish_reason else [],
        'http_status': http_status,
        'outcome': outcome,
        'latency_ms': round(latency_s * 1000),
        'cost_usd': cost_usd(input_tokens, output_tokens, cached),
    }
    if generation:
        generation.llm_calls += 1
    metrics.add_call(task, record)
    _emit(record)
    return record


def _provider(base_url):
    host = re.sub(r'^https?://', '', base_url or '').split('/')[0]
    for name in ('groq', 'openai', 'dashscope', 'anthropic', 'deepseek', 'together', 'openrouter'):
        if name in host:
            return name
    return host or 'unknown'


class Generation:
    """One user-facing task, from the first model call to the answer the user gets (or doesn't)."""

    def __init__(self, task):
        self.task = task
        self.started = time.monotonic()
        self.attempts = 0
        self.llm_calls = 0
        self.rejections = Counter()
        self.status = None
        self.label = None
        self.details = {}

    def attempt(self):
        """The model gave an answer that is about to be judged."""
        self.attempts += 1

    def reject(self, reason, count=1):
        """
        An answer was not accepted, or was accepted with flaws. Reasons are fixed codes:
        invalid_response, restrictions, effort, calories.
        """
        self.rejections[reason] += count

    def finish(self, status, label=None, **details):
        """status: ok or the reason there is no result. label: e.g. the intent a message was given."""
        self.status = status
        self.label = label
        self.details.update({k: v for k, v in details.items() if v is not None})


@contextlib.contextmanager
def generation(task):
    """Track a task. Model calls made inside the block are counted against it."""
    record = Generation(task)
    token = _generation_var.set(record)
    try:
        yield record
    except Exception:
        record.status = record.status or 'error'
        raise
    finally:
        _generation_var.reset(token)
        summary = {
            'event': 'ai.generation',
            'trace_id': trace_id_var.get(),
            'task': task,
            'status': record.status or 'unknown',
            'label': record.label,
            'attempts': record.attempts,
            'llm_calls': record.llm_calls,
            'rejections': dict(record.rejections),
            'latency_ms': round((time.monotonic() - record.started) * 1000),
        }
        summary.update(record.details)
        metrics.add_generation(task, summary)
        _emit(summary)
