import json

import telemetry


def test_calls_inside_a_generation_are_counted_against_it():
    with telemetry.generation('meal_plan') as gen:
        telemetry.record_call(model='m', base_url='https://api.groq.com/openai/v1', latency_s=1.2, outcome='ok',
                              http_status=200, usage={'prompt_tokens': 100, 'completion_tokens': 50})
        telemetry.record_call(model='m', base_url='https://api.groq.com/openai/v1', latency_s=0.4, outcome='rate_limited', http_status=429)
        gen.attempt()
        gen.reject('restrictions')
        gen.finish('ok')
    snap = telemetry.metrics.snapshot()['tasks']['meal_plan']
    assert snap['llm_calls']['total'] == 2
    assert snap['llm_calls']['outcomes'] == {'ok': 1, 'rate_limited': 1}
    assert snap['llm_calls']['input_tokens'] == 100
    assert snap['generations']['mean_llm_calls'] == 2
    assert snap['generations']['rejections'] == {'restrictions': 1}
    assert snap['generations']['first_attempt_success_rate'] == 1.0


def test_a_failed_generation_lowers_the_success_rate():
    for status in ('ok', 'restrictions', 'ok', 'llm_unavailable'):
        with telemetry.generation('meal_swap') as gen:
            gen.finish(status)
    gens = telemetry.metrics.snapshot()['tasks']['meal_swap']['generations']
    assert gens['success_rate'] == 0.5
    assert gens['status'] == {'ok': 2, 'restrictions': 1, 'llm_unavailable': 1}


def test_labels_record_the_mix_of_intents():
    for label in ('refuse', 'swap_meal', 'refuse'):
        with telemetry.generation('assistant_intent') as gen:
            gen.finish('ok', label=label)
    assert telemetry.metrics.snapshot()['tasks']['assistant_intent']['generations']['labels'] == {'refuse': 2, 'swap_meal': 1}


def test_cost_is_unknown_rather_than_guessed_without_prices(monkeypatch):
    monkeypatch.setattr(telemetry, 'PRICE_INPUT_PER_MTOK', None)
    monkeypatch.setattr(telemetry, 'PRICE_OUTPUT_PER_MTOK', None)
    assert telemetry.cost_usd(1000, 1000) is None
    monkeypatch.setattr(telemetry, 'PRICE_INPUT_PER_MTOK', 0.1)
    monkeypatch.setattr(telemetry, 'PRICE_OUTPUT_PER_MTOK', 0.5)
    assert telemetry.cost_usd(1_000_000, 2_000_000) == 1.1


def test_cache_hits_are_priced_separately_and_counted(monkeypatch):
    monkeypatch.setattr(telemetry, 'PRICE_INPUT_PER_MTOK', 0.3)
    monkeypatch.setattr(telemetry, 'PRICE_OUTPUT_PER_MTOK', 1.2)
    monkeypatch.setattr(telemetry, 'PRICE_CACHED_INPUT_PER_MTOK', 0.006)
    assert round(telemetry.cost_usd(1_000_000, 0, cached_input_tokens=800_000), 4) == round(0.2 * 0.3 + 0.8 * 0.006, 4)
    # DeepSeek reports cache hits in its own field as well as OpenAI's
    assert telemetry.cached_tokens({'prompt_cache_hit_tokens': 640}) == 640
    assert telemetry.cached_tokens({'prompt_tokens_details': {'cached_tokens': 512}}) == 512
    with telemetry.generation('assistant_intent'):
        telemetry.record_call(model='m', base_url='https://api.deepseek.com', latency_s=0.5, outcome='ok',
                              usage={'prompt_tokens': 800, 'completion_tokens': 20, 'prompt_cache_hit_tokens': 600})
    calls = telemetry.metrics.snapshot()['tasks']['assistant_intent']['llm_calls']
    assert calls['cache_hit_rate'] == 0.75


def test_only_safe_trace_ids_are_accepted():
    assert telemetry.clean_trace_id('3f2a9c1e-0000-4000-8000-123456789abc') is not None
    assert telemetry.clean_trace_id('short') is None
    assert telemetry.clean_trace_id('abc\ndef-injected-log-line') is None
    assert telemetry.clean_trace_id(None) is None


def test_records_are_one_json_line_without_user_content(monkeypatch, capsys):
    monkeypatch.setattr(telemetry, 'LOG_ENABLED', True)
    with telemetry.generation('assistant_intent') as gen:
        telemetry.record_call(model='m', base_url='x', latency_s=0.1, outcome='ok')
        gen.finish('ok', label='refuse')
    lines = [json.loads(line) for line in capsys.readouterr().out.strip().splitlines()]
    assert [line['event'] for line in lines] == ['gen_ai.call', 'ai.generation']
    allowed = {'event', 'trace_id', 'task', 'gen_ai.operation.name', 'gen_ai.provider.name', 'gen_ai.request.model',
               'gen_ai.usage.input_tokens', 'gen_ai.usage.cache_read.input_tokens', 'gen_ai.usage.output_tokens', 'gen_ai.usage.reasoning_tokens',
               'gen_ai.response.finish_reasons', 'http_status', 'outcome', 'latency_ms', 'cost_usd',
               'status', 'label', 'attempts', 'llm_calls', 'rejections'}
    for line in lines:
        assert set(line) <= allowed
