import {fetchGGUFSpecs, fetchModelFilesDetails, fetchModels} from '../hf';

const responder = (datos: unknown, link: string | null = null) => {
  const fetchSpy = jest.fn().mockResolvedValueOnce({
    ok: true,
    json: () => Promise.resolve(datos),
    headers: {get: (nombre: string) => (nombre === 'link' ? link : null)},
  });
  global.fetch = fetchSpy as any;
  return fetchSpy;
};

describe('fetchModels', () => {
  it('should fetch models with basic parameters', async () => {
    const fetchSpy = responder([{id: 'model1'}], '<next-page-link>');

    const result = await fetchModels({search: 'test'});

    // Solo viaja lo que se pidió: los parámetros sin valor no se envían.
    expect(fetchSpy.mock.calls[0][0]).toMatch(/\?search=test$/);
    expect(result).toEqual({
      models: [{id: 'model1'}],
      nextLink: 'next-page-link',
    });
  });

  it('should handle missing pagination link', async () => {
    responder([{id: 'model1'}]);

    const result = await fetchModels({});
    expect(result.nextLink).toBeNull();
  });
});

describe('API error handling', () => {
  it('should handle network errors in fetchModels', async () => {
    const error = new Error('Network error');
    global.fetch = jest.fn().mockRejectedValueOnce(error);

    await expect(fetchModels({})).rejects.toThrow('Network error');
  });

  it('should handle non-ok responses in fetchModelFilesDetails', async () => {
    global.fetch = jest.fn().mockResolvedValueOnce({
      ok: false,
      status: 404,
    });

    await expect(fetchModelFilesDetails('model1')).rejects.toThrow(
      'Request failed with status code 404',
    );
  });
});

describe('fetchGGUFSpecs', () => {
  it('should parse GGUF specs correctly', async () => {
    const mockSpecs = {
      gguf: {
        params: 7,
        type: 'f16',
      },
    };
    global.fetch = jest.fn().mockResolvedValueOnce({
      ok: true,
      json: () => Promise.resolve(mockSpecs),
    });

    const result = await fetchGGUFSpecs('model1');
    expect(result).toEqual(mockSpecs);
  });
});
