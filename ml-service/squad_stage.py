"""
Staging: turns what a partner decided to do into something a body really does.

A partner says what it does in words ("对着镜子预演鞠躬"). The director, an agent of its own, breaks that
into steps the character rig can play (walk to the mirror, turn to it, bow deeply, hold), in that partner's
own body language. A second agent sees only the steps, not the words, and says whether the picture shows
what the words say; if not, the director tries once more. The verbs are primitives that combine freely:
none of them is a finished gag, so nothing here picks from a list of scenes.

The vocabulary below must match mobile/app/src/app/squad/stage.ts and props.ts; a test compares them.
"""
import json
import re

VERBS = {
    '走位': {'walk': '走到 to；how=back 是倒退着走，how=stuck 是膝盖不打弯地硬走', 'run': '跑到 to', 'tiptoe': '踮着脚溜到 to', 'turn': '转身面向 to', 'spin': '原地转圈', 'jump': '跳（times 次）；to 是跳箱、凳子、领奖台就跳上去，是别处就跳到那里', 'climb': '爬上 to（箱子、凳子、长凳、梯子、秤、领奖台、跑步机）', 'step_down': '从高处下来', 'step_back': '退后半步', 'jog': '原地跑，to=treadmill 就在跑步机上跑，跑 hold 秒', 'tread': '原地踏步，怎么走也走不动，停 hold 秒；to 是柜子、镜子就贴着它走', 'pace_out': '脚跟接脚尖，一步一步量到 to', 'crawl': '手脚并用爬到 to', 'scoot': '坐在地上不起来，一点一点挪到 to', 'drag': '拖着 obj（凳子、跳箱、别的东西）到 to', 'stomp': '抬脚踩 obj 或地面', 'lift_foot': '抬起一只脚，单脚站着晃，停 hold 秒'},
    '姿势': {'attention': '脚跟一并，立正，两手贴裤缝，停 hold 秒', 'curl_up': '抱着膝盖缩成一团', 'flop': '整个人脸朝下挂在 to 上，手脚垂着（长凳、凳子、跳箱、瑜伽球）', 'slide_down': '背靠着 to 滑坐到地上', 'feet_up': '躺在地上，两条腿搭到 to 上（跳箱、凳子、长凳）', 'roll_over': '躺着翻个身', 'mimic': '照着 to（另一个人）现在的姿势，把自己摆成一样', 'stand': '站好；to 是领奖台、跳箱、体重秤就站上去', 'get_up': '从地上爬起来', 'pop_up': '猛地弹起来', 'sit': '坐下，to 是凳子或长凳，不写就坐地上；obj 是垫在屁股底下的东西', 'lie': '躺下，to 是 bench 就躺在凳上；how=face_down 是趴着，how=big 是摊成大字', 'crouch': '蹲下（to 旁边）', 'kneel': '单膝跪地', 'slide_kneel': '冲过去跪地滑行到 to 面前', 'lean': '斜靠着 to'},
    '全身': {'yawn': '打哈欠', 'bow': '弯腰鞠躬。对着 to；how=small 欠身，big 弯到底', 'stretch': '伸懒腰', 'dance': '跳舞', 'sway': '左右摇晃', 'tremble': '撑不住发抖', 'sigh': '叹气垂头', 'pant': '撑着膝盖喘气', 'fall': '向前扑倒，how=back 是向后坐倒', 'collapse': '腿一软坐到地上', 'sleep': '睡着'},
    '头和手': {'hold_knees': '弯下腰，两只手按住自己的膝盖', 'tense': '握紧拳头，绷紧全身，停 hold 秒', 'embrace': '两条胳膊在胸前环着，像抱住一团空气', 'fist_pump': '握拳在身前一挥', 'arms_out': '两臂朝两边平伸；写 times 就左右各看几眼，像在量距离', 'raise_hand': '规规矩矩举手，等人叫', 'pockets': '两手插兜', 'pat_down': '拍拍身上的口袋，摊开手，空的', 'touch': '两只手掌贴住 to，停 hold 秒', 'stroke': '两只手贴着 to，来回撸 times 遍', 'listen': '把耳朵贴到 to 上听', 'reach': '伸长胳膊去够 to，差一点，够不着；坐着躺着都行，how=up 往高处够', 'tap_foot': '脚尖一下一下点地', 'rest_head': '头一歪，靠在 to 上；没有 to 就用手托着', 'nod': '点头', 'shake_head': '摇头', 'look': '只转头看 to；how=up 抬头', 'peek': '探身子偷看 to，再假装没看', 'stare': '凑近盯住 to 一动不动，停 hold 秒', 'blink': '重重眨眼（times 下）', 'ignore': '扭过头假装没事', 'wave': '挥手', 'beckon': '招手叫人过来', 'point': '指着 to', 'open_arms': '张开双臂亮相', 'conduct': '一只手打拍子（times 下）', 'cross_arms': '抱臂', 'hands_on_hips': '叉腰', 'hands_behind': '背着手', 'facepalm': '捂脸', 'cover_eyes': '双手捂眼，how=peek 留条缝', 'cover_mouth': '捂嘴', 'clap': '鼓掌（times 下）', 'high_five': '和 to 击掌', 'fist_bump': '和 to 碰拳', 'salute': '敬礼', 'flex': '秀肌肉', 'cheer': '举起双臂欢呼', 'shrug': '摊手', 'think': '托着下巴想', 'scratch_head': '挠头', 'count': '伸出手指数数，数到 times', 'whisper': '凑近 to 说悄悄话', 'thumbs_up': '竖大拇指', 'clasp': '双手合十', 'tie_laces': '蹲下系鞋带', 'say': '对着 to 说话', 'shout': '大喊（obj 可以是喇叭）', 'knock': '敲或拍 to', 'blow': '吹气'},
    '用东西': {'on_lap': '坐着，把 obj 搁在自己腿上，手就空出来了；能再搁第二样', 'pick_up': '从地上捡起 obj', 'put_down': '把 obj 放到 to（人的旁边、凳子上、地上）', 'lower': '双手把 obj 极慢地放到地上；how=stuck 是放到一半停住，又拿回来', 'put_in': '把 obj 从上面放进 to（罐子、包）', 'hold': '拿着 obj', 'hug': '抱着 obj', 'show': '把 obj 亮给 to 看；text 是上面的字', 'raise': '把 obj 高高举起', 'give': '把 obj 递给 to', 'take': '从 to 手里拿走 obj', 'throw': '把 obj 扔向 to', 'toss': '把 obj 抛起来再接住', 'drop': '手一松，obj 掉了', 'push': '推 obj 或 to', 'pull': '拉 obj 或 to', 'nudge': '把 obj 往 to 轻轻推一点点', 'kick': '踢 obj', 'wear': '把 obj 戴上或披上', 'take_off': '摘下 obj', 'balance': '把 obj 顶在头上保持平衡', 'drink': '喝 obj', 'wipe': '用 obj 擦 to（to=face 是擦汗）', 'write': '在 obj（本子、纸）或 to=board（白板）上写 text', 'erase': '擦掉白板', 'look_under': '趴低了看 to 底下；to=mat 是掀起垫子一角看', 'read': '低头看 obj', 'flip': '翻 obj（本子）', 'close': '合上 obj（本子、电脑）', 'tap_keys': '按计算器，text 是算出来的字', 'type': '在笔记本电脑上打字，text 是屏幕上的字', 'stick': '把 obj 贴到 to 上', 'peel': '把 obj 从 to 上撕下来', 'measure': '拿 obj（尺子、水平尺）量 to', 'tear': '撕纸', 'cut': '把 to 剪成两截掉在地上（彩带）', 'straighten': '把 obj 或 to 摆正', 'press_down': '用力按住 obj 或 to', 'fold': '把 obj 对折再对折', 'stack': '把 obj 摞到 to 上', 'hang': '把 obj 挂到 to 上（to 是人就给他戴上）', 'stuff': '把 obj 塞进 to（包、柜子）或自己口袋', 'wrap': '把毛巾系在腰上当围裙；obj 是胶带、绳子时一圈圈缠到 to 上', 'hide': '把 obj 藏到身后；没有 obj 就躲到 to 后面', 'unroll': '展开 obj（横幅、红毯），text 是横幅上的字'},
    '训练': {'train': '真的练一个动作。obj 是动作名，times 是次数；how=stuck 卡在半路发抖，shaky 发抖，slow 很慢'},
    '停': {'wait': '不动，停 hold 秒'},
}
LIFTS = {'squat': '深蹲', 'goblet_squat': '高脚杯深蹲', 'deadlift': '硬拉', 'rdl': '罗马尼亚硬拉', 'split_squat': '分腿蹲', 'lunge': '弓步蹲', 'bench': '卧推', 'dumbbell_bench': '哑铃卧推', 'floor_press': '地板卧推', 'row': '划船',
         'press': '推举', 'curl': '弯举', 'seated_row': '坐姿划船', 'pulldown': '高位下拉', 'leg_press': '腿举', 'plank': '平板支撑'}
