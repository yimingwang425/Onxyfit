import run_evals


def test_wilson_interval_is_wide_for_small_samples():
    low, high = run_evals.wilson(1, 1)
    assert low < 0.25 and high == 1.0
    low, high = run_evals.wilson(54, 63)
    assert 0.74 < low < 0.76 and 0.92 < high < 0.94


def test_an_unanswered_case_counts_as_a_failure_and_invalidates_the_run(monkeypatch):
    # the bug this guards against: 62 of 63 cases unanswered was once reported as "100% accuracy"
    monkeypatch.setattr(run_evals.service, 'chat_completion', lambda *a, **k: None)
    result = run_evals.run_intent(0, 'intent_cases_holdout.json', retry_waits=())
    summary = result['summary']
    assert summary['model_unavailable'] == summary['cases']
    assert summary['valid_run'] is False
    assert summary['intent_accuracy'].startswith('0%')


def test_unanswered_cases_are_retried(monkeypatch):
    answers = iter([None, '{"intent": "refuse"}'] * 200)
    monkeypatch.setattr(run_evals.service, 'chat_completion', lambda *a, **k: next(answers))
    monkeypatch.setattr(run_evals.time, 'sleep', lambda s: None)
    result = run_evals.run_intent(0, 'intent_cases_holdout.json', retry_waits=(1,))
    assert result['summary']['model_unavailable'] == 0
    assert all(r['retries'] == 1 for r in result['cases'])
