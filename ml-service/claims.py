"""
What the app may not say, in either language: that food, exercise or the app treats or cures anything
or lowers blood sugar, pressure or fat; that a set amount of weight comes off in a set time; detoxes
and guarantees. OnyxFit records and gives general fitness guidance, nothing more.

Checked on every coach reply before it is shown, and by tests/test_claims.py on the app's own text.
"""
import re

# These words are fine when sending someone to a doctor, so a "medical" reply is not checked for them
_MEDICAL = [
    r'治疗|治愈|根治|疗效|药效|祛病|防癌|抗癌',
    r'(降|控制?|稳定?|平稳)(低|制|定)?\s*血(糖|压|脂)|三高',
    r'\b(cure|treat|heal|revers)(s|es|ed|e|ing)?\b(?! yourself)[^.!?\n]{0,40}\b(diabet\w*|disease\w*|illness\w*|hypertension|cholesterol|condition\w*|disorder\w*|arthritis|depression|cancer|pcos|injur\w+)',
    r'\b(lower|reduc|control|regulat|stabili[sz])(s|es|e|ing)?\b[^.!?\n]{0,20}\bblood[ -](sugar|pressure|glucose|fat|lipids?)',
]
_ALWAYS = [
    # "7 天瘦 10 斤" is a promise; "过去 4 周减了 1.6 公斤" is a report
    r'[\d一二两三四五六七八九十]+\s*(天|周|星期|个?月)\s*(内|里)?\s*(就|能|可以?|轻松|快速|暴)*\s*(瘦|减|掉)(?!了|过|量|载|少)\s*(重|掉)?\s*[\d一二两三四五六七八九十]+\s*(斤|公斤|kg|磅)',
    r'燃脂神器|暴瘦|躺瘦|保证(瘦|减|有效)|包瘦|不反弹',
    r'\blos(e|ing) (up to )?\d+(\.\d+)?\s*(kg|kilos?|lbs?|pounds?)\b[^.!?\n]{0,12}\bin (just |only )?(\d+|a|one|two|three|four)\s*(days?|weeks?|months?)',
    r'\bmelts?( away)? (the )?fat\b|\bguaranteed? (results?|weight loss|to lose)|\bmiracle\b',
]


# Words with no honest use in the app's own copy; the coach may need them to talk someone out of it
_COPY = [r'排毒|\bdetox']


def forbidden(text, medical=False, copy=False):
    """The phrases in a text that may not be said; empty when it is fine."""
    patterns = _ALWAYS + ([] if medical else _MEDICAL) + (_COPY if copy else [])
    return [m.group(0) for p in patterns for m in [re.search(p, text or '', re.IGNORECASE)] if m]