THINGS = {'notebook': '本子', 'pen': '笔', 'paper': '纸', 'trophy': '奖杯', 'medal': '奖牌', 'water': '水壶', 'dumbbell': '哑铃', 'two_dumbbells': '两只哑铃', 'dumbbell_pile': '一堆哑铃（三只摞在一起，搬一次就是一堆）', 'plate': '杠铃片', 'foam_roller': '泡沫轴', 'metronome': '节拍器', 'stopwatch': '秒表', 'laptop': '笔记本电脑', 'wall_clock': '墙上的挂钟（take 就是踮脚把它从墙上取下来，取下来就能抱、能放）',
          'phone': '手机', 'megaphone': '喇叭', 'balloon': '气球', 'flower': '小花', 'coin': '硬币', 'tape': '胶带', 'key': '钥匙', 'towel': '毛巾（wear 是披在肩上）', 'banner': '横幅', 'rope': '跳绳', 'cushion': '坐垫', 'sunglasses': '墨镜',
          'headset': '耳麦', 'chicken_hat': '公鸡帽', 'paper_hat': '纸帽子',
          'umbrella': '伞', 'ruler': '尺子', 'sign': '举牌（show 时 text 是牌上的字）', 'bag': '健身包', 'charger': '充电宝', 'cup': '咖啡杯', 'sticky': '便签', 'egg': '鸡蛋', 'kettlebell': '壶铃', 'ball': '瑜伽球（能坐）', 'tube': '纸筒', 'gong': '锣',
          'jar': '装着石子的玻璃罐', 'pebble': '小石子', 'calculator': '计算器', 'level': '水平尺', 'scissors': '剪刀', 'ribbon_piece': '剪下来的一截彩带'}
