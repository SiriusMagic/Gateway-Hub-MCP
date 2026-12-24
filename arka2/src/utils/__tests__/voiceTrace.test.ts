type VoiceTrace = typeof import('../voiceTrace');

const loadWithGate = (dev: boolean): VoiceTrace => {
  const g = global as any;
  const saved = g.__DEV__;
  g.__DEV__ = dev;
  try {
    let trace!: VoiceTrace;
    jest.isolateModules(() => {
      trace = require('../voiceTrace');
    });
    return trace;
  } finally {
    g.__DEV__ = saved;
  }
};

describe('voiceTrace', () => {
  beforeEach(() => {
    jest.spyOn(console, 'log').mockImplementation(() => {});
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  it('echoes nothing to the console under test', () => {
    const trace = loadWithGate(true);

    trace.vtrace('phase', {to: 'thinking'});

    expect(console.log).not.toHaveBeenCalled();
  });

  it('records nothing in a production build', () => {
    const trace = loadWithGate(false);

    trace.vtrace('phase', {to: 'thinking'});

    expect(trace.dumpVoiceTrace()).toBe('');
  });

  it('records one line per event in a dev build', () => {
    const trace = loadWithGate(true);

    trace.vtrace('phase', {to: 'thinking', from: 'transcribing'});
    trace.vtrace('mic.open');

    expect(trace.dumpVoiceTrace().split('\n')).toEqual([
      expect.stringMatching(/^\d+ phase to=thinking from=transcribing$/),
      expect.stringMatching(/^\d+ mic\.open$/),
    ]);
  });

  it('keeps the latest 300 events in order', () => {
    const trace = loadWithGate(true);

    for (let i = 0; i < 305; i++) {
      trace.vtrace('e', {i});
    }

    const lines = trace.dumpVoiceTrace().split('\n');
    expect(lines).toHaveLength(300);
    expect(lines[0]).toMatch(/ e i=5$/);
    expect(lines[299]).toMatch(/ e i=304$/);
  });

  it('times events from the session start and clears', () => {
    jest.spyOn(Date, 'now').mockReturnValue(1000);
    const trace = loadWithGate(true);
    (Date.now as jest.Mock).mockReturnValue(5000);
    trace.startVoiceTrace();
    (Date.now as jest.Mock).mockReturnValue(5042);

    trace.vtrace('tap');
    expect(trace.dumpVoiceTrace()).toBe('42 tap');

    trace.clearVoiceTrace();
    expect(trace.dumpVoiceTrace()).toBe('');
  });
});
