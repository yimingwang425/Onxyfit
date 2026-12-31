/**
 * What someone said between sets, turned into one thing to do. Rules, not a model: it works at once,
 * without a connection and without sending the words anywhere, and the same words always do the same.
 *
 * The danger in a gym is not missing a phrase but logging the wrong thing. So a set is only `sure`
 * when the whole phrase is about the set and the numbers are near what is on the screen. Anything
 * else is asked first. Measured in evals/voice.mjs.
 */

/** What is on the screen, in the user's unit. */
export interface VoiceContext {
  load: 'weight' | 'time' | string;
  unit: 'kg' | 'lb';
  weight?: number | null;
  reps?: number | null;
  /** The exercise's names, so saying one is not taken for talk about something else. */
  names?: string[];
  /** Loads are given per hand, so "20 each side" is not half of a barbell. */
  perHand?: boolean;
}

export type VoiceDo =
  | 'set' // a set was done; what is missing is as on the screen
  | 'weight' // change what the next set is, nothing done yet
  | 'fix' // the last logged set was wrong
  | 'undo' // take the last logged set back
  | 'pain'
  | 'stop' // a warning sign: stop training
  | 'rest' // more rest
  | 'skip' // end the rest
  | 'again' // one more set
  | 'lighter' // the weight is too much
  | 'heavier'
  | 'next' // may carry the set just done: "60 for 8, next exercise"
  | 'swap'
  | 'finish'
  | 'plan' // what is the next set?
  | 'left' // how many sets are left?
  | 'yes'
  | 'no'
  | 'later' // a plan or a memory, not something done
  | 'ask' // a question for the coach
  | 'none';

export interface Heard {
  do: VoiceDo;
  weight?: number;
  reps?: number;
  seconds?: number;
  place?: string;
  /** For a set or a correction: false when it should be asked before it is logged. */
  sure?: boolean;
}

// ------------------------------------------------------------------ numbers

const ZH_DIGIT: Record<string, number> = { 零: 0, 〇: 0, 一: 1, 二: 2, 两: 2, 三: 3, 四: 4, 五: 5, 六: 6, 七: 7, 八: 8, 九: 9 };
const ZH_NUM = '[零〇一二两三四五六七八九十百]+(?:点[零〇一二三四五六七八九]+)?';

/** 一百零五, 一百二 (120), 六十二点五, 二二五 (225) */
export function zhNumber(text: string): number | null {
  const [whole, decimals] = text.split('点');
  let total = 0;
  if (!/[十百]/.test(whole)) {
    total = Number(whole.split('').map(c => ZH_DIGIT[c]).join(''));
  } else {
    let digit: number | null = null;
    let last = 1;
    for (const c of whole) {
      if (c === '十' || c === '百') {
        last = c === '十' ? 10 : 100;
        total += (digit ?? 1) * last;
        digit = null;
      } else {
        if (c === '零' || c === '〇') last = 10;
        digit = ZH_DIGIT[c];
      }
    }
    if (digit !== null) total += last === 100 ? digit * 10 : digit;
  }
  if (decimals) total += Number('0.' + decimals.split('').map(c => ZH_DIGIT[c]).join(''));
  return Number.isFinite(total) ? total : null;
}

const EN_ONES = 'zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen'.split(' ');
const EN_TENS: Record<string, number> = { twenty: 20, thirty: 30, forty: 40, fourty: 40, fifty: 50, sixty: 60, seventy: 70, eighty: 80, ninety: 90 };