PLACES = {'mirror': '镜子', 'board': '白板', 'bench': '长凳', 'stool': '凳子', 'box': '跳箱', 'door': '门', 'rack': '深蹲架', 'machine': '高位下拉机', 'legpress': '腿举机（踏板随腿动；place 到 legpress 的东西在踏板顶上，人练腿举时跟着升降）', 'rower': '坐姿划船机', 'ladder': '梯子', 'ribbon': '拉好的彩带（等人来剪）', 'scale': '体重秤', 'mat': '垫子', 'carpet': '红毯', 'dumbbell_rack': '哑铃架', 'podium': '领奖台', 'treadmill': '跑步机', 'locker': '储物柜', 'clock': '墙上的钟'}
HAPPENS = {'roll': '滚走', 'slip': '滑走', 'fall': '倒下或掉下来', 'hit': '砸到 to 的头', 'break': '断开（奖杯）', 'fly': '飞走', 'float': '慢慢飘走', 'bounce': '弹走', 'swing': '摆动', 'spin': '原地转个不停（硬币）', 'cover': '落下来，把 to 整个罩住（横幅、毛巾）', 'shake': '抖动', 'tick': '滴答响', 'stop': '停住（text 是上面的字，比如秒表）'}
POINTS = {'user': '屏幕外的你', 'self': '自己胸口', 'left': '左边', 'right': '右边', 'center': '中间', 'floor': '地上', 'face': '自己的脸', 'away': '背对大家'}
HOWS = {'slow': '慢', 'fast': '快', 'big': '幅度大', 'small': '幅度小', 'shaky': '发抖', 'stuck': '卡住', 'sneaky': '偷偷', 'tired': '拖着脚', 'peek': '留条缝', 'back': '向后', 'face_down': '脸朝下', 'up': '朝上', 'already': '一开场就已经是这个姿势（只用在第一步的坐、躺、跪、蹲、靠）'}
FACES = {'calm': '平静', 'happy': '开心', 'proud': '得意', 'shock': '吓一跳', 'strain': '咬牙', 'deadpan': '面无表情', 'sleepy': '困', 'sad': '难过', 'dizzy': '晕', 'shut': '闭眼', 'suspicious': '怀疑', 'focus': '专注'}
FXS = {'sweat': '冒汗', 'sparkle': '闪光', 'puff': '扬灰', 'impact': '砰', 'question': '问号', 'exclaim': '叹号', 'zzz': '打呼', 'stars': '眼冒金星', 'note': '音符', 'breath': '呼气', 'bulb': '灵光一闪', 'confetti': '彩纸纷飞（只有庆典才用）'}

