// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest';
import { droppedPictures } from './droppedPictures';

afterEach(() => vi.unstubAllGlobals());

it('prefers local photos over duplicate links and drag items', async () => {
  const photo = new File(['photo'], 'local.png', { type: 'image/png' });
  const getData = vi.fn();
  const files = await droppedPictures({ files: [photo], getData });
  expect(files).toEqual([photo]);
  expect(getData).not.toHaveBeenCalled();
});

it('imports the image from a linked web preview without credentials', async () => {
  const fetch = vi.fn(async () => new Response('image', { headers: { 'Content-Type': 'image/jpeg' } }));
  vi.stubGlobal('fetch', fetch);
  const files = await droppedPictures({ getData: () => '<a href="https://example.org"><img src="https://example.org/photo"></a>' });
  expect(fetch).toHaveBeenCalledWith('https://example.org/photo', { credentials: 'omit', referrerPolicy: 'no-referrer' });
  expect(files[0].type).toBe('image/jpeg');
});

it('rejects non-image responses and gives a local drop alternative', async () => {
  vi.stubGlobal('fetch', async () => new Response('not a picture'));
  await expect(droppedPictures({ getData: () => 'https://example.org/' })).rejects.toThrow('Photos or Files');
});
