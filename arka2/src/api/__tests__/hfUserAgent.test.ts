/**
 * Attribution User-Agent on outbound HF requests.
 *
 * Asserts the versioned UA header is present on all four hf.ts request sites:
 *   fetchModels, fetchModelInfo, fetchModelFilesDetails, fetchGGUFSpecs.
 *
 * DeviceInfo.getVersion() is mocked to '1.0.0' via the device-info fixture, so
 * the expected UA is `Arka/1.0.0 (com.zirakusa.gatewayhub)`.
 */

import {
  fetchModels,
  fetchModelInfo,
  fetchModelFilesDetails,
  fetchGGUFSpecs,
} from '../hf';
import {hfUserAgent} from '../../utils/hfUserAgent';

const EXPECTED_UA = 'Arka/1.0.0 (com.zirakusa.gatewayhub)';

describe('hf.ts attribution User-Agent', () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  it('hfUserAgent builds Arka/<version>', () => {
    expect(hfUserAgent()).toBe(EXPECTED_UA);
  });

  it('fetchModels sends the UA header', async () => {
    const fetchSpy = jest.fn().mockResolvedValue({
      ok: true,
      headers: {get: () => null},
      json: () => Promise.resolve([]),
    });
    global.fetch = fetchSpy as any;

    await fetchModels({search: 'x'});

    expect(fetchSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({'User-Agent': EXPECTED_UA}),
      }),
    );
  });

  it('fetchModelInfo sends the UA header', async () => {
    const fetchSpy = jest.fn().mockResolvedValue({
      ok: true,
      headers: {get: () => null},
      json: () => Promise.resolve({id: 'author/model'}),
    });
    global.fetch = fetchSpy as any;

    await fetchModelInfo({repoId: 'author/model'});

    expect(fetchSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({'User-Agent': EXPECTED_UA}),
      }),
    );
  });

  it('fetchModelFilesDetails sends the UA header', async () => {
    const fetchSpy = jest.fn().mockResolvedValue({
      ok: true,
      json: () => Promise.resolve([]),
    });
    global.fetch = fetchSpy as any;

    await fetchModelFilesDetails('author/model');

    expect(fetchSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({'User-Agent': EXPECTED_UA}),
      }),
    );
  });

  it('fetchGGUFSpecs sends the UA header', async () => {
    const fetchSpy = jest.fn().mockResolvedValue({
      ok: true,
      json: () => Promise.resolve({gguf: {}}),
    });
    global.fetch = fetchSpy as any;

    await fetchGGUFSpecs('author/model');

    expect(fetchSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({'User-Agent': EXPECTED_UA}),
      }),
    );
  });

  it('keeps Authorization alongside the UA when a token is supplied', async () => {
    const fetchSpy = jest.fn().mockResolvedValue({
      ok: true,
      headers: {get: () => null},
      json: () => Promise.resolve([]),
    });
    global.fetch = fetchSpy as any;

    await fetchModels({search: 'x', authToken: 'hf_abc'});

    expect(fetchSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({
          'User-Agent': EXPECTED_UA,
          Authorization: 'Bearer hf_abc',
        }),
      }),
    );
  });
});