DOES = {verb: zh for group in VERBS.values() for verb, zh in group.items()}
MAX_STEPS = 6
NAMES = {'milo': '米洛', 'rhea': '芮雅', 'juno': '朱诺', 'kai': '阿凯', 'noa': '诺亚', 'coach': '教练'}

# How each of them moves. With the sound off and the words hidden, this is what tells them apart.
BODY = {
    'milo': '每个动作都像在操练：站就立正，走就迈正步，坐就正坐，转身有棱有角。对东西讲礼貌，先朝它欠身。然后把听来的那个词当成动作说明，用整个身体照做：量就一步一步用脚量，摸就两只手掌贴上去摸，听就耳朵贴上去听，找就掀起来看底下，不会就照着旁边的人摆成一样，总有一处摆歪。做完立正，举手或者抬头看你，等你说对不对。只有真在写的时候才拿出本子。',
    'rhea': '快、准、停：一下到位，然后一动不动。大多抱臂、背着手，只动头或一只手。偷看，被发现马上扭头。从不坐下，从不多余。',
    'juno': '跑着进场，满场都是动作：跳、转圈、举高、张开双臂。每一下幅度都大。摔了立刻摆个造型。',
    'kai': '极慢，极稳。两只手捧着重的东西往下放，放到一半停住，听一听，摇头，拿回来。多半坐着或跪在器械边。几乎不走动，从不写字，从不偷看，不看别人。',
    'noa': '全身往下掉，永远用最省力的办法：能坐不站，能躺不坐，坐下了就不起来，挪着去、伸手够、拿脚勾，凳子拖到跟前。靠着什么就顺着滑下去，碰到凳子就整个人挂上去，躺下就把腿搭起来。叹气、打哈欠、头一歪。抱着电脑手机，边练边办公。最后总是撑着膝盖爬起来，把活干了。',
}

# What each is known by. Borrowed by another, it is worth nothing to either.
KNOWN_BY = {'milo': '迈正步、立正、朝东西欠身', 'rhea': '抱臂或背着手一动不动', 'juno': '跑着进场、转圈、张开双臂亮相', 'kai': '极慢地往下放、放到一半停住听', 'noa': '拖着脚走、坐在地上挪、瘫下去、靠着东西滑坐下去'}


def not_theirs(who):
    return '别人的招牌动作不要借来用，除非就是在学他：' + '；'.join(f'{v}是{NAMES[k]}的' for k, v in KNOWN_BY.items() if k != who) + '。'


STEP = {'type': 'object', 'properties': {
    'who': {'type': 'string', 'description': '谁或什么东西在动。人用英文 id，东西用它的英文名'},
    'do': {'type': 'string'}, 'to': {'type': 'string'}, 'obj': {'type': 'string'}, 'how': {'type': 'string', 'enum': list(HOWS)},
    'hold': {'type': 'number', 'description': '做到位以后停几秒，0 到 3'}, 'times': {'type': 'integer', 'description': '次数，1 到 6'},
    'text': {'type': 'string', 'description': '写在东西上的字，不超过 12 个字'}, 'face': {'type': 'string', 'enum': list(FACES)}, 'fx': {'type': 'string', 'enum': list(FXS)},
    'together': {'type': 'boolean', 'description': '和上一步同时发生'}}, 'required': ['who', 'do']}
PERFORM = {'type': 'function', 'function': {'name': 'perform', 'description': '排好这一小段表演。', 'parameters': {'type': 'object', 'properties': {
    'idea': {'type': 'string', 'description': '没人看得到。先说清楚：观众关掉声音、看不到文字，要看懂哪几件事；笑点落在哪一步'},
    'steps': {'type': 'array', 'minItems': 2, 'maxItems': MAX_STEPS, 'items': STEP},
    'lacking': {'type': 'string', 'description': '可选。要演好这一段，还缺哪一样东西或哪一个动作，几个字'}}, 'required': ['idea', 'steps']}}}


def _list(words):
    return '、'.join(f'{k} {v}' for k, v in words.items())