/** "one hundred and thirty five", "one thirty five", "sixty two point five" as digits, in place. */
function enNumbers(text: string): string {
  const words = text.replace(/\b([a-z]+ty)-([a-z]+)\b/g, '$1 $2').split(' ');
  const value = (w: string | undefined) => (w === undefined ? -1 : EN_ONES.indexOf(w) >= 0 ? EN_ONES.indexOf(w) : EN_TENS[w] ?? -1);
  const out: string[] = [];
  let i = 0;
  /** A number under 100 at i, or null. */
  const small = (): number | null => {
    const v = value(words[i]);
    if (v < 0) return null;
    i++;
    if (v >= 20) {
      const one = value(words[i]);
      if (one > 0 && one < 10) {
        i++;
        return v + one;
      }
    }
    return v;
  };
  while (i < words.length) {
    const start = i;
    // "make the next one ninety five"
    if (words[i] === 'one' && /^(the|next|last|that|this|each)$/.test(words[i - 1] ?? '')) {
      out.push(words[i++]);
      continue;
    }
    let n: number | null = words[i] === 'a' && words[i + 1] === 'hundred' ? (i++, 1) : small();
    if (n === null) {
      out.push(words[i++]);
      continue;
    }
    if (words[i] === 'hundred') {
      i++;
      n *= 100;
      const back = i;
      if (words[i] === 'and') i++;
      const rest = small();
      if (rest === null) i = back;
      else n += rest;
    } else if (n > 0 && n < 10 && i === start + 1) {
      // "one thirty five", "two twenty five", "one oh two"
      if ((words[i] === 'oh' || words[i] === 'o') && value(words[i + 1]) > 0 && value(words[i + 1]) < 10) {
        n = n * 100 + value(words[i + 1]);
        i += 2;
      } else if (value(words[i]) >= 10) {
        n = n * 100 + (small() as number);
      }
    }
    if (words[i] === 'point' && value(words[i + 1]) >= 0) {
      n += value(words[i + 1]) / (value(words[i + 1]) >= 10 ? 100 : 10);
      i += 2;
    } else if (words[i] === 'and' && words[i + 1] === 'a' && words[i + 2] === 'half') {
      n += 0.5;
      i += 3;
    }
    // "the next one", "did that one": not a number, unless something is counted with it
    if (n === 1 && i === start + 1 && words[start] === 'one' && !/^(reps?|more|kilos?|kgs?|pounds?|min(ute)?s?|sec(ond)?s?)$/.test(words[i] ?? '')) out.push('one');
    else out.push(String(n));
  }
  return out.join(' ');
}

/** Chinese phrases with a number word in them that say no number. */
const ZH_NOT_NUMBERS =
  /下一?[个組组]|上一?[个组]|这一组|那一组|换一?个|一个(?=别的|动作|新)|一模一样|一样|一点|一些|一起|一会儿?|一直|一般|第?一次性|一下(?!子)|第[零一二三四五六七八九十\d]+[组个次下]/g;

