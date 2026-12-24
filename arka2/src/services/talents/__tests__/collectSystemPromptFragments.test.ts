import {collectSystemPromptFragments} from '../index';
import type {SystemPromptContext} from '../types';

// activeTalents is derived by the collector from the talent names.
const ctx: Omit<SystemPromptContext, 'activeTalents'> = {
  now: new Date('2026-07-15T12:00:00Z'),
  maxToolTurns: 5,
};

describe('collectSystemPromptFragments', () => {
  it('returns nothing for talents that contribute no fragment', () => {
    expect(
      collectSystemPromptFragments(['calculate', 'datetime'], ctx),
    ).toEqual([]);
    expect(collectSystemPromptFragments(['read_url'], ctx)).toEqual([]);
  });

  it('returns nothing when no talents are enabled', () => {
    expect(collectSystemPromptFragments([], ctx)).toEqual([]);
  });

  it('ignores unknown talent names', () => {
    expect(collectSystemPromptFragments(['not_a_real_talent'], ctx)).toEqual(
      [],
    );
  });
});
