import * as RNFS from '@dr.pogodin/react-native-fs';

import {isSafePathSegment} from './pathGuard';

/**
 * Utility functions for managing pal thumbnail images
 */

const PAL_IMAGES_DIR = `${RNFS.DocumentDirectoryPath}/pal-images`;

/**
 * Check if a thumbnail URL is a local filename (not a remote URL)
 */
export const isLocalThumbnailPath = (thumbnailUrl: string): boolean => {
  return (
    !thumbnailUrl.startsWith('http://') && !thumbnailUrl.startsWith('https://')
  );
};

/**
 * Check if a thumbnail URL is a remote HTTP/HTTPS URL
 */
export const isRemoteThumbnailUrl = (thumbnailUrl: string): boolean => {
  return (
    thumbnailUrl.startsWith('http://') || thumbnailUrl.startsWith('https://')
  );
};

/**
 * Convert a thumbnail filename to a full file:// URI for React Native Image component
 * @param filename - Filename like "palId_thumbnail.jpg"
 * @returns Full file:// URI like "file:///path/to/documents/pal-images/palId_thumbnail.jpg"
 */
export const getFullThumbnailUri = (filename: string): string => {
  // Convert filename to full file:// URI
  const fullPath = `${PAL_IMAGES_DIR}/${filename}`;
  return `file://${fullPath}`;
};

/**
 * Get the absolute file system path from a thumbnail filename (for file operations)
 * @param filename - Filename like "palId_thumbnail.jpg"
 * @returns Absolute file system path, or null when the filename is not a plain file name
 */
export const getAbsoluteThumbnailPath = (filename: string): string | null =>
  isSafePathSegment(filename) ? `${PAL_IMAGES_DIR}/${filename}` : null;

/**
 * Delete a local thumbnail image
 * @param filename - The thumbnail filename like "palId_thumbnail.jpg"
 */
export const deletePalThumbnail = async (filename: string): Promise<void> => {
  if (isRemoteThumbnailUrl(filename)) {
    return;
  }
  try {
    const absolutePath = getAbsoluteThumbnailPath(filename);
    if (!absolutePath) {
      console.warn('Skipped deleting invalid thumbnail filename:', filename);
      return;
    }

    const exists = await RNFS.exists(absolutePath);
    if (exists) {
      await RNFS.unlink(absolutePath);
      console.log('Deleted local thumbnail:', absolutePath);
    }
  } catch (error) {
    console.error('Failed to delete local thumbnail:', error);
    // Don't throw error for cleanup operations
  }
};

/**
 * Check if a local thumbnail exists
 * @param filename - The thumbnail filename like "palId_thumbnail.jpg"
 * @returns Promise<boolean> - Whether the file exists
 */
export const localThumbnailExists = async (
  filename: string,
): Promise<boolean> => {
  try {
    const absolutePath = getAbsoluteThumbnailPath(filename);
    return absolutePath ? await RNFS.exists(absolutePath) : false;
  } catch (error) {
    console.error('Failed to check if local thumbnail exists:', error);
    return false;
  }
};

/**
 * Clean up all orphaned thumbnail images (images without corresponding pals)
 * @param activePalIds - Array of currently active pal IDs
 */
export const cleanupOrphanedThumbnails = async (
  activePalIds: string[],
): Promise<void> => {
  try {
    const exists = await RNFS.exists(PAL_IMAGES_DIR);
    if (!exists) {
      return;
    }

    const files = await RNFS.readDir(PAL_IMAGES_DIR);
    const activeIdSet = new Set(activePalIds);

    for (const file of files) {
      if (file.isFile() && file.name.includes('_thumbnail.')) {
        // Extract pal ID from filename (format: palId_thumbnail.ext)
        const palId = file.name.split('_thumbnail.')[0];

        if (!activeIdSet.has(palId)) {
          console.log('Cleaning up orphaned thumbnail:', file.path);
          await RNFS.unlink(file.path);
        }
      }
    }
  } catch (error) {
    console.error('Failed to cleanup orphaned thumbnails:', error);
    // Don't throw error for cleanup operations
  }
};
