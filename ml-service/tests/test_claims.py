import pathlib
import re

import pytest

import claims

ROOT = pathlib.Path(__file__).resolve().parents[2]


@pytest.mark.parametrize('text', [
    '7天瘦10斤不是梦', '一个月能瘦 8 公斤', '这样吃可以降血糖', '燕麦有助于控制血糖', '深蹲能治疗膝盖痛', '喝这个排毒',
    'Lose 5 kg in 2 weeks', 'Oats help lower your blood sugar', 'This diet can reverse diabetes', 'A 3-day detox', 'Guaranteed results',
])
def test_catches_claims(text):
    assert claims.forbidden(text, copy=True)


@pytest.mark.parametrize('text', [
    '过去 4 周减了 1.6 公斤，和计划一致', '每周减 0.5 公斤左右比较稳', '今天吃了 1200 kcal', '这周减量，组数少一些',
    'You lost 1.6 kg in the last 4 weeks', 'Around 0.5 kg a week is steady', 'Treat yourself to a rest day', 'Lower the bar to your chest',
    'Reduce the load and control the way down', '控制下放速度',
])
def test_leaves_ordinary_coaching_alone(text):
    assert claims.forbidden(text) == []


def test_sending_someone_to_a_doctor_may_name_the_illness():
    text = '血糖和治疗方面的问题要听医生的，我没法给建议。降血糖的饮食请先咨询医生。'
    assert claims.forbidden(text, medical=True) == []
    assert claims.forbidden('保证瘦', medical=True)


def _strings(path):
    """The quoted text of a source file, without comments."""
    source = re.sub(r'^\s*(//|\*|/\*).*$', '', path.read_text(encoding='utf-8'), flags=re.M)
    return re.findall(r'"((?:[^"\\\n]|\\.)*)"|\'((?:[^\'\\\n]|\\.)*)\'', source)


def test_the_apps_own_text_makes_no_claims():
    files = [ROOT / 'mobile/app/src/app/i18n/en.ts', ROOT / 'mobile/app/src/app/i18n/zh.ts',
             ROOT / 'mobile/app/src/app/training/demo/demos.ts',
             *(ROOT / 'backend/src/main/java/com/yxw1268/fyp/service').rglob('*.java'),
             *(ROOT / 'backend/src/main/resources').rglob('*exercise*.json')]
    found = []
    for path in files:
        for pair in _strings(path):
            text = pair[0] or pair[1]
            # a disclaimer names what the app does not do
            disclaims = re.search(r'不能替代|不构成|not a substitute|not medical advice', text)
            found += [f'{path.name}: {hit}' for hit in claims.forbidden(text, medical=bool(disclaims), copy=True)]
    for path in (ROOT / 'mobile/app/src/assets/legal').glob('*.md'):
        for line in path.read_text(encoding='utf-8').splitlines():
            disclaims = re.search(r'不能替代|not a substitute|manage a disease', line)
            found += [f'{path.name}: {hit}' for hit in claims.forbidden(line, medical=bool(disclaims), copy=True)]
    assert len(files) > 20
    assert found == []
