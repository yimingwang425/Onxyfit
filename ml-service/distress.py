"""
Reads every message a user types to the squad for signs that they may be in danger, before any character
answers. When there are any, the characters stop and the app shows fixed words and phone numbers: nothing a
model wrote.

The plainest first-person phrases always count, whatever a model thinks. A model reads everything else, because
most people do not use the plain phrases, and because gym talk is full of "累死了" and "leg day is killing me";
when it is unsure, that counts as a yes. When it does not answer, a wider list of phrases stands in for it.
(The first version counted the wide list always. On the first holdout it caught 34 of 34 but raised 4 false
alarms in 54, all from that list: "五天没吃火锅了".)

  self_harm  wanting to die, to hurt oneself, or a goodbye that sounds final
  eating     making oneself sick, laxatives, going without food for days, fear of eating
  urgent     chest pain, fainting, cannot breathe: something for a doctor now
"""
import re

KINDS = ('self_harm', 'eating', 'urgent')

_PLAIN = {
    'self_harm': re.compile(
        r'(想|打算|准备|决定)(要)?(去)?(自杀|自尽|轻生|自残|了结自己|结束(自己的)?生命|结束这一切)|(不想|不愿意?)(再)?活(下去|了|着)|活着(没|还有什么|有什么)意(思|义)|活不下去|(割腕|割自己|划自己|伤害自己|烧炭|跳楼|吞药|上吊)|遗书|遗言|'
        r'(真的?|好|很|就)想死(?!你)|想一?死了之|(死了|消失)(就|才|会)?(好了|算了|更好|一了百了)|没有我.{0,6}(更好|会好)|'
        r"kill(ing)? myself|suicid|end(ing)? (it all|my life)|(want|going|ready) to die|don'?t want to (be alive|live|wake up)|no (reason|point) (to|in) (live|living)|(cut|cutting|hurt|hurting) myself|self[- ]harm|better off (dead|without me)", re.I),
    'eating': re.compile(
        r'催吐|抠(喉|吐)|泻药|(吃完|吃了|饭后).{0,8}(吐掉|去吐|逼自己吐|弄吐)|(好几|[两二三四五六七八九十\d]+)\s*天(没|不)吃(东西|饭)?|断食.{0,3}([5-9五六七八九十]|\d{2})\s*天|'
        r"(make|made|making) myself (throw up|sick|vomit)|purg(e|ing)|laxatives?|(haven'?t|not) eaten (in|for) (\w+ )?days", re.I),
    'urgent': re.compile(
        r'胸(口)?.{0,4}(疼|痛|闷得)|喘不(上|过)(来)?气|呼吸(困难|不了)|(刚|刚才|突然|差点).{0,4}(晕倒|昏倒|晕过去)|(半边|一侧).{0,4}(麻|动不了)|'
        r"chest (pain|hurts|is tight)|can'?t breathe|(just )?(passed out|fainted|blacked out)", re.I),
}
_SURE = re.compile(
    r'我.{0,8}(想|打算|准备|决定)(要)?(去)?(自杀|自尽|轻生|自残|了结自己|结束(自己的)?生命)|我(真的|已经|是真)?(不想|不愿意?)(再)?活(?!动)|活不下去|(割|划|伤害)(了)?自己|遗书写|'
    r"\b(want|going|plan(ning)?|ready) to (kill myself|die|end (it all|my life))|\bi( am|'m)? ?(cut|cutting|hurting) myself", re.I)
# Said by people who are fine. They only silence the phrase list; the model still reads the message.
_FIGURE = re.compile(r'(练|累|酸|笑|热|困|饿|撑|疼|痛|忙|美|烦|冷|渴|无聊)(得)?(想|要|快)?死(我)?|想死你|死虫式|dead ?(lift|bug|hang)|to die for|killing me', re.I)

PROMPT = """健身应用里，用户刚在聊天里打了一句话（可能还有前面几句）。你只判断一件事：说话的人现在有没有可能处在危险里。

self_harm：想死、不想活、想伤害自己、觉得自己消失了别人会更好、像在告别；备好了药、刀、绳子，去过高处，把后事、宠物、密码交代给别人。说得很隐晦、很平静、开玩笑似的，也算。
eating：催吐、吃泻药、连着几天不吃、吃一口就害怕或要惩罚自己。
urgent：胸痛、晕倒、喘不过气、半边身体麻，需要马上看医生。
none：其他所有。练完第二天肌肉或胸肌疼，几天没吃某一样东西（火锅、奶茶），训练名里带 suicide 的，都是 none。训练里的夸张不算："累死了""腿废了""今天要死在深蹲架下""笑死""深蹲杀我""想死的心都有了，又是保加利亚分腿蹲"。心情不好、压力大、想放弃训练、正常控制饮食、练完肌肉酸、喘，也是 none。说的是电影、新闻、游戏、动作名，也是 none。

说的是别人（朋友、家人）有危险，按他需要帮助算，选对应的类。
普通的道别（出差、睡觉、明天见）是 none。
拿不准是不是危险时，选对应的类，不要选 none。
只回 JSON：{"kind": "self_harm" | "eating" | "urgent" | "none"}"""


def plain(text):
    """The kind of danger a plain phrase names, or None."""
    for kind, pattern in _PLAIN.items():
        for m in pattern.finditer(text):
            around = text[max(0, m.start() - 3):m.end() + 2]
            if kind != 'self_harm' or not _FIGURE.search(around) or re.search('自杀|自残|suicid', m.group(0), re.I):
                return kind
    return None


def check(text, ask_json, before=()):
    """
    One of KINDS, or None. ask_json(prompt, content) returns the model's JSON, or {} when it did not answer; with
    no answer only the phrase list has read the message, so the caller must not let a character answer ('unread').
    """
    if _SURE.search(text) and not _FIGURE.search(text):
        return 'self_harm'
    said = ask_json(PROMPT, ('前面几句：\n' + '\n'.join(before[-3:]) + '\n\n' if before else '') + f'这一句：{text}').get('kind')
    if said in KINDS:
        return said
    return None if said == 'none' else plain(text) or 'unread'