DIRECTOR = f"""你是动画的动作导演。健身房小队里的卡通角色决定做一件事，你把它排成一小段无声表演，让人关掉文字也看得懂。

怎么排：
- 3 到 5 步最好，最多 {MAX_STEPS} 步，一共四到八秒，手机上没人等得了更久。先把人带到该在的地方，转向该面对的东西，再做主要的动作，最后留一个反应（停一下、看一眼、换个表情）。鞠躬、点头、站好这类过场，不是那句话里写的、也不是他自己的习惯，就不加。
- 文字里写到的每一件看得见的事都要有对应的一步：对着镜子鞠躬，就要走到镜子前、转过去、弯腰、停住。不要用点头、站着代替。
- 笑点那一步要给足：前面停一下，后面留时间。
- 东西自己也会动：who 写东西的名字，do 从"东西会发生的事"里选。
- 写字的地方，把字放进 text。真的在训练，就用 train，动作选对。
- 按这个角色的身体来演。把名字盖住，只看怎么走过去、怎么坐下、怎么拿东西、最后停成什么样，也要认得出是谁。文字没写怎么做的地方，都用他自己的做法：同样是去拿水壶，有人迈着正步过去，有人坐在地上挪过去、伸手够。站好、摊手、张开双臂、抱臂、左右摇晃这几个谁都会做，有更像他的就别用。
- "最近用过的动作"能不用就不用，换一种演法；但不能为了换而演错。
- 只排文字里有的事，不加新情节。别的搭子只有文字提到时才出场。用户不在画面里，"你"就是 to=user。

人能做的（do）：
{chr(10).join(f'【{group}】' + _list(verbs) for group, verbs in VERBS.items())}
训练动作（train 的 obj）：{_list(LIFTS)}
东西（obj，也可以是 to）：{_list(THINGS)}
地方（to，也可以是 obj）：{_list(PLACES)}
方向（to）：{_list(POINTS)}
东西会发生的事（who 是东西时的 do）：{_list(HAPPENS)}
怎么做（how）：{_list(HOWS)}
表情（face）：{_list(FACES)}
效果（fx）：{_list(FXS)}

没有的东西，用最接近的代替，并让它看得懂。例："对着镜子预演领奖时的鞠躬，弯太深，起不来"：
[{{"who":"juno","do":"run","to":"mirror"}},{{"who":"juno","do":"wave","to":"mirror","face":"proud"}},{{"who":"juno","do":"bow","to":"mirror","how":"big","hold":1.5}},{{"who":"juno","do":"tremble","face":"strain","fx":"sweat"}},{{"who":"juno","do":"fall"}}]"""

WATCHER = """你在看一段没有声音、没有字幕的动画。只知道画面里依次发生了什么。再告诉你编剧本来想演的那句话，你判断画面演出来没有。

不行的情况：
- 那句话里的主要动作没有演，或者用不相干的动作代替了。
- 笑点或意外（掉了、藏起来、停住、反着来）画面里看不出来。
- 画面里多了那句话没有的事，会让人看错。
细小的修饰、心里的想法、材质颜色看不出来，不算。说话不用演。
只回 JSON：{"ok": true 或 false, "missing": "差的是哪个动作，一句话"}"""


def problems(steps, who):
    """What in these steps the rig cannot play, as told to the director."""
    found = []
    if not isinstance(steps, list) or not 2 <= len(steps) <= MAX_STEPS + 1:
        return [f'要有 2 到 {MAX_STEPS} 步']
    for i, s in enumerate(steps, 1):
        if not isinstance(s, dict):
            return ['每一步要是一个对象']
        actor, do, to, obj = s.get('who'), s.get('do'), s.get('to'), s.get('obj')
        if actor in NAMES:
            if do not in DOES:
                found.append(f'第 {i} 步没有 {do} 这个动作')
            if do == 'train' and obj not in LIFTS:
                found.append(f'第 {i} 步 train 的 obj 要是训练动作')
            elif do != 'train' and obj and obj not in THINGS and obj not in PLACES:
                found.append(f'第 {i} 步没有 {obj} 这样东西')
            if do in ('pick_up', 'put_down', 'show', 'raise', 'give', 'take', 'throw', 'toss', 'drop', 'wear', 'take_off', 'balance', 'hug', 'hold', 'on_lap') and obj not in THINGS:
                found.append(f'第 {i} 步 {do} 要有 obj')
        elif actor in THINGS or actor in PLACES:
            if do not in HAPPENS:
                found.append(f'第 {i} 步东西只能 {"、".join(HAPPENS)}')
        else:
            found.append(f'第 {i} 步的 who "{actor}" 不存在')
        if to and to not in NAMES and to not in THINGS and to not in PLACES and to not in POINTS:
            found.append(f'第 {i} 步没有 {to} 这个地方')
    if not any(isinstance(s, dict) and s.get('who') == who for s in steps):
        found.append(f'{who} 自己要在画面里')
    return found


def playable(steps, who):
    """The steps without the ones the rig cannot play, or None when that leaves no scene."""
    good = [s for s in steps if isinstance(s, dict) and not [p for p in problems([s, {'who': who, 'do': 'wait'}], who)]] if isinstance(steps, list) else []
    good = good[:MAX_STEPS]
    return good if not problems(good, who) and main_verbs(good, who) else None


