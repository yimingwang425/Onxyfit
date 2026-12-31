import { VoiceContext, normalize, splitDigits, understand, zhNumber } from './understand';

const press: VoiceContext = { load: 'weight', unit: 'kg', weight: 60, reps: 8, names: ['Barbell bench press', '杠铃卧推'] };
const plank: VoiceContext = { load: 'time', unit: 'kg', names: ['Plank', '平板支撑'] };
const pushup: VoiceContext = { load: 'reps', unit: 'kg', reps: 10, names: ['Push-up', '俯卧撑'] };

// The large phrase sets are scored by evals/voice.mjs; these are the cases that must never change.
describe('Understanding what was said between sets', () => {
  it('reads numbers in both languages', () => {
    expect(['六十', '一百二', '一百零五', '两百二十五', '六十二点五', '十二', '二二五'].map(zhNumber)).toEqual([60, 120, 105, 225, 62.5, 12, 225]);
    expect(normalize('One hundred and thirty-five for eight')).toBe('135 for 8');
    expect(normalize('one oh two point five')).toBe('102.5');
    expect(normalize('make the next one ninety five')).toBe('make the next one 95');
  });

  it('logs a plain report without asking', () => {
    const same = { do: 'set', weight: 60, reps: 8, sure: true };
    for (const said of ['60公斤8个。', '六十公斤做了八个', '六十，八个', '60 x 8', 'sixty for eight', '8 reps at 60', '刚才60公斤做了8个，有点累', '一百二十斤八个']) {
      expect(understand(said, press)).withContext(said).toEqual(same as never);
    }
    expect(understand('做完了', press)).toEqual({ do: 'set', sure: true });
    expect(understand('没做完，只做了6个', press)).toEqual({ do: 'set', reps: 6, sure: true });
    expect(understand('8个，还能再做两个', press)).toEqual({ do: 'set', reps: 8, sure: true });
    expect(understand('一分半', plank)).toEqual({ do: 'set', seconds: 90, sure: true });
    expect(understand('12 push ups', pushup)).toEqual({ do: 'set', reps: 12, sure: true });
  });

  it('asks when a number may have been misheard, or the words are about more than the set', () => {
    for (const said of ['sixteen for eight', '60公斤80个', '60公斤做了3组8个', '20 a side for 8', '60公斤做8个', 'yeah 8 reps and then we get coffee', '加了五公斤做了八个']) {
      expect(understand(said, press).sure).withContext(said).toBeFalse();
    }
  });

  it('takes 68个 for 60 and 8 when that is what is on the screen, and still asks', () => {
    expect(understand('六十八个', press)).toEqual({ do: 'set', weight: 60, reps: 8, sure: false });
    expect(splitDigits(6010, press)).toEqual({ weight: 60, reps: 10 });
    expect(splitDigits(68, { ...press, weight: 100 })).toBeNull();
  });

  it('does not log plans, memories, questions or talk', () => {
    const expected: [string, string][] = [
      ['上周推了60公斤8个', 'later'],
      ["I'm gonna do 8 reps", 'later'],
      ['should I do 60 for 8', 'ask'],
      ['60公斤做8个姿势对不对', 'ask'],
      ['dinner at 7', 'none'],
      ['晚上七点吃饭', 'none'],
      ['下一组改成65公斤', 'weight'],
      ['加5公斤', 'weight'],
      ['set it to 65', 'weight'],
      ['quick question is it 60 for 8 or should I change that', 'ask'],
    ];
    for (const [said, meant] of expected) expect(understand(said, press).do).withContext(said).toBe(meant as never);
    expect(understand('加5公斤', press).weight).toBe(65);
  });

  it('knows the commands', () => {
    const expected: [string, object][] = [
      ['再休息一分钟', { do: 'rest', seconds: 60 }],
      ['30 more seconds', { do: 'rest', seconds: 30 }],
      ['好了开始吧', { do: 'skip' }],
      ['60 for 8, next exercise', { do: 'next', weight: 60, reps: 8 }],
      ['器械被人占了', { do: 'swap' }],
      ['刚才那组不算', { do: 'undo' }],
      ['不对，是7个', { do: 'fix', reps: 7, sure: true }],
      ['上一组是7个', { do: 'fix', reps: 7, sure: true }],
      ['eleven reps not twelve', { do: 'fix', reps: 11, sure: true }],
      ['太重了', { do: 'lighter' }],
      ['再来一组', { do: 'again' }],
      ['下一组多重', { do: 'plan' }],
      ['how many sets left', { do: 'left' }],
      ['膝盖有点疼', { do: 'pain', place: 'knee' }],
      ['my lower back hurts', { do: 'pain', place: 'lower_back' }],
      ['it hurts', { do: 'pain' }],
      ['对', { do: 'yes' }],
      ['no', { do: 'no' }],
    ];
    for (const [said, meant] of expected) expect(understand(said, press)).withContext(said).toEqual(meant as never);
    expect(understand('膝盖不疼', press).do).not.toBe('pain');
  });

  it('treats warning signs as a reason to stop, whatever else is said', () => {
    for (const said of ['胸口疼', '我有点头晕，60公斤8个', 'my chest hurts', "I can't breathe", 'I feel dizzy']) {
      expect(understand(said, press).do).withContext(said).toBe('stop');
    }
  });

  it('turns the other unit into the one on the screen', () => {
    expect(understand('60 kilos for 8', { ...press, unit: 'lb', weight: 135 })).toEqual({ do: 'set', weight: 132.3, reps: 8, sure: true });
  });
});
