// Mock RNFS with our expected path first
const mockDocumentPath = '/mock/documents';
jest.mock('@dr.pogodin/react-native-fs', () => ({
  exists: jest.fn(),
  mkdir: jest.fn(),
  downloadFile: jest.fn(),
  unlink: jest.fn(),
  readDir: jest.fn(),
  DocumentDirectoryPath: '/mock/documents',
}));

import * as RNFS from '@dr.pogodin/react-native-fs';
import {deletePalThumbnail, localThumbnailExists, cleanupOrphanedThumbnails, getAbsoluteThumbnailPath} from '../imageUtils';

const mockRNFS = RNFS as jest.Mocked<typeof RNFS>;

describe('imageUtils', () => {
  const mockPalId = 'test-pal-123';
  const mockImageUrl = 'https://example.com/image.jpg';
  const expectedLocalPath = `${mockDocumentPath}/pal-images/${mockPalId}_thumbnail.jpg`;
  const expectedFilename = `${mockPalId}_thumbnail.jpg`;

  beforeEach(() => {
    jest.clearAllMocks();
  });

  describe('deletePalThumbnail', () => {
    it('should delete existing file', async () => {
      // Setup mocks
      mockRNFS.exists.mockResolvedValueOnce(true);
      mockRNFS.unlink.mockResolvedValueOnce(undefined);

      // Execute
      await deletePalThumbnail(expectedFilename);

      // Verify
      expect(mockRNFS.exists).toHaveBeenCalledWith(expectedLocalPath);
      expect(mockRNFS.unlink).toHaveBeenCalledWith(expectedLocalPath);
    });

    it('should not fail if file does not exist', async () => {
      // Setup mocks
      mockRNFS.exists.mockResolvedValueOnce(false);

      // Execute
      await deletePalThumbnail(expectedFilename);

      // Verify
      expect(mockRNFS.exists).toHaveBeenCalledWith(expectedLocalPath);
      expect(mockRNFS.unlink).not.toHaveBeenCalled();
    });
  });

  describe('localThumbnailExists', () => {
    it('should return true if file exists', async () => {
      mockRNFS.exists.mockResolvedValueOnce(true);

      const result = await localThumbnailExists(expectedFilename);

      expect(result).toBe(true);
      expect(mockRNFS.exists).toHaveBeenCalledWith(expectedLocalPath);
    });

    it('should return false if file does not exist', async () => {
      mockRNFS.exists.mockResolvedValueOnce(false);

      const result = await localThumbnailExists(expectedFilename);

      expect(result).toBe(false);
    });
  });

  describe('cleanupOrphanedThumbnails', () => {
    it('should remove thumbnails for inactive pal IDs', async () => {
      const activePalIds = ['pal-1', 'pal-2'];
      const mockFiles = [
        {
          name: 'pal-1_thumbnail.jpg',
          path: '/path/pal-1_thumbnail.jpg',
          isFile: () => true,
        },
        {
          name: 'pal-2_thumbnail.png',
          path: '/path/pal-2_thumbnail.png',
          isFile: () => true,
        },
        {
          name: 'pal-3_thumbnail.jpg',
          path: '/path/pal-3_thumbnail.jpg',
          isFile: () => true,
        }, // Orphaned
        {
          name: 'other-file.txt',
          path: '/path/other-file.txt',
          isFile: () => true,
        },
      ];

      mockRNFS.exists.mockResolvedValueOnce(true); // Directory exists
      mockRNFS.readDir.mockResolvedValueOnce(mockFiles as any);
      mockRNFS.unlink.mockResolvedValue(undefined);

      await cleanupOrphanedThumbnails(activePalIds);

      // Should only delete the orphaned thumbnail
      expect(mockRNFS.unlink).toHaveBeenCalledTimes(1);
      expect(mockRNFS.unlink).toHaveBeenCalledWith('/path/pal-3_thumbnail.jpg');
    });

    it('should handle missing directory gracefully', async () => {
      mockRNFS.exists.mockResolvedValueOnce(false); // Directory doesn't exist
      (mockRNFS as any).readDir = jest.fn();

      await cleanupOrphanedThumbnails(['pal-1']);

      expect((mockRNFS as any).readDir).not.toHaveBeenCalled();
      expect(mockRNFS.unlink).not.toHaveBeenCalled();
    });
  });

  describe('thumbnail paths stay inside pal-images', () => {
    const UNSAFE_NAMES = [
      '..',
      '../..',
      '/etc/hosts',
      'file:///data/local/tmp/x',
      '',
      'a\u0000b.jpg',
    ];

    it.each(UNSAFE_NAMES)('%j has no absolute path', name => {
      expect(getAbsoluteThumbnailPath(name)).toBeNull();
    });

    it('a plain name maps into pal-images', () => {
      expect(getAbsoluteThumbnailPath(expectedFilename)).toBe(
        expectedLocalPath,
      );
    });

    it.each(UNSAFE_NAMES)('%j is neither checked nor deleted', async name => {
      mockRNFS.exists.mockResolvedValue(true);
      await deletePalThumbnail(name);
      expect(await localThumbnailExists(name)).toBe(false);
      expect(mockRNFS.exists).not.toHaveBeenCalled();
      expect(mockRNFS.unlink).not.toHaveBeenCalled();
    });
  });
});