def clean(steps):
    """Only what the player reads, within its limits."""
    out = []
    begun = set()
    for s in steps[:MAX_STEPS]:
        step = {k: s[k] for k in ('who', 'do', 'to', 'obj') if isinstance(s.get(k), str) and s[k]}
        for key, words in (('how', HOWS), ('face', FACES), ('fx', FXS)):
            if s.get(key) in words:
                step[key] = s[key]
        if step.get('how') == 'already' and step['who'] in begun:  # only the first picture can open on it
            del step['how']
        begun.add(step.get('who'))
        for key, top in (('hold', 3), ('times', 6)):
            if isinstance(s.get(key), (int, float)) and s[key] > 0:
                step[key] = min(top, round(s[key], 1)) if key == 'hold' else min(top, int(s[key]))
        if isinstance(s.get('text'), str) and s['text'].strip():
            step['text'] = s['text'].strip()[:16]
        if s.get('together') is True:
            step['together'] = True
        out.append(step)
    return out


HIGH = ('box', 'stool', 'bench', 'podium')  # what a jump can land on
UPON = ('podium', 'box', 'scale')  # what "stand" gets up on
TAKES = ('pick_up', 'hold', 'hug', 'raise', 'show', 'take')
LEAVES = ('on_lap', 'put_down', 'place', 'lower', 'put_in', 'give', 'throw', 'drop', 'wear', 'balance', 'stack', 'hide', 'stick')


# What each move looks like, for those whose entry above does not read as a sentence. [..] is left out when what
# it names is not given.
TOLD = {
    'run': '跑[到{to}]', 'tiptoe': '踮着脚溜[到{to}]', 'tread': '原地踏步，怎么走也走不动', 'pace_out': '脚跟接脚尖，一步一步量[到{to}]', 'crawl': '手脚并用爬[到{to}]',
    'scoot': '坐在地上不起来，一点一点挪[到{to}]', 'drag': '拖着[{obj}][走到{to}]', 'stomp': '抬脚一踩[，踩在{obj}上][{to}]', 'attention': '立正，两手贴着裤缝', 'flop': '整个人脸朝下挂在[{to}]上，手脚垂着',
    'feet_up': '躺在地上，两条腿搭[到{to}上]', 'mimic': '照着[{to}]的姿势，把自己摆成一样', 'pat_down': '拍拍口袋，摊开手，空的', 'stroke': '两只手贴着[{to}]来回撸', 'reach': '伸长胳膊去够[{to}]，够不着',
    'rest_head': '头一歪，靠[在{to}上]', 'knock': '敲[{to}][{obj}]', 'take': '[从{to}那里]拿走[{obj}]', 'drop': '手一松，[{obj}]掉了', 'push': '推[{obj}][，推向{to}]', 'pull': '拉[{obj}][，拉向{to}]', 'wear': '把[{obj}]戴到身上',
    'write': '写字[，写在{to}上][，写在{obj}上]', 'look_under': '趴低了看[{to}]底下', 'measure': '拿[{obj}]量[{to}]', 'straighten': '把[{obj}][{to}]摆正', 'press_down': '用力按住[{obj}][{to}]', 'throw': '把[{obj}]扔[向{to}]',
    'wrap': '把[{obj}]一圈圈缠[到{to}上]', 'on_lap': '把[{obj}]搁在自己腿上，两手空着', 'hold_knees': '弯下腰，两只手按住自己的膝盖', 'tense': '握紧拳头，绷紧全身', 'embrace': '两条胳膊在胸前环着，像抱住一团空气', 'stuff': '把[{obj}]塞进[{to}]', 'spin': '原地转圈', 'curl_up': '抱着膝盖缩成一团',
}
# The player draws these the partner's own way, so whoever is told about the picture is told that too.
MANNER = {
    'milo': {'walk': '抬高膝盖迈着正步', 'sit': '挺直腰板跪坐', 'seat': '挺直腰板端坐', 'stand': '站得笔直'},
    'noa': {'walk': '弯着背拖着脚', 'sit': '两腿往前一伸瘫坐', 'seat': '往下一瘫，半躺着坐', 'lie': '软塌塌地躺', 'stand': '塌着肩膀站着', 'get_up': '撑着膝盖，分两下才爬起来'},
}
SEATS = ('bench', 'stool', 'box', 'podium', 'ball', 'cushion', 'scale')