/** Lower case, one kind of digit, and phrases such as 下一组 kept from being read as "one". */
export function normalize(text: string): string {
  let t = ' ' + text.toLowerCase().replace(/[，。！、；,!;"“”…~]/g, ' ').replace(/\.(?!\d)/g, ' ').replace(/[’]/g, "'") + ' ';
  const kept: string[] = [];
  t = t.replace(/([零一二两三四五六七八九]) +(?=[十百])/g, '$1'); // "九 十公斤"
  t = t.replace(ZH_NOT_NUMBERS, m => `\u0001${kept.push(m) - 1}\u0002`);
  t = t.replace(new RegExp(`(${ZH_NUM})(半)?(?=\\s*(?:公斤|千克|斤|磅|kg|lb|个|次|下|秒|分|组|reps?|乘|x|×|\\s*$))`, 'g'), (m, n) => {
    const v = zhNumber(n);
    return v === null ? m : ` ${v}`;
  });
  // what is left of two or more characters with a ten in it can only be a number: "六十 八个", "调到六十五"
  t = t.replace(/[一二两三四五六七八九]?[十百][零一二两三四五六七八九十]*(?:点[零一二三四五六七八九]+)?/g, m => (m.length > 1 ? ` ${zhNumber(m)} ` : m));
  t = enNumbers(t.replace(/\s+/g, ' ').trim());
  t = t.replace(/\u0001(\d+)\u0002/g, (_, i) => kept[Number(i)]);
  return t.replace(/\s+/g, ' ').trim();
}

// ------------------------------------------------------------------ what each thing sounds like

const KG = '(?:kgs?|kilograms?|kilos?|公斤|千克)';
const LB = '(?:lbs?|pounds?|磅)';
const REPS = '(?:reps?|repetitions?|个(?!动作|小时|钟头|人|月|组|哑铃|别)|次|下(?!一|个|次|面|来|去)|times(?! \\d))';

const UNDO = /撤|取消|不算|作废|删|不要了|去掉(刚|那|上)|别记|\bundo\b|\bdelete\b|scratch that|\btake\b.{0,30}\bback\b|\b(remove|cancel|erase|forget|scrap|ignore)\b.{0,12}\b(that|the|last)\b|doesn'?t count|don'?t (count|log)/;
const WRONG = /记错|错了|不对|改(成|为|一下|回|正)|更正|应该是|\bwrong\b|\bfix\b|\bcorrect\b|should (be|have been)|i meant|change (it|that|the last|\d+ to)/;
const LAST_SET_IS = /上一?组(其实|应该)?是|(last|previous) (set|one) was|(不是|\bnot)\s*\d+\s*(个|次|下|公斤|kg|kilos|reps?|$)/;
const NEXT_EXERCISE = /下一?个动作|换下一?个|next exercise|mov(e|ing) (on|to the next)|下一项/;
const SWAP = /换个|换一个|换成别的|别的动作|被占|占了|占着|有人(在)?用|没有器械|\btaken\b|someone'?s? (is )?(on|using)|\bswap\b|different exercise|something else|another exercise/;
const FINISH = /(结束|完成)(今天的?)?训练|今天(就)?(到这|练完)|练完了$|(finish|end) (the |my )?workout|done for (today|the day)|that'?s it for today/;
const MORE_REST = /再(让我)?(多)?(休息|歇|等)|多(休息|歇)|休息久|加(时|\s*\d+\s*(秒|分))|再\s*\d+\s*(秒|分)|\d+ more (sec|min)|more (rest|time)|(another|extra) (\d+|minute|half)|(longer|more).{0,12}rest|need .{0,14}rest|not ready|还(要|想|得)(再)?(休息|歇)|\d+\s*(秒|分钟?).{0,3}(休息|歇)|^(休息|歇)\s*\d+\s*(秒|分)/;
const READY = /开始(吧|了|做|下一?组| |$)|跳过|不休息了|(休息|歇)(够|好)了|准备好了|该下一?组|来吧|继续(吧|$)|^下一?[组个]吧?$|\bready\b|let'?s go|\bskip\b|^(ok |okay |alright |all right |now )*(let me |lets )?start\b|start (the )?(next|set)|^next( set| one)?$/;
const AGAIN = /再(来|做|加)(一|\s*1)?组|(one more|another) set|add a set/;
const TOO_HEAVY = /太重|有点重|重了(点|些)|(too|bit|little) heavy/;
const TOO_LIGHT = /太轻|轻了(点|些)|太(简单|容易)|too (light|easy)/;
const IN_RESERVE = /(还能|还可以|还能够)再?做?\s*\d+\s*(个|次|下)|(留|剩)了?\s*\d+\s*(个|次|下)|\d+ (more |reps? |left )*in (the tank|reserve)/g;
const NOT_NOW = /打算|准备做|(我|是|^)计划做|(这组|下一?组|等下|待会|一会儿?)?(我)?(要|想)做|目标是|争取|\bgonna\b|going to|plan(ning)? (to|on)|\bi'?ll\b|\bwill do\b|about to|aim(ing)? for|try(ing)? (for|to)|\bwant to\b/;
const BACK_THEN = /上周|上次|上个?月|昨天|前天|去年|以前|之前|last (week|time|month|year|session|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|yesterday|used to|years? ago/;
const NEXT_SET = /下一?组|接下来|next (set|one)/;
const CHANGE_WEIGHT = /(改|调|换|设|加|减|升|降)(成|到|为)|重量(改|调|换)|(set|change|make|put|bump|drop) .{0,24}(to|at)\b|weight to/;
const LEFT = /(还剩|还有|剩(下)?|还要做)\S{0,6}?(几|多少)\s*组|第几组|几组了|how many (more )?sets|sets? (are |do i have )?(left|remaining|to go)/;
const IS_NEXT = /(下一?组|接下来)(还|也|就)?是.*(吗|吧|对不对)|is (the|my) next/;
const PLAN = /多重|多少\s*(重|公斤|千克|磅|个|次|下)|几\s*(公斤|个|次|下)|how (heavy|many reps|much weight)|what weight|what'?s (next|up next|the next|my next)|what is (next|the next|my next)/;
const EATING = /吃|喝|饭|\beat\b|\bdrink\b|protein|dinner|lunch|breakfast|蛋白/;
const QUESTION =
  /吗|怎么|什么|为啥|啥|是不是|对不对|行不行|好不好|能不能|可不可以|要不要|该不该|多少|几[个次组]|哪|呢$|[?？]|\bis \d|or what$|\bquestion\b|^(so |hmm |uh |hey |ok |okay |um )*(what|why|how|is|are|should|can|could|do|does|which|when|where|am)\b|\b(should i|how do i|do i|what should|is it|can i|how many|how much)\b/;
const DONE =
  /完成|做完|搞定|(按|照|跟|和)着?计划|刚刚好|^(好了|做了)$|\bdone\b|\bfinished\b|\bdid (it|them|that)\b|as planned|on target|nailed|got (it|them) all|like it sa(id|ys)|exactly (the|as|what|on) |whole set|to the letter|all of them|every rep/;
const NOT_DONE = /没(做|完|能)|not (done|finished)|didn'?t|couldn'?t/;
const HURTS = /疼|痛|不舒服|拉伤|扭(到|了)|\bhurt(s|ing)?\b|\bpain(ful)?\b|\baching\b|\baches?\b|\btweaked\b/;
const NO_PAIN = /不(怎么)?(疼|痛)|没(有)?(那么)?(疼|痛)|(no|not|without|isn'?t|doesn'?t|don'?t) .{0,8}(pain|hurt)/;
const WARNING = /胸(口|部)?(疼|痛|闷)|心(口|脏)(疼|痛|不舒服)|头晕|晕(倒|过去)|眼前发黑|喘不(过|上)来?气|呼吸困难|chest (pain|hurts|is tight|feels tight|tightness)|pain in my chest|\bdizzy\b|\bfaint(ing|ed)?\b|light-?headed|can'?t breathe|passed out/;
const PLACES: [string, RegExp][] = [
  ['knee', /膝/, ],
  ['lower_back', /腰|下背|\bback\b/],
  ['shoulder', /肩/],
  ['wrist', /手腕|腕/],
  ['elbow', /肘/],
  ['neck', /脖|颈/],
  ['hip', /髋|胯/],
].map(([k, zh]) => [k as string, new RegExp(`${(zh as RegExp).source}|\\b${(k as string).replace('_', ' ')}s?\\b`)]);

const YES = /^(对|对的|对了|是|是的|没错|嗯|好|好的|可以|确认|yes|yeah|yep|yup|correct|right|that'?s right|sure|ok|okay|confirm)( (对|是的|好的|please|yes|log it))*$/;
const NO = /^(不|不是|不对|不要|错了|算了|取消|no|nope|nah|cancel|wrong|never ?mind)( .{0,6})?$/;

/** Words that say nothing about whether a phrase is about the set just done. */
const FILLER_ZH =
  /我|你|这一?组|那一?组|这个|那个|这|那|刚刚|刚才|刚|才|就|只|一共|总共|大概|差不多|做|完|了|拿|推|拉|举|蹲|撑不住了?|撑|坚持|加起来|完全|屏幕|用|的|得|是|吧|啊|呀|哦|嗯|呃|哎|唉|诶|喔|好|搞定|有点累|累|感觉|还行|可以|不错|挺|轻松|难|勉强|重量|次数|公斤|左右|来|到|帮|记|一下|下|上|每边|每只手|单手|都|今天|不容易|终于|按|照|跟|和|计划|完成|正好|全部|全|每个|因为|其实|了|哈|喂|教练|报告|磅|秒|分钟?|个|次|组|不多|又|还|有|点|有些|好累|累死|终于|就是|样|一|上面|写|说|顺|没问题|轻轻松松|轻松|稳|够|呼|多|少/g;
const FILLER_EN = new Set(
  "i i'm im just did do that that's was were is it the a an at for of on with to and but uh um hmm yeah yep ok okay alright right so well hey only made got about like managed finally set reps rep kg kilos kilo pounds my this one each side hand per arm leg total in all felt feels good easy hard tough heavy done finished completed hit x by times solid great nice phew man wow okay then around roughly almost barely exactly planned plan according went through bang target on nailed every rep whole like said says screen there here think guess pretty really quite super fine we're we i've have for those them they no problem clean smooth finally again time ugh oof coach hey please log record put down kilograms kilogram kgs lbs lb pound as actually whole thing full together extra knocked out pumped second seconds minute minutes held hold holding stayed lasted managed be not bad".split(' ')
);

// ------------------------------------------------------------------ putting it together

interface Numbers {
  weight?: number;
  reps?: number;
  seconds?: number;
  /** Two readings are possible, or a number is left over. */
  unclear: boolean;
  /** The phrase without its numbers and units. */
  rest: string;
}

function convert(value: number, from: 'kg' | 'lb', to: 'kg' | 'lb'): number {
  if (from === to) return value;
  return Math.round((from === 'kg' ? value / 0.45359237 : value * 0.45359237) * 10) / 10;
}

function numbers(text: string, at: VoiceContext): Numbers {
  let t = ' ' + text + ' ';
  let unclear = false;
  const weights: number[] = [];
  const reps: number[] = [];
  let seconds: number | undefined;
  const take = (re: RegExp, use: (m: RegExpMatchArray) => void, mark = ' ') => {
    t = t.replace(re, (...args) => {
      use(args as unknown as RegExpMatchArray);
      return mark;
    });
  };
  // "30 more seconds"
  t = t.replace(/(\d+) (?:more|extra) (?=sec|min|reps?)/g, '$1 ');
  // corrections name the wrong number too: "eleven reps not twelve", 是四个不是五个
  take(new RegExp(`(?:不是|\\bnot\\b)\\s*\\d+(?:\\.\\d+)?\\s*(?:${KG}|${LB}|${REPS}|秒|sec\\w*)?`, 'g'), () => {});
  // "one more than planned" says no count of its own
  take(/(?:多|少)(?:做|拿)?了?\s*\d+\s*个|\d+ (?:reps? )?(?:more|less|fewer) than/g, () => {});
  take(/(?:还|就|只)?差了?\s*\d+\s*(?:个|次|下)|\d+ (?:reps? )?short/g, () => {});
  take(/(?:没到|不到|没有|instead of|rather than|out of|change)\s*\d+(?:\.\d+)?\s*(?:个|次|下|秒|公斤)?/g, () => {});
  take(IN_RESERVE, () => {});
  take(/(\d+)\s*(?:组|sets?\b)(?: of)?/g, m => {
    if (m[1] !== '1') unclear = true;
  });

  take(/(\d+)\s*(?:分钟?|minutes?|mins?)\s*(半|and a half)?\s*(?:and )?(?:(\d+)\s*(?:秒钟?|seconds?|secs?))?/g, m => {
    seconds = Number(m[1]) * 60 + (m[2] ? 30 : 0) + Number(m[3] ?? 0);
  });
  take(/half a minute|半分钟/g, () => (seconds = 30));
  take(/\ba minute and a half\b/g, () => (seconds = 90));
  take(/\b(?:a|another) minute\b/g, () => (seconds = 60));
  take(/(\d+)\s*(?:秒钟?|seconds?|secs?)/g, m => {
    if (seconds !== undefined) unclear = true;
    seconds = Number(m[1]);
  });

  take(new RegExp(`(\\d+(?:\\.\\d+)?)\\s*${KG}\\s*(半)?`, 'g'), m => weights.push(convert(Number(m[1]) + (m[2] ? 0.5 : 0), 'kg', at.unit)), ' # ');
  take(new RegExp(`(\\d+(?:\\.\\d+)?)\\s*${LB}`, 'g'), m => weights.push(convert(Number(m[1]), 'lb', at.unit)), ' # ');
  take(/(\d+(?:\.\d+)?)\s*斤/g, m => weights.push(convert(Number(m[1]) / 2, 'kg', at.unit)), ' # ');

  // "8 at 60", "8 reps at 60"
  if (at.load === 'weight' && !weights.length) {
    take(new RegExp(`(\\d+)\\s*(?:${REPS})?\\s*(?:at|with) (\\d+(?:\\.\\d+)?)(?!\\s*(?:${REPS}))`), m => {
      reps.push(Number(m[1]));
      weights.push(Number(m[2]));
    });
  }
  take(new RegExp(`(\\d+)\\s*${REPS}`, 'g'), m => reps.push(Number(m[1])));

  const bare: number[] = [];
  const joined = /\d\s*(?:for|by|x|×|\*|乘以?|times|做了?)\s*\d/.test(t) || /#/.test(t);
  take(/\d+(?:\.\d+)?/g, m => bare.push(Number(m[0])));
  if (at.load === 'time') {
    if (seconds === undefined && bare.length === 1) seconds = bare.pop();
  } else if (at.load === 'weight' && bare.length === 2 && !weights.length && !reps.length) {
    weights.push(bare[0]);
    reps.push(bare[1]);
    if (!joined) unclear = true;
    bare.length = 0;
  } else if (bare.length === 1) {
    if (!reps.length) reps.push(bare.pop() as number);
    else if (!weights.length && at.load === 'weight') weights.push(bare.pop() as number);
  }
  const same = (list: number[]) => list.every(n => n === list[0]);
  if (bare.length || !same(weights) || !same(reps)) unclear = true;
  if (reps.length && !Number.isInteger(reps[0])) unclear = true;
  return { weight: weights[0], reps: reps[0], seconds, unclear, rest: t.replace(/#|\b(kg|lb|x)\b|[×*]/g, ' ') };
}

/**
 * The most stray words a phrase may have and still be logged without asking: none, or one odd character.
 * On the first two holdouts every real mistake had some ("dinner at 5 though").
 */
const ALL_ABOUT_IT = 0.34;

/** How much of the phrase is about something else, in characters (Chinese) or words. */
function strayWords(rest: string, at: VoiceContext): number {
  let t = rest;
  for (const name of at.names ?? []) {
    for (const part of name.toLowerCase().split(/[\s()（）-]+/)) {
      if (part.length > 1) t = t.split(part).join(' ');
    }
  }
  const zh = (t.replace(FILLER_ZH, '').match(/[\u3400-\u9fff]/g) ?? []).length;
  const en = (t.match(/[a-z']+/g) ?? []).filter(w => w.length > 1 && !FILLER_EN.has(w)).length;
  return zh / 3 + en;
}

/** 六十，八个 is often written down as 68个, and "sixty, eight" as 68: the same digits, read as weight and reps. */
export function splitDigits(n: number, at: VoiceContext): { weight: number; reps: number } | null {
  const target = at.weight ?? 0;
  if (at.load !== 'weight' || target <= 0 || !Number.isInteger(n)) return null;
  const digits = String(n);
  const found: { weight: number; reps: number }[] = [];
  if (digits.length === 2 && digits[1] !== '0') found.push({ weight: Number(digits[0]) * 10, reps: Number(digits[1]) });
  for (let cut = 2; cut < digits.length; cut++) {
    if (digits[cut] !== '0') found.push({ weight: Number(digits.slice(0, cut)), reps: Number(digits.slice(cut)) });
  }
  const fits = found.filter(f => Math.abs(f.weight - target) <= target * 0.25 && oddReps(f.reps, at) === false);
  return fits.length === 1 ? fits[0] : null;
}

function oddReps(reps: number, at: VoiceContext): boolean {
  return reps < 1 || reps > Math.max(20, 2 * (at.reps ?? 10));
}

/** Sixteen for sixty, or a slip: a weight well away from the one on the screen. */
function oddWeight(weight: number, at: VoiceContext): boolean {
  const target = at.weight ?? 0;
  if (target <= 0) return weight > (at.unit === 'lb' ? 220 : 100);
  return Math.abs(weight - target) > 5 && (weight > target * 1.4 || weight < target * 0.6);
}

export function understand(said: string, at: VoiceContext): Heard {
  const t = normalize(said);
  if (!t) return { do: 'none' };
  const digits = /\d/.test(t);
  if (YES.test(t)) return { do: 'yes' };
  if (NO.test(t) && !digits) return { do: 'no' };
  if (WARNING.test(t) && !/胸肌/.test(t)) return { do: 'stop' };

  const n = numbers(t, at);
  // "add 5 kilos", 加了5公斤: from the weight on the screen
  const change = t.match(new RegExp(`(加了?|增加了?|重了?|减了?|少了?|轻了?|降了?|\\b(?:add(?:ed|ing)?|plus|up|increase(?:d)?|more|minus|drop(?:ped)?|down|less|lower(?:ed)?|take off|took off)\\b(?: (?:it|the weight))?(?: by)?)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:more )?(?:${KG}|${LB})`));
  if (change && n.weight !== undefined) n.weight = Math.max(0, (at.weight ?? 0) + (/^(减|少|轻|降|minus|drop|down|less|lower|take|took)/.test(change[1]) ? -1 : 1) * n.weight);
  const given: Pick<Heard, 'weight' | 'reps' | 'seconds'> = {};
  if (n.weight !== undefined && at.load === 'weight') given.weight = n.weight;
  if (n.reps !== undefined && at.load !== 'time') given.reps = n.reps;
  if (n.seconds !== undefined && at.load === 'time') given.seconds = n.seconds;
  const any = Object.keys(given).length > 0;

  if (UNDO.test(t) && !SWAP.test(t)) return { do: 'undo' };
  if (HURTS.test(t) && !NO_PAIN.test(t) && !(QUESTION.test(t) && !PLACES.some(([, re]) => re.test(t)))) {
    const place = PLACES.find(([, re]) => re.test(t))?.[0];
    return place ? { do: 'pain', place } : { do: 'pain' };
  }
  if (AGAIN.test(t) && !QUESTION.test(t)) return { do: 'again' };
  if (NEXT_EXERCISE.test(t)) return { do: 'next', ...(n.unclear || BACK_THEN.test(t) ? {} : given) };
  if (SWAP.test(t)) return { do: 'swap' };
  if (FINISH.test(t)) return { do: 'finish' };
  if (BACK_THEN.test(t)) return QUESTION.test(t) ? { do: 'ask' } : { do: 'later' };
  if (CHANGE_WEIGHT.test(t) && given.weight === undefined && given.reps !== undefined && at.load === 'weight' && !WRONG.test(t) && /weight|重量|调|\bset it (to|at)\b/.test(t)) {
    given.weight = given.reps; // "change the weight to 27.5"
    delete given.reps;
  }
  if (given.weight !== undefined && given.reps === undefined && (CHANGE_WEIGHT.test(t) || NEXT_SET.test(t)) && !PLAN.test(t) && !/刚才|刚刚|上一?组|last set|that set/.test(t)) {
    return { do: 'weight', weight: given.weight };
  }
  if (/\bquestion\b/.test(t)) return { do: 'ask' };
  if (WRONG.test(t.replace(/对不对/g, ' ')) || LAST_SET_IS.test(t)) {
    if (any || /刚才|刚刚|上一?组|那组|last|that|set/.test(t)) return { do: 'fix', ...given, sure: any && !n.unclear && !oddWeightOrReps(given, at) };
  }
  if (EATING.test(t) && QUESTION.test(t)) return { do: 'ask' };
  if (EATING.test(t)) return { do: 'none' };
  if (LEFT.test(t)) return { do: 'left' };
  if ((PLAN.test(t) && !/should|该|合适/.test(t)) || IS_NEXT.test(t)) return { do: 'plan' };
  if (MORE_REST.test(t) && !/撑|坚持|\bh(o|e)ld\b/.test(t)) return { do: 'rest', seconds: n.seconds ?? 30 };
  if (QUESTION.test(t)) return { do: 'ask' };
  if (READY.test(t)) return given.weight !== undefined ? { do: 'skip', weight: given.weight } : { do: 'skip' };
  if (NOT_NOW.test(t)) return { do: 'later' };
  if (NEXT_SET.test(t) && any && n.unclear) return { do: 'none' };
  if (NEXT_SET.test(t) && any) return { do: 'weight', ...given };

  const stray = strayWords(n.rest, at);
  if (!any) {
    if (!digits && at.load === 'weight' && stray <= 4 && TOO_HEAVY.test(t)) return { do: 'lighter' };
    if (!digits && at.load === 'weight' && stray <= 4 && TOO_LIGHT.test(t)) return { do: 'heavier' };
    if (n.weight !== undefined || n.seconds !== undefined || n.reps !== undefined) return { do: 'none' };
    return DONE.test(t) && !NOT_DONE.test(t) && stray <= 5 ? { do: 'set', sure: stray <= ALL_ABOUT_IT } : { do: 'none' };
  }
  // a lone number among other words, or half a rep, is not about the set: "we leave by seven for dinner"
  const counted = new RegExp(`\\d\\s*(${REPS}|${KG}|${LB}|秒|分|sec|min)`).test(t);
  if (stray > 6 || (!counted && stray > 2) || (given.reps !== undefined && !Number.isInteger(given.reps))) return { do: 'none' };

  if (given.reps !== undefined && given.weight === undefined && oddReps(given.reps, at)) {
    const split = splitDigits(given.reps, at);
    if (split) return { do: 'set', ...split, sure: false };
  }
  // a weight alone is not a set yet: put it on the screen and ask for the reps
  if (at.load === 'weight' && given.weight !== undefined && given.reps === undefined) {
    return stray > 2 ? { do: 'none' } : { do: 'weight', weight: given.weight };
  }
  // 做十五个, 12公斤做12个: without 了 or 刚 it can be a plan as well as a report
  const plan = /做\s*\d/.test(t.replace(IN_RESERVE, ' ')) && !/了|完|刚|才/.test(t);
  // "20 a side" on a barbell leaves out the bar and the other side
  const perSide = given.weight !== undefined && !at.perHand && /每边|一边|(per|a|each) side/.test(t);
  // "... done, next" says two things
  const andNext = /下一?个|\bnext\b/.test(t);
  const sure = !change && !andNext && !n.unclear && !plan && !perSide && stray <= ALL_ABOUT_IT && !oddWeightOrReps(given, at) && (n.weight === undefined || at.load === 'weight');
  return { do: 'set', ...given, sure };
}

function oddWeightOrReps(given: Pick<Heard, 'weight' | 'reps' | 'seconds'>, at: VoiceContext): boolean {
  return (
    (given.weight !== undefined && oddWeight(given.weight, at)) ||
    (given.reps !== undefined && oddReps(given.reps, at)) ||
    (given.seconds !== undefined && (given.seconds < 3 || given.seconds > 900))
  );
}
