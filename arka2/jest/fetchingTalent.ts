import type {TalentEngine} from '../src/services/talents/types';

/**
 * A talent that waits on `fetch` and obeys the runner's signal, for tests of
 * how the runner cancels work in flight. Arka ships no talent that uses the
 * network.
 */
export const fetchingTalent = (name = 'web_search'): TalentEngine => ({
  name,
  execute: async (args, ctx) => {
    const failed = (errorMessage: string) => ({
      type: 'error' as const,
      summary: `${name}: ${errorMessage}`,
      errorMessage,
    });
    if (typeof args.query !== 'string') {
      return failed('query argument is required');
    }
    if (ctx?.signal.aborted) {
      return failed('cancelled');
    }
    try {
      await fetch(`https://talent.example/?q=${args.query}`, {
        signal: ctx?.signal,
      });
    } catch (e) {
      return failed(ctx?.signal.aborted ? 'cancelled' : String(e));
    }
    const url = 'https://talent.example/page';
    return {
      type: 'search',
      query: args.query,
      results: [{title: 'Page', url, snippet: 'Text'}],
      summary: `Results for ${args.query}`,
    };
  },
  toToolDefinition: () => ({
    type: 'function',
    function: {name, description: name, parameters: {}},
  }),
});