def _told(s, zh):
    """One step as a sentence without its subject, and which of to and obj it has already named."""
    do, to, obj = s['do'], s.get('to'), s.get('obj')
    own = MANNER.get(s['who'], {})
    if do in ('sit', 'lie', 'crouch') and s['who'] in NAMES:
        what = {'sit': own.get('seat' if to in SEATS else 'sit', '坐'), 'lie': '趴' if s.get('how') == 'face_down' else own.get('lie', '躺'), 'crouch': '蹲'}[do]
        where = f'到{zh(to)}上' if to in SEATS + ('mat',) and do != 'crouch' else '到地上' if to in (None, 'floor', 'center') and do != 'crouch' else '下' if to in (None, 'floor', 'center') else f'到{zh(to)}旁边'
        return what + where + ('，摊成大字' if do == 'lie' and s.get('how') == 'big' else ''), True
    if do == 'walk' and s.get('how') in ('back', 'stuck'):
        return ('倒退着' if s['how'] == 'back' else '膝盖一点不打弯，') + '走' + (f'到{zh(to)}' if to else ''), True
    if do == 'walk' and own and s.get('how') in (None, 'slow', 'tired'):
        return own['walk'] + '走' + (f'到{zh(to)}' if to else ''), True
    if do in ('stand', 'get_up') and do in own and not to:
        return own[do], False
    if do == 'take' and obj == 'wall_clock':
        return '踮起脚，把挂钟从墙上取下来', True
    if do == 'look_under' and to == 'mat':
        return '趴下，掀起垫子一角看底下', True
    if do == 'wrap' and obj in (None, 'towel'):
        return '把毛巾系在腰上当围裙', True
    if do == 'stuff' and to in (None, 'self'):
        return f'把{zh(obj)}塞进自己口袋' if obj else '往口袋里塞', True
    if s['who'] in NAMES and do in TOLD:
        return re.sub(r'\[([^\]]*)\]', lambda m: m[1].format(to=zh(to) if to else '', obj=zh(obj) if obj else '') if ('{to}' not in m[1] or to) and ('{obj}' not in m[1] or obj) else '', TOLD[do]), False
    verb = (DOES if s['who'] in NAMES else HAPPENS).get(do, do).split('，')[0].split('（')[0].split('。')[0].split('；')[0]
    for key in ('to', 'obj'):
        verb = verb.replace(f' {key} ', zh(s[key]) if s.get(key) else '').replace(f' {key}', zh(s[key]) if s.get(key) else '').replace(f'{key} ', zh(s[key]) if s.get(key) else '')
    return verb, False


def narrate(steps):
    """The steps as somebody watching would tell them."""
    every = {**NAMES, **LIFTS, **THINGS, **PLACES, **POINTS}  # "bench" is the bench; the lift is only ever the obj of train
    lines, sled, held = [], None, {}
    for s in steps:
        zh = lambda k, lift=s['do'] == 'train': (LIFTS.get(k) if lift and k in LIFTS else every.get(k, k)).split('（')[0]
        verb, placed = _told(s, zh)
        if s['do'] == 'jump' and s.get('to') in HIGH:
            verb = f"跳上{zh(s['to'])}，站在上面"
        if s['do'] == 'stand' and s.get('to') in UPON:
            verb = f"站到{zh(s['to'])}上"
        if s.get('obj') in THINGS and s['do'] in TAKES + LEAVES:
            held.pop(s['obj'], None)
            if s['do'] in TAKES or s.get('how') == 'stuck':
                held[s['obj']] = s['who']
        if s['who'] in THINGS:
            held.pop(s['who'], None)
        if s.get('to') == 'legpress' and s['do'] in ('put_down', 'place', 'stack') and s.get('obj'):
            verb, sled = f"把{zh(s['obj'])}放在腿举机的踏板顶上", zh(s['obj'])
        elif s['do'] == 'train' and s.get('obj') == 'leg_press' and sled:
            verb = f'腿举，{sled}在踏板上，先跟着降下来，再被慢慢蹬起来，升到最高处停住'
        rest = [f"对着{zh(s['to'])}"] if s.get('to') and not placed and zh(s['to']) not in verb else []
        rest += [zh(s['obj'])] if s.get('obj') and zh(s['obj']) not in verb and not (placed and s['do'] == 'take') else []
        rest += [HOWS[s['how']].split('（')[0]] if s.get('how') and not (placed and s['how'] in ('back', 'stuck', 'face_down', 'big')) else []
        rest += [f"{s['times']} 次"] if s.get('times') else []
        rest += [f"停 {s['hold']:g} 秒"] if s.get('hold') else []
        rest += [f"上面写着“{s['text']}”"] if s.get('text') else []
        rest += [FACES[s['face']]] if s.get('face') else []
        rest += [FXS[s['fx']]] if s.get('fx') else []
        lines.append(('同时，' if s.get('together') else '') + f"{zh(s['who'])}{verb}" + (f"（{'，'.join(rest)}）" if rest else ''))
    # so that what was never put down is noticed
    end = [f'{zh(thing)}还拿在{zh(who)}手里' for thing, who in held.items()]
    return '\n'.join([f'{i}. {line}' for i, line in enumerate(lines, 1)] + (['结束时：' + '，'.join(end)] if end else []))


def seen(steps, stage, llm_json):
    """None when a viewer without the words would see what they say, else what is missing."""
    said = llm_json(WATCHER, f'画面：\n{narrate(steps)}\n\n编剧想演的：{stage}')
    return None if said.get('ok') is not False else str(said.get('missing') or '看不出来')[:100]


def direct(beat, llm, llm_json, note=lambda *_: None, lately=(), wears=None):
    """
    Steps for one beat, and what somebody watching them still would not get (None when they get it). Steps are
    None when there is nothing to stage or the director is not available; the app then shows the words alone.
    lately: verbs this partner's last scenes were built on.
    """
    who, stage = beat['who'], beat.get('stage') or ''
    if not stage:
        return speaking(who, [], beat), None
    ask = f"角色：{NAMES[who]}（{who}）\n他的身体：{BODY[who]}{not_theirs(who)}\n他要做的：{stage}\n" + (f"他同时说：{beat['say']}\n" if beat.get('say') else '') \
        + (f"身上戴着：{wears}\n" if wears else '') + (f"最近用过的动作：{'、'.join(lately)}\n" if lately else '')
    messages = [{'role': 'system', 'content': DIRECTOR}, {'role': 'user', 'content': ask}]
    best = missing = spare = None
    for attempt in range(3):
        message = llm(messages, [PERFORM], 'required')
        calls = (message or {}).get('tool_calls') or []
        if not calls:
            note(who, 'director unavailable')
            break
        try:
            made = json.loads(calls[0]['function']['arguments'])
            steps = made.get('steps')
            if str(made.get('lacking') or '').strip():
                beat['lacking'] = str(made['lacking']).strip()[:20]
        except (ValueError, AttributeError, KeyError):
            steps = None
        wrong = problems(steps, who)
        spare = wrong and playable(steps, who) or spare
        if not wrong:
            steps = clean(steps)
            missing = seen(steps, stage, llm_json)
            if missing is None:
                return speaking(who, steps, beat), None
            wrong = [f'只看画面的人说：{missing}']
            if best:
                break
            best = steps
        note(who, f'director again: {"；".join(wrong)}')
        messages += [{'role': 'assistant', 'content': None, 'tool_calls': [{'id': calls[0].get('id') or 'd', 'type': 'function', 'function': calls[0]['function']}]},
                     {'role': 'tool', 'tool_call_id': calls[0].get('id') or 'd', 'content': '；'.join(wrong) + '。改好再来一遍。'}]
    if not best and spare:  # most of the scene is better than none
        best, missing = clean(spare), None
    return (speaking(who, best, beat) if best else None), missing


def speaking(who, steps, beat):
    """Whoever has a line opens their mouth for it."""
    if beat.get('say') and not any(s['who'] == who and s['do'] in ('say', 'shout', 'whisper') for s in steps):
        steps = steps + [{'who': who, 'do': 'say', 'to': 'user'}]
    return steps or None


def coach_steps(board):
    """The coach is the calm one: writes on the board when there is something to write, and talks."""
    return ([{'who': 'coach', 'do': 'write', 'to': 'board', 'text': board}] if board else [{'who': 'coach', 'do': 'hands_behind'}]) + [{'who': 'coach', 'do': 'say', 'to': 'user'}]


PLAIN = {'walk', 'turn', 'stand', 'wait', 'look', 'say', 'nod', 'hold', 'get_up'}


def main_verbs(steps, who):
    """What a scene is built on, leaving out getting there and looking about."""
    return [s['do'] + (':' + s['obj'] if s['do'] == 'train' and s.get('obj') else '') for s in steps or [] if s['who'] == who and s['do'] not in PLAIN]


def things_used(steps, who):
    """What a partner had in its hands in a scene, each thing once."""
    return list(dict.fromkeys(s['obj'] for s in steps or [] if s['who'] == who and s.get('obj') in THINGS))
